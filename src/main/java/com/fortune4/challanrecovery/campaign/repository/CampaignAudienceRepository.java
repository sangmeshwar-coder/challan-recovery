package com.fortune4.challanrecovery.campaign.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;

public interface CampaignAudienceRepository extends JpaRepository<CampaignAudience, Long> {

	long countByCampaignId(Long campaignId);

	@Query(value = """
			SELECT ca.*
			FROM campaign_audience ca
			JOIN campaign c ON c.id = ca.campaign_id
			WHERE ca.state = 'PENDING'
			  AND ca.exclusion_reason IS NULL
			  AND ca.next_action_at <= now()
			  AND c.status IN ('SCHEDULED', 'RUNNING')
			ORDER BY ca.id
			LIMIT :limit
			FOR UPDATE OF ca SKIP LOCKED
			""", nativeQuery = true)
	List<CampaignAudience> findDueForSend(@Param("limit") int limit);

	@Query(value = """
			SELECT COUNT(*)
			FROM campaign_audience_challan cac
			JOIN challan c ON c.id = cac.challan_id
			WHERE cac.audience_id = :audienceId
			  AND c.status = 'PENDING'
			""", nativeQuery = true)
	long countPendingChallansForAudience(@Param("audienceId") Long audienceId);

	@Query(value = "SELECT COUNT(*) FROM vehicle WHERE user_id = :userId", nativeQuery = true)
	long countVehiclesForUser(@Param("userId") String userId);

	@Query(value = """
			UPDATE campaign_audience
			SET leased_until = now() + interval '30 minutes'
			WHERE id IN (
			    SELECT ca.id
			    FROM campaign_audience ca
			    JOIN campaign c ON c.id = ca.campaign_id
			    WHERE ca.state = 'PENDING'
			      AND ca.exclusion_reason IS NULL
			      AND ca.next_action_at <= now()
			      AND (ca.leased_until IS NULL OR ca.leased_until <= now())
			      AND c.status IN ('SCHEDULED', 'RUNNING')
			    ORDER BY ca.next_action_at
			    LIMIT :limit
			    FOR UPDATE OF ca SKIP LOCKED
			)
			RETURNING id
			""", nativeQuery = true)
	List<Long> leaseDue(@Param("limit") int limit);

	@Modifying
	@Query(value = "UPDATE campaign_audience SET leased_until = NULL WHERE id = :id", nativeQuery = true)
	int release(@Param("id") Long id);

	@Modifying
	@Query(value = """
			UPDATE campaign_audience ca
			SET state = 'STOPPED', next_action_at = null, version = version + 1, updated_at = now()
			FROM citizen z
			WHERE z.user_id = ca.user_id
			  AND z.mobile = :mobile10
			  AND ca.state = 'PENDING'
			""", nativeQuery = true)
	int stopByMobile(@Param("mobile10") String mobile10);

	@Modifying
	@Query(value = """
			UPDATE campaign_audience ca
			SET next_action_at = :resumeAt, version = version + 1, updated_at = now()
			FROM citizen z
			WHERE z.user_id = ca.user_id
			  AND z.mobile = :mobile10
			  AND ca.state = 'PENDING'
			""", nativeQuery = true)
	int pauseByMobile(@Param("mobile10") String mobile10, @Param("resumeAt") Instant resumeAt);

	@Modifying
	@Query(value = """
			UPDATE campaign_audience ca
			SET state = 'PAID', next_action_at = null, version = version + 1, updated_at = now()
			WHERE ca.id IN (
			    SELECT DISTINCT cac.audience_id
			    FROM campaign_audience_challan cac
			    WHERE cac.challan_id = ANY(:challanIds)
			)
			  AND ca.state IN ('PENDING', 'SENT')
			  AND NOT EXISTS (
			    SELECT 1
			    FROM campaign_audience_challan cac2
			    JOIN challan c ON c.id = cac2.challan_id
			    WHERE cac2.audience_id = ca.id
			      AND c.status = 'PENDING'
			)
			""", nativeQuery = true)
	int markPaidWhenAllChallansSettled(@Param("challanIds") Long[] challanIds);
	
	@Query(value = """
	        SELECT CAST(COALESCE(SUM(cac.amount_paise), 0) AS BIGINT)
	        FROM campaign_audience_challan cac
	        JOIN challan c ON c.id = cac.challan_id
	        WHERE cac.audience_id = :audienceId
	          AND c.status = 'PENDING'
	        """, nativeQuery = true)
	long pendingPaiseForAudience(@Param("audienceId") Long audienceId);
}
