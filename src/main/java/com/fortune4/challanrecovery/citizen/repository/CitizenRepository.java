package com.fortune4.challanrecovery.citizen.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.fortune4.challanrecovery.citizen.entity.Citizen;

public interface CitizenRepository extends JpaRepository<Citizen, String> {

	@Modifying
	@Query(value = "UPDATE citizen SET opted_out = true, updated_at = now() WHERE mobile = :mobile10", nativeQuery = true)
	int optOutByMobile(@Param("mobile10") String mobile10);
}
