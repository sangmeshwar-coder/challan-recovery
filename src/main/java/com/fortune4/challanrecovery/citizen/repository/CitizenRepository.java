package com.fortune4.challanrecovery.citizen.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.citizen.entity.Citizen;

public interface CitizenRepository extends JpaRepository<Citizen, String> {
}
