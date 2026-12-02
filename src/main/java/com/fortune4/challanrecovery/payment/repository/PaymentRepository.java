package com.fortune4.challanrecovery.payment.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.payment.entity.Payment;
import com.fortune4.challanrecovery.payment.enums.PaymentStatus;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
	Optional<Payment> findByChallanIdAndReceiptRef(Long challanId, String receiptRef);

	boolean existsByChallanIdAndStatus(Long challanId, PaymentStatus status);
}
