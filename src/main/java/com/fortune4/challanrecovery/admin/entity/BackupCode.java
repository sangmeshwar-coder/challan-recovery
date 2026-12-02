package com.fortune4.challanrecovery.admin.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** One-time recovery code; only a hash is stored. */
@Entity
@Table(name = "backup_code")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BackupCode {
	
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	
	@Column(name = "user_id", nullable = false)
	private Long userId;
	
	@Column(name = "code_hash", nullable = false)
	private String codeHash;
	
	@Column(name = "used_at")
	private Instant usedAt;

	public BackupCode(Long userId, String codeHash) {
		this.userId = userId;
		this.codeHash = codeHash;
	}
}
