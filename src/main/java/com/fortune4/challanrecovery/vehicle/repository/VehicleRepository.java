package com.fortune4.challanrecovery.vehicle.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.vehicle.entity.Vehicle;

public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

	Optional<Vehicle> findByVehicleNo(String vehicleNo);

	List<Vehicle> findByUserId(String userId);
}
