package com.fortune4.challanrecovery.campaign.entity;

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
@Table(name = "payment_attribution")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PaymentAttribution {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "challan_id", nullable = false, unique = true)
	private Long challanId;

	@Column(name = "audience_id", nullable = false)
	private Long audienceId;

	@Column(name = "message_log_id", nullable = false)
	private Long messageLogId;

	@Enumerated(EnumType.STRING)
	@Column(name = "channel", nullable = false, length = 10)
	private ContactChannel channel;

	@Column(name = "amount_paise", nullable = false)
	private long amountPaise;

	@Column(name = "attributed_at", nullable = false, insertable = false, updatable = false)
	private Instant attributedAt;
}
