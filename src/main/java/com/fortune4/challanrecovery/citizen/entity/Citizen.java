package com.fortune4.challanrecovery.citizen.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "citizen")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Citizen {

	@Id
	@Column(name = "user_id", nullable = false, length = 20)
	private String userId;

	@Column(name = "owner_name", length = 120)
	private String ownerName;

	@Column(name = "mobile", length = 15)
	private String mobile;

	@Column(name = "mobile_valid", nullable = false)
	private boolean mobileValid;

	@Column(name = "language", length = 30)
	private String language;

	@Column(name = "whatsapp_capable", nullable = false)
	private boolean whatsappCapable;

	@Column(name = "dnd_registered", nullable = false)
	private boolean dndRegistered;

	@Column(name = "opted_out", nullable = false)
	private boolean optedOut;

	@Column(name = "holdout_group", length = 30)
	private String holdoutGroup;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
	private Instant updatedAt;
}
