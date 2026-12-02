package com.fortune4.challanrecovery.challan.entity;

import java.time.Instant;
import java.time.LocalDate;

import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.challan.enums.VehicleType;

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
@Table(name = "challan")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Challan {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "challan_no", nullable = false, length = 40, updatable = false)
	private String challanNo;

	@Column(name = "vehicle_no", nullable = false, length = 15)
	private String vehicleNo;

	@Enumerated(EnumType.STRING)
	@Column(name = "vehicle_type", nullable = false, length = 20)
	private VehicleType vehicleType;

	@Column(name = "offence_code", nullable = false, length = 20)
	private String offenceCode;

	@Column(name = "offence_desc", nullable = false, length = 255)
	private String offenceDesc;

	@Column(name = "amount_paise", nullable = false)
	private long amountPaise;

	@Column(name = "issued_at", nullable = false)
	private Instant issuedAt;

	@Column(length = 255)
	private String location;

	@Column(name = "division_code", nullable = false, length = 20)
	private String divisionCode;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ChallanStatus status;

	@Column(name = "owner_name", length = 120)
	private String ownerName;

	@Column(name = "owner_mobile", length = 10)
	private String ownerMobile;

	@Column(name = "evidence_url", length = 1000)
	private String evidenceUrl;

	@Column(name = "due_date")
	private LocalDate dueDate;

	@Column(name = "portal_updated_at", nullable = false)
	private Instant portalUpdatedAt;

	@Column(nullable = false, length = 30)
	private String source;

	@Column(name = "created_at", insertable = false, updatable = false)
	private Instant createdAt;

	public Challan(String challanNo, String vehicleNo, VehicleType vehicleType, String offenceCode, String offenceDesc,
			long amountPaise, Instant issuedAt, String divisionCode, ChallanStatus status, Instant portalUpdatedAt,
			String source) {
		this.challanNo = challanNo;
		this.vehicleNo = vehicleNo;
		this.vehicleType = vehicleType;
		this.offenceCode = offenceCode;
		this.offenceDesc = offenceDesc;
		this.amountPaise = amountPaise;
		this.issuedAt = issuedAt;
		this.divisionCode = divisionCode;
		this.status = status;
		this.portalUpdatedAt = portalUpdatedAt;
		this.source = source;
	}

	public void copyPortalFieldsFrom(Challan n) {
		this.vehicleNo = n.vehicleNo;
		this.vehicleType = n.vehicleType;
		this.offenceCode = n.offenceCode;
		this.offenceDesc = n.offenceDesc;
		this.amountPaise = n.amountPaise;
		this.issuedAt = n.issuedAt;
		this.location = n.location;
		this.divisionCode = n.divisionCode;
		this.status = n.status;
		this.evidenceUrl = n.evidenceUrl;
		this.dueDate = n.dueDate;
		this.portalUpdatedAt = n.portalUpdatedAt;
		if (n.ownerMobile != null)
			this.ownerMobile = n.ownerMobile;
		if (n.ownerName != null)
			this.ownerName = n.ownerName;
	}

}
