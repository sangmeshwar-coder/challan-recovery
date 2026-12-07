package com.fortune4.challanrecovery.contact.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.contact.entity.ContactAttempt;

public interface ContactAttemptRepository extends JpaRepository<ContactAttempt, Long> {
}
