package com.fortune4.challanrecovery.contact.entity;

import java.time.Instant;

import com.fortune4.challanrecovery.contact.enums.ContactChannel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "contact_attempt")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ContactAttempt {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "client_ref", nullable = false, length = 60, unique = true)
	private String clientRef;

	@Column(name = "user_id", nullable = false, length = 20)
	private String userId;

	@Column(name = "vehicle_id", nullable = false)
	private Long vehicleId;

	@Enumerated(EnumType.STRING)
	@Column(name = "channel", nullable = false, length = 10)
	private ContactChannel channel;

	@Column(name = "schedule_step", length = 20)
	private String scheduleStep;

	@Column(name = "template_name", length = 80)
	private String templateName;

	@Column(name = "provider_ref", length = 80)
	private String providerRef;

	@Column(name = "status", nullable = false, length = 20)
	private String status;

	@Column(name = "attempt_no", nullable = false)
	private int attemptNo;

	@Column(name = "challan_count")
	private Integer challanCount;

	@Column(name = "total_due_paise")
	private Long totalDuePaise;

	@Column(name = "cost_paise")
	private Long costPaise;

	@Column(name = "sent_at")
	private Instant sentAt;

	@Column(name = "delivered_at")
	private Instant deliveredAt;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;
}
