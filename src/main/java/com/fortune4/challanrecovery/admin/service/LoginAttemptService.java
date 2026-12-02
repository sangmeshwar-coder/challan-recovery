package com.fortune4.challanrecovery.admin.service;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * One shared counter for wrong passwords and wrong authenticator/backup codes:
 * 5 failures lock the account for 15 minutes.
 */
@Service
public class LoginAttemptService {
	private static final int MAX_FAILURES = 5;
	private final AppUserRepository users;

	public LoginAttemptService(AppUserRepository users) {
		this.users = users;
	}

	public boolean isLocked(AppUser u) {
		return u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now());
	}

	/** @return true if this failure locked the account */
	public boolean recordFailure(AppUser u) {
		u.setFailedAttempts(u.getFailedAttempts() + 1);
		boolean locked = u.getFailedAttempts() >= MAX_FAILURES;
		if (locked) {
			u.setLockedUntil(Instant.now().plus(15, ChronoUnit.MINUTES));
			u.setFailedAttempts(0);
		}
		users.save(u);
		return locked;
	}

	/** Only after the full login (password + second factor) succeeded. */
	public void recordSuccess(AppUser u) {
		u.setFailedAttempts(0);
		u.setLockedUntil(null);
		u.setLastLoginAt(Instant.now());
		users.save(u);
	}
}
