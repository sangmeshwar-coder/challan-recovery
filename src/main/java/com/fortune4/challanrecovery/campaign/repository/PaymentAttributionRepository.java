package com.fortune4.challanrecovery.campaign.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.fortune4.challanrecovery.campaign.entity.PaymentAttribution;

public interface PaymentAttributionRepository extends JpaRepository<PaymentAttribution, Long> {

	@Modifying
	@Query(value = """
			INSERT INTO payment_attribution (challan_id, audience_id, message_log_id, channel, amount_paise)
			SELECT c.id,
			       m.audience_id,
			       m.id,
			       m.channel,
			       c.amount_paise
			FROM challan c
			JOIN LATERAL (
			    SELECT ml.id, ml.audience_id, ml.channel
			    FROM campaign_audience_challan cac
			    JOIN message_log ml ON ml.audience_id = cac.audience_id
			    WHERE cac.challan_id = c.id
			      AND ml.status IN ('DELIVERED', 'READ')
			      AND ml.delivered_at IS NOT NULL
			      AND ml.delivered_at >= now() - make_interval(days => :windowDays)
			    ORDER BY ml.delivered_at DESC, ml.id DESC
			    LIMIT 1
			) m ON true
			WHERE c.id = ANY(:challanIds)
			  AND c.status = 'PAID'
			ON CONFLICT (challan_id) DO NOTHING
			""", nativeQuery = true)
	int attributePaidChallans(@Param("challanIds") Long[] challanIds, @Param("windowDays") int windowDays);
}
