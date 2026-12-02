package com.fortune4.challanrecovery.admin.entity;

import com.fortune4.challanrecovery.admin.enums.AuditAction;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "audit_log")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditLog {
	
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	
	@Column(insertable = false, updatable = false)
	private Instant at;
	
	private String actor;
	
	@Enumerated(EnumType.STRING)
	private AuditAction action;
	
	private String target;
	
	private String detail;
	
	private String ip;

	public AuditLog(String actor, AuditAction action, String target, String detail, String ip) {
		this.actor = actor;
		this.action = action;
		this.target = target;
		this.detail = detail;
		this.ip = ip;
	}
}
