package com.fortune4.challanrecovery.admin.web;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.entity.AuditLog;
import com.fortune4.challanrecovery.admin.enums.AuditAction;
import com.fortune4.challanrecovery.admin.enums.Permission;
import com.fortune4.challanrecovery.admin.enums.Role;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import com.fortune4.challanrecovery.admin.repository.AuditLogRepository;
import com.fortune4.challanrecovery.admin.service.AuditService;
import com.fortune4.challanrecovery.admin.service.TwoFactorService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
@AdminPanelController
@RequestMapping("/admin")
public class AdminController {
	private static final int EXPORT_MAX_ROWS = 10_000;
	private final AppUserRepository users;
	private final AuditLogRepository auditRepo;
	private final AuditService audit;
	private final PasswordEncoder encoder;
	private final TwoFactorService twoFactor;

	public AdminController(AppUserRepository users, AuditLogRepository auditRepo, AuditService audit,
			PasswordEncoder encoder, TwoFactorService twoFactor) {
		this.users = users;
		this.auditRepo = auditRepo;
		this.audit = audit;
		this.encoder = encoder;
		this.twoFactor = twoFactor;
	}

	@GetMapping
	String home(Authentication auth, Model m) {
		AppUser u = users.findByEmail(auth.getName()).orElseThrow();
		m.addAttribute("role", u.getRole());
		m.addAttribute("perms", u.getRole().getPermissions());
		return "admin/home";
	}

	/**
	 * One page: users, role permission matrix and (for those allowed) the audit
	 * log.
	 */
	@GetMapping("/users")
	String list(@RequestParam(required = false) AuditAction event, Authentication auth, Model m) {
		m.addAttribute("users", users.findAll(Sort.by("id")));
		m.addAttribute("roles", Role.values());
		m.addAttribute("permissions", Permission.values());
		m.addAttribute("actions", AuditAction.values());
		m.addAttribute("selectedEvent", event);
		if (has(auth, "PERM_AUDIT_VIEW")) {
			m.addAttribute("logs", event == null ? auditRepo.findTop200ByOrderByIdDesc()
					: auditRepo.findTop200ByActionOrderByIdDesc(event));
		}
		return "admin/users";
	}

	/** The old audit page now lives on the users page. */
	@GetMapping("/audit")
	String auditPage() {
		return "redirect:/admin/users";
	}

	/**
	 * CSV of the audit log (optionally one event type), up to 10,000 latest rows.
	 * The export itself is logged.
	 */
	@GetMapping("/audit/export")
	ResponseEntity<String> exportAudit(@RequestParam(required = false) AuditAction event) {
		PageRequest page = PageRequest.of(0, EXPORT_MAX_ROWS);
		List<AuditLog> rows = event == null ? auditRepo.findByOrderByIdDesc(page)
				: auditRepo.findByActionOrderByIdDesc(event, page);

		StringBuilder sb = new StringBuilder("\uFEFFWhen,Who,Event,Target,Detail,IP\r\n");
		for (AuditLog l : rows) {
			sb.append(csv(DateFmt.fmt(l.getAt()))).append(',').append(csv(l.getActor())).append(',')
					.append(csv(l.getAction())).append(',').append(csv(l.getTarget())).append(',')
					.append(csv(l.getDetail())).append(',').append(csv(l.getIp())).append("\r\n");
		}
		audit.log(AuditAction.AUDIT_EXPORTED, "audit_log",
				rows.size() + " rows" + (event == null ? "" : ", event=" + event));

		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION,
						"attachment; filename=\"audit-log-" + LocalDate.now() + ".csv\"")
				.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8)).body(sb.toString());
	}

	@PostMapping("/users")
	String create(@RequestParam String email, @RequestParam String fullName, @RequestParam String password,
			@RequestParam Role role, @RequestParam(required = false) String division, RedirectAttributes ra) {
		String mail = email.trim().toLowerCase();
		String err = validate(role, division, password);
		if (err == null && !validEmail(mail))
			err = "Enter a valid email address";
		if (err == null && fullName.isBlank())
			err = "Full name is required";
		if (err == null && users.findByEmail(mail).isPresent())
			err = "A user with this email already exists";
		if (err != null) {
			ra.addFlashAttribute("error", err);
			return "redirect:/admin/users";
		}

		AppUser u = new AppUser();
		u.setEmail(mail);
		u.setFullName(fullName.trim());
		u.setRole(role);
		u.setDivision(role == Role.DIVISION_OFFICER ? division.trim() : null);
		u.setPasswordHash(encoder.encode(password));
		users.save(u); // the user sets up their authenticator app at their first login
		audit.log(AuditAction.USER_CREATED, mail, "role=" + role);
		return "redirect:/admin/users";
	}

	/** Saving also unlocks a locked account. */
	@PostMapping("/users/{id}")
	String update(@PathVariable Long id, @RequestParam Role role, @RequestParam(required = false) String division,
			@RequestParam(defaultValue = "false") boolean piiUnmask,
			@RequestParam(defaultValue = "false") boolean active, @RequestParam(required = false) String newPassword,
			Authentication auth, RedirectAttributes ra) {
		AppUser u = users.findById(id).orElseThrow();
		String pwd = (newPassword == null || newPassword.isBlank()) ? null : newPassword;
		String err = validate(role, division, pwd);
		if (err == null && u.getEmail().equals(auth.getName()) && (role != u.getRole() || !active))
			err = "You cannot change your own role or deactivate yourself";
		if (err == null && u.getRole() == Role.ADMIN && u.isActive() && (role != Role.ADMIN || !active)
				&& users.countByRoleAndActiveTrue(Role.ADMIN) <= 1)
			err = "At least one active admin is required";
		if (err != null) {
			ra.addFlashAttribute("error", err);
			return "redirect:/admin/users";
		}

		audit.log(AuditAction.USER_UPDATED, u.getEmail(),
				"role " + u.getRole() + "->" + role + ", active=" + active + ", piiUnmask=" + piiUnmask);
		u.setRole(role);
		u.setDivision(role == Role.DIVISION_OFFICER ? division.trim() : null);
		u.setPiiUnmask(piiUnmask);
		u.setActive(active);
		u.setFailedAttempts(0);
		u.setLockedUntil(null);
		if (pwd != null) {
			u.setPasswordHash(encoder.encode(pwd));
			audit.log(AuditAction.PASSWORD_RESET, u.getEmail(), null);
		}
		users.save(u);
		return "redirect:/admin/users";
	}

	/** Account recovery for a user who lost their phone and backup codes. */
	@PostMapping("/users/{id}/reset-2fa")
	String reset2fa(@PathVariable Long id) {
		AppUser u = users.findById(id).orElseThrow();
		twoFactor.reset(u);
		audit.log(AuditAction.TOTP_RESET, u.getEmail(), "authenticator removed; re-enrolment required at next login");
		return "redirect:/admin/users";
	}

	private static String validate(Role role, String division, String password) {
		if (role == Role.DIVISION_OFFICER && (division == null || division.isBlank()))
			return "Division is required for a division officer";
		if (password != null && password.length() < 10)
			return "Password must be at least 10 characters";
		return null;
	}

	private static boolean validEmail(String s) {
		return s.length() <= 254 && s.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
	}

	/**
	 * Quotes a CSV field and defuses spreadsheet formulas (a value starting with =
	 * + - @ is prefixed with ').
	 */
	private static String csv(Object v) {
		String s = v == null ? "" : v.toString();
		if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0)
			s = "'" + s;
		return "\"" + s.replace("\"", "\"\"") + "\"";
	}

	private static boolean has(Authentication a, String authority) {
		return a.getAuthorities().stream().anyMatch(g -> g.getAuthority().equals(authority));
	}
}
