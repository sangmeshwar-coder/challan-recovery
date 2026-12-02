package com.fortune4.challanrecovery.imports.entity;

import java.time.Instant;

import com.fortune4.challanrecovery.imports.enums.RejectReason;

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
@Table(name = "rejected_record")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RejectedRecord {
	
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "sync_run_id", nullable = false)
	private Long syncRunId;

	@Column(name = "challan_no", length = 40)
	private String challanNo;

	@Column(name = "vehicle_no", length = 15)
	private String vehicleNo;

	@Enumerated(EnumType.STRING)
	@Column(name = "reason_code", nullable = false, length = 30)
	private RejectReason reasonCode;

	@Column(name = "reason_detail", length = 255)
	private String reasonDetail;

	@Column(name = "created_at", insertable = false, updatable = false)
	private Instant createdAt;

	public RejectedRecord(Long syncRunId, String challanNo, String vehicleNo, RejectReason reasonCode,
			String reasonDetail) {
		this.syncRunId = syncRunId;
		this.challanNo = challanNo;
		this.vehicleNo = vehicleNo;
		this.reasonCode = reasonCode;
		this.reasonDetail = reasonDetail;
	}
}
