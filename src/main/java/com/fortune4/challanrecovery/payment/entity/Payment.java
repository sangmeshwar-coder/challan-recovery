package com.fortune4.challanrecovery.payment.entity;

import java.time.Instant;

import com.fortune4.challanrecovery.payment.enums.PaymentChannel;
import com.fortune4.challanrecovery.payment.enums.PaymentStatus;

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
@Table(name = "payment")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Payment {
	
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	
	@Column(name = "challan_id", nullable = false)
	private Long challanId;
	
	@Column(name = "receipt_ref", nullable = false, length = 60)
	private String receiptRef;
	
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private PaymentStatus status;
	
	@Column(name = "amount_paise", nullable = false)
	private long amountPaise;
	
	@Column(name = "paid_at", nullable = false)
	private Instant paidAt;
	
	@Enumerated(EnumType.STRING)
	@Column(name = "payment_channel", nullable = false, length = 20)
	private PaymentChannel paymentChannel;
	
	@Column(name = "pos_terminal_id", length = 30)
	private String posTerminalId;
	
	@Column(name = "location_code", length = 30)
	private String locationCode;
	
	@Column(name = "portal_updated_at", nullable = false)
	private Instant portalUpdatedAt;
	
	@Column(name = "received_at", insertable = false, updatable = false)
	private Instant receivedAt;

	public Payment(Long challanId, String receiptRef, PaymentStatus status, long amountPaise, Instant paidAt,
			PaymentChannel paymentChannel, Instant portalUpdatedAt) {
		this.challanId = challanId;
		this.receiptRef = receiptRef;
		this.status = status;
		this.amountPaise = amountPaise;
		this.paidAt = paidAt;
		this.paymentChannel = paymentChannel;
		this.portalUpdatedAt = portalUpdatedAt;
	}

	public void copyFrom(Payment n) {
		this.status = n.status;
		this.amountPaise = n.amountPaise;
		this.paidAt = n.paidAt;
		this.paymentChannel = n.paymentChannel;
		this.posTerminalId = n.posTerminalId;
		this.locationCode = n.locationCode;
		this.portalUpdatedAt = n.portalUpdatedAt;
	}
}
