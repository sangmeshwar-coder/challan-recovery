package com.fortune4.challanrecovery.admin.web;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.enums.AuditAction;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import com.fortune4.challanrecovery.admin.service.AuditService;
import com.fortune4.challanrecovery.admin.service.TwoFactorService;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** A signed-in user's own security page: backup codes. */
@Controller
@RequestMapping("/admin/2fa")
public class TwoFactorController {
	private final AppUserRepository users;
	private final TwoFactorService twoFactor;
	private final AuditService audit;
	private final PasswordEncoder encoder;

	public TwoFactorController(AppUserRepository users, TwoFactorService twoFactor, AuditService audit,
			PasswordEncoder encoder) {
		this.users = users;
		this.twoFactor = twoFactor;
		this.audit = audit;
		this.encoder = encoder;
	}

	@GetMapping
	String page(Authentication auth, HttpSession session, Model m) {
		AppUser u = users.findByEmail(auth.getName()).orElseThrow();
		m.addAttribute("remaining", twoFactor.remainingBackupCodes(u));
		m.addAttribute("backupCodes", session.getAttribute(LoginController.BACKUP_CODES)); // only right after creation
		session.removeAttribute(LoginController.BACKUP_CODES);
		return "admin/2fa";
	}

	/** Needs the account password again. Old codes stop working immediately. */
	@PostMapping("/backup-codes")
	String regenerate(@RequestParam String password, Authentication auth, HttpSession session, RedirectAttributes ra) {
		AppUser u = users.findByEmail(auth.getName()).orElseThrow();
		if (!encoder.matches(password, u.getPasswordHash())) {
			ra.addFlashAttribute("error", "Password is incorrect.");
			return "redirect:/admin/2fa";
		}
		session.setAttribute(LoginController.BACKUP_CODES, twoFactor.regenerateBackupCodes(u));
		audit.log(AuditAction.BACKUP_CODES_REGENERATED, u.getEmail(), null);
		return "redirect:/admin/2fa";
	}
}
