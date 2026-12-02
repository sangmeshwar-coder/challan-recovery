package com.fortune4.challanrecovery.imports.dto;

import java.time.Instant;
import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PortalChallan(@JsonProperty("challan_no") String challanNo, @JsonProperty("vehicle_no") String vehicleNo,
		@JsonProperty("vehicle_type") String vehicleType, @JsonProperty("offence_code") String offenceCode,
		@JsonProperty("offence_desc") String offenceDesc, @JsonProperty("amount_paise") Long amountPaise,
		@JsonProperty("issued_at") Instant issuedAt, String location,
		@JsonProperty("division_code") String divisionCode, String status, @JsonProperty("owner_name") String ownerName,
		@JsonProperty("owner_mobile") String ownerMobile, @JsonProperty("evidence_url") String evidenceUrl,
		@JsonProperty("due_date") LocalDate dueDate, @JsonProperty("updated_at") Instant updatedAt) {

}