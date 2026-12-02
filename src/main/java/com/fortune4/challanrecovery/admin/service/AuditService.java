package com.fortune4.challanrecovery.admin.service;

import com.fortune4.challanrecovery.admin.entity.AuditLog;
import com.fortune4.challanrecovery.admin.enums.AuditAction;
import com.fortune4.challanrecovery.admin.repository.AuditLogRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Append-only: the app only ever inserts. In production also revoke
 * UPDATE/DELETE on audit_log for the DB user.
 */
@Service
public class AuditService {
	private final AuditLogRepository repo;

	public AuditService(AuditLogRepository repo) {
		this.repo = repo;
	}

	public void log(AuditAction action, String target, String detail) {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		log(auth != null ? auth.getName() : "system", action, target, detail);
	}

	public void log(String actor, AuditAction action, String target, String detail) {
		String ip = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
				? a.getRequest().getRemoteAddr()
				: null;
		repo.save(new AuditLog(cut(actor, 254), action, cut(target, 254), cut(detail, 500), ip));
	}

	private static String cut(String s, int max) {
		return s != null && s.length() > max ? s.substring(0, max) : s;
	}
}
