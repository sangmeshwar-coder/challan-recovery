package com.fortune4.challanrecovery.challan.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.challan.entity.Challan;

public interface ChallanRepository extends JpaRepository<Challan, Long> {

	Optional<Challan> findByChallanNo(String challanNo);

}
