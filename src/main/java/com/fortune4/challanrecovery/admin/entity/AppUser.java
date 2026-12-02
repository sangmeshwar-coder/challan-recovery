package com.fortune4.challanrecovery.admin.entity;

import com.fortune4.challanrecovery.admin.enums.Role;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "app_user")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AppUser {
	
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	
	@Column(nullable = false, unique = true)
	private String email;
	
	@Column(name = "full_name", nullable = false)
	private String fullName;
	
	@Column(name = "password_hash", nullable = false)
	private String passwordHash;
	
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Role role;
	
	private String division;
	
	@Column(name = "pii_unmask")
	private boolean piiUnmask;
	
	private boolean active = true;
	
	@Column(name = "failed_attempts")
	private int failedAttempts;
	
	@Column(name = "locked_until")
	private Instant lockedUntil;
	
	@Column(name = "totp_secret")
	private String totpSecret; // encrypted
	
	@Column(name = "totp_enabled")
	private boolean totpEnabled;
	
	@Column(name = "totp_last_step")
	private Long totpLastStep;
	
	@Column(name = "last_login_at")
	private Instant lastLoginAt;

}
