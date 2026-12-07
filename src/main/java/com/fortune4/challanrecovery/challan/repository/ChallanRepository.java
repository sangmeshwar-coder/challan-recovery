package com.fortune4.challanrecovery.challan.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.fortune4.challanrecovery.challan.entity.Challan;

public interface ChallanRepository extends JpaRepository<Challan, Long> {

	interface PaymentChallanProjection {
		String getChallanNo();

		String getVehicleNo();

		String getStatus();

		long getAmountPaise();
	}

	Optional<Challan> findByChallanNo(String challanNo);

	@Query(value = """
			SELECT COUNT(DISTINCT c.id)
			FROM challan c
			JOIN payment p ON p.challan_id = c.id
			WHERE c.status = 'PAID'
			  AND p.status = 'SUCCESS'
			  AND p.received_at >= :start AND p.received_at <= :end
			""", nativeQuery = true)
	long countPaidChallansUpdatedBetween(@Param("start") Instant start, @Param("end") Instant end);

	@Query(value = """
			SELECT COUNT(DISTINCT c.id)
			FROM challan c
			JOIN payment p ON p.challan_id = c.id
			WHERE c.status = 'PENDING'
			  AND p.status IN ('REVERSED', 'REFUNDED')
			  AND p.received_at >= :start AND p.received_at <= :end
			""", nativeQuery = true)
	long countReopenedChallansUpdatedBetween(@Param("start") Instant start, @Param("end") Instant end);

	@Query(value = """
			SELECT DISTINCT c.challan_no AS challanNo,
			       c.vehicle_no AS vehicleNo,
			       c.status AS status,
			       c.amount_paise AS amountPaise
			FROM challan c
			JOIN payment p ON p.challan_id = c.id
			WHERE p.received_at >= :start AND p.received_at <= :end
			ORDER BY c.challan_no
			LIMIT 50
			""", nativeQuery = true)
	List<PaymentChallanProjection> findPaymentImpactedChallansBetween(@Param("start") Instant start,
			@Param("end") Instant end);

}
