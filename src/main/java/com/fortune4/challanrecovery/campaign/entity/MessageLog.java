package com.fortune4.challanrecovery.campaign.entity;

import java.time.Instant;

import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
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
@Table(name = "message_log")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MessageLog {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "client_ref", nullable = false, length = 80, unique = true)
	private String clientRef;

	@Column(name = "audience_id", nullable = false)
	private Long audienceId;

	@Enumerated(EnumType.STRING)
	@Column(name = "channel", nullable = false, length = 10)
	private ContactChannel channel;

	@Column(name = "step", nullable = false)
	private int step;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private MessageStatus status = MessageStatus.QUEUED;

	@Column(name = "provider_msg_id", length = 120)
	private String providerMsgId;

	@Column(name = "failure_reason", columnDefinition = "TEXT")
	private String failureReason;

	@Column(name = "segments")
	private Integer segments;

	@Column(name = "cost_paise")
	private Long costPaise;

	@Column(name = "sent_at")
	private Instant sentAt;

	@Column(name = "delivered_at")
	private Instant deliveredAt;

	@Column(name = "read_at")
	private Instant readAt;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;
	
	@Column(name = "wa_id", length = 20) 
	private String waId;
	
	@Column(name = "provider_status", length = 40) 
	private String providerStatus;
	
	@Column(name = "node_id", length = 40)
	private String nodeId;

	@Column(name = "cycle_no", nullable = false)
	private int cycleNo = 1;
}
