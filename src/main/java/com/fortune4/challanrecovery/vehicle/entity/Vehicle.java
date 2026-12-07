package com.fortune4.challanrecovery.vehicle.entity;

import java.time.Instant;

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
@Table(name = "vehicle")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Vehicle {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "vehicle_no", nullable = false, length = 15, unique = true)
	private String vehicleNo;

	@Column(name = "user_id", nullable = false, length = 20)
	private String userId;

	@Enumerated(EnumType.STRING)
	@Column(name = "vehicle_type", length = 20)
	private VehicleType vehicleType;

	@Column(name = "division_name", length = 100)
	private String divisionName;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
	private Instant updatedAt;
}
