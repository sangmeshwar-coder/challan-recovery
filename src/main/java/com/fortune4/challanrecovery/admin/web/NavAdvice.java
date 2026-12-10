package com.fortune4.challanrecovery.admin.web;

import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import com.fortune4.challanrecovery.admin.repository.AppUserRepository;

import jakarta.servlet.http.HttpServletRequest;

@ControllerAdvice(basePackages = { "com.fortune4.challanrecovery.admin.web",
		"com.fortune4.challanrecovery.campaign.web" })
public class NavAdvice {

	private final AppUserRepository users; // same type your controller uses

	public NavAdvice(AppUserRepository users) {
		this.users = users;
	}

	@ModelAttribute
	void nav(Authentication auth, HttpServletRequest req, Model m) {
		if (auth == null)
			return;
		Set<String> perms = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
				.filter(a -> a.startsWith("PERM_")).map(a -> a.substring(5)).collect(Collectors.toSet());
		m.addAttribute("navPerms", perms);
		m.addAttribute("navPath", req.getRequestURI());
		m.addAttribute("showMis", !Collections.disjoint(perms, Set.of("EXECUTIVE", "RECOVERY", "CHANNEL", "CAMPAIGN",
				"SPEND", "RECONCILIATION", "DIVISION", "CITIZEN_RESPONSES")));
		m.addAttribute("showOps", !Collections.disjoint(perms,
				Set.of("SYNC_HEALTH", "CAMPAIGN_EDIT", "CITIZEN_RESPONSES", "RECONCILIATION")));
		m.addAttribute("showAdmin", !Collections.disjoint(perms, Set.of("EXPORT", "USER_MANAGE", "AUDIT_VIEW")));
		m.addAttribute("canUsers", perms.contains("USER_MANAGE"));
		m.addAttribute("canAudit", perms.contains("AUDIT_VIEW"));
		users.findByEmail(auth.getName()).ifPresent(u -> {
			String[] parts = u.getFullName().trim().split("\\s+");
			String initials = "" + parts[0].charAt(0) + (parts.length > 1 ? parts[parts.length - 1].charAt(0) : "");
			m.addAttribute("meName", u.getFullName());
			m.addAttribute("meInitials", initials.toUpperCase());
			m.addAttribute("meRole", u.getRole().getLabel());
		});
	}
}