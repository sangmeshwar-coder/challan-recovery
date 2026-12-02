package com.fortune4.challanrecovery.admin.service;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.enums.AuditAction;
import com.fortune4.challanrecovery.admin.enums.Role;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrap implements ApplicationRunner {
	
	private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
	private final AppUserRepository users;
	private final PasswordEncoder encoder;
	private final AuditService audit;
	
	@Value("${admin.bootstrap.email:}")
	private String email;
	
	@Value("${admin.bootstrap.password:}")
	private String password;
	
	@Value("${admin.bootstrap.name:Administrator}")
	private String name;

	public AdminBootstrap(AppUserRepository users, PasswordEncoder encoder, AuditService audit) {
		this.users = users;
		this.encoder = encoder;
		this.audit = audit;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (users.count() > 0)
			return;
		if (email.isBlank() || password.length() < 10) {
			log.warn("No users exist. Set ADMIN_BOOTSTRAP_EMAIL and ADMIN_BOOTSTRAP_PASSWORD (min 10 chars) "
					+ "and restart to create the first admin.");
			return;
		}
		AppUser u = new AppUser();
		u.setEmail(email.trim().toLowerCase());
		u.setFullName(name.trim());
		u.setRole(Role.ADMIN);
		u.setPasswordHash(encoder.encode(password));
		users.save(u);
		audit.log("system", AuditAction.USER_CREATED, u.getEmail(), "bootstrap");
	}
}
