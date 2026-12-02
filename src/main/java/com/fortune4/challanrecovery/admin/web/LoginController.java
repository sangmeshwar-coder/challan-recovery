package com.fortune4.challanrecovery.admin.web;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.enums.AuditAction;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import com.fortune4.challanrecovery.admin.service.AppUserDetailsService;
import com.fortune4.challanrecovery.admin.service.AuditService;
import com.fortune4.challanrecovery.admin.service.LoginAttemptService;
import com.fortune4.challanrecovery.admin.service.TwoFactorService;
import com.fortune4.challanrecovery.admin.totp.SecretCipher;
import com.fortune4.challanrecovery.admin.totp.Totp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Step 1 POST /login email + password Step 2a POST /login/2fa 6-digit
 * authenticator code (or a backup code) - user already has an authenticator
 * Step 2b POST /login/setup first-time setup: scan QR, confirm with a code -
 * user has no authenticator yet A logged-in session is created only when step 2
 * succeeds.
 */
@Controller
public class LoginController {
	
	public static final String BACKUP_CODES = "NEW_BACKUP_CODES";
	private static final String PENDING = "PENDING_LOGIN";
	private static final Duration PENDING_TTL = Duration.ofMinutes(10);
	private static final String BAD_LOGIN = "Invalid email or password, or the account is locked or disabled.";
	private static final String BAD_CODE = "That code is not valid. Enter the current code from your authenticator app.";

	private enum Stage {
		VERIFY, SETUP
	}

	/**
	 * Kept in the HTTP session between the steps. The setup secret is held
	 * encrypted.
	 */
	private record Pending(String email, Stage stage, String encSecret, Instant expiresAt) implements Serializable {
	}

	private final AppUserRepository users;
	private final PasswordEncoder encoder;
	private final TwoFactorService twoFactor;
	private final SecretCipher cipher;
	private final LoginAttemptService attempts;
	private final AuditService audit;
	private final AppUserDetailsService userDetails;
	private final String dummyHash; // so unknown emails take as long as real ones

	public LoginController(AppUserRepository users, PasswordEncoder encoder, TwoFactorService twoFactor,
			SecretCipher cipher, LoginAttemptService attempts, AuditService audit, AppUserDetailsService userDetails) {
		this.users = users;
		this.encoder = encoder;
		this.twoFactor = twoFactor;
		this.cipher = cipher;
		this.attempts = attempts;
		this.audit = audit;
		this.userDetails = userDetails;
		this.dummyHash = encoder.encode("not-a-real-password");
	}

	@GetMapping("/login")
	String page(HttpSession session, Model m) {
		Pending p = pending(session);
		if (p == null) {
			m.addAttribute("stage", "PASSWORD");
			return "login";
		}
		m.addAttribute("stage", p.stage().name());
		if (p.stage() == Stage.SETUP) {
			String secret = cipher.decrypt(p.encSecret());
			m.addAttribute("qrDataUri", twoFactor.qrDataUri(Totp.otpauthUri(Totp.ISSUER, p.email(), secret)));
			m.addAttribute("manualKey", secret.replaceAll("(.{4})(?=.)", "$1 "));
		}
		return "login";
	}

	@PostMapping("/login")
	String password(@RequestParam String email, @RequestParam String password, HttpServletRequest req,
			RedirectAttributes ra) {
		String mail = email.trim().toLowerCase();
		if (mail.length() > 254) {
			ra.addFlashAttribute("error", BAD_LOGIN);
			return "redirect:/login";
		}

		AppUser u = users.findByEmail(mail).orElse(null);
		boolean passwordOk = encoder.matches(password, u != null ? u.getPasswordHash() : dummyHash);

		if (u == null || !u.isActive() || attempts.isLocked(u)) {
			audit.log(mail, AuditAction.LOGIN_FAILED, mail, "unknown, inactive or locked");
			ra.addFlashAttribute("error", BAD_LOGIN);
			return "redirect:/login";
		}
		if (!passwordOk) {
			boolean nowLocked = attempts.recordFailure(u);
			audit.log(mail, AuditAction.LOGIN_FAILED, mail,
					nowLocked ? "wrong password, account locked" : "wrong password");
			ra.addFlashAttribute("error", BAD_LOGIN);
			return "redirect:/login";
		}

		Instant expires = Instant.now().plus(PENDING_TTL);
		Pending p = u.isTotpEnabled() ? new Pending(mail, Stage.VERIFY, null, expires)
				: new Pending(mail, Stage.SETUP, cipher.encrypt(Totp.newSecret()), expires);
		req.getSession().setAttribute(PENDING, p);
		return "redirect:/login";
	}

	@PostMapping("/login/2fa")
	String verify(@RequestParam String code, HttpServletRequest req, HttpServletResponse res, RedirectAttributes ra) {
		HttpSession session = req.getSession();
		AppUser u = pendingUser(session, Stage.VERIFY, ra);
		if (u == null)
			return "redirect:/login";

		String c = code.trim();
		boolean isTotp = c.matches("\\d{6}");
		boolean ok = isTotp ? twoFactor.verifyTotp(u, c) : twoFactor.useBackupCode(u, c);
		if (!ok)
			return fail(u, BAD_CODE, session, ra);

		if (!isTotp)
			audit.log(u.getEmail(), AuditAction.BACKUP_CODE_USED, u.getEmail(),
					twoFactor.remainingBackupCodes(u) + " backup codes left");
		complete(u, req, res);
		return "redirect:/admin";
	}

	@PostMapping("/login/setup")
	String setup(@RequestParam String code, HttpServletRequest req, HttpServletResponse res, RedirectAttributes ra) {
		HttpSession session = req.getSession();
		AppUser u = pendingUser(session, Stage.SETUP, ra);
		if (u == null)
			return "redirect:/login";

		String secret = cipher.decrypt(pending(session).encSecret());
		long step = Totp.verify(secret, code.trim(), Instant.now(), -1);
		if (step < 0)
			return fail(u, BAD_CODE + " Make sure your phone's date and time are set automatically.", session, ra);

		List<String> backupCodes = twoFactor.enable(u, secret, step);
		audit.log(u.getEmail(), AuditAction.TOTP_ENROLLED, u.getEmail(), null);
		complete(u, req, res);
		req.getSession().setAttribute(BACKUP_CODES, backupCodes); // shown once on /admin/2fa
		return "redirect:/admin/2fa";
	}

	/** "Use a different account". */
	@PostMapping("/login/restart")
	String restart(HttpSession session) {
		session.removeAttribute(PENDING);
		return "redirect:/login";
	}

	// ---- helpers ----

	private Pending pending(HttpSession session) {
		Pending p = (Pending) session.getAttribute(PENDING);
		if (p != null && p.expiresAt().isBefore(Instant.now())) {
			session.removeAttribute(PENDING);
			return null;
		}
		return p;
	}

	private AppUser pendingUser(HttpSession session, Stage stage, RedirectAttributes ra) {
		Pending p = pending(session);
		if (p == null || p.stage() != stage) {
			ra.addFlashAttribute("error", "Your sign-in expired. Please sign in again.");
			return null;
		}
		AppUser u = users.findByEmail(p.email()).orElse(null);
		if (u == null || !u.isActive() || attempts.isLocked(u)) {
			session.removeAttribute(PENDING);
			ra.addFlashAttribute("error", BAD_LOGIN);
			return null;
		}
		return u;
	}

	private String fail(AppUser u, String message, HttpSession session, RedirectAttributes ra) {
		boolean locked = attempts.recordFailure(u);
		audit.log(u.getEmail(), AuditAction.TOTP_FAILED, u.getEmail(), locked ? "account locked" : null);
		if (locked) {
			session.removeAttribute(PENDING);
			ra.addFlashAttribute("error", "Too many failed attempts. The account is locked for 15 minutes.");
		} else {
			ra.addFlashAttribute("error", message);
		}
		return "redirect:/login";
	}

	/** Both factors verified: create the logged-in session. */
	private void complete(AppUser u, HttpServletRequest req, HttpServletResponse res) {
		req.getSession().removeAttribute(PENDING);
		attempts.recordSuccess(u);
		req.changeSessionId(); // protects against session fixation
		UserDetails ud = userDetails.loadUserByUsername(u.getEmail());
		SecurityContext ctx = SecurityContextHolder.createEmptyContext();
		ctx.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(ud, null, ud.getAuthorities()));
		SecurityContextHolder.setContext(ctx);
		new HttpSessionSecurityContextRepository().saveContext(ctx, req, res);
		audit.log(u.getEmail(), AuditAction.LOGIN, u.getEmail(), null);
	}
}
