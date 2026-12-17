package com.fortune4.challanrecovery.campaign.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.fortune4.challanrecovery.campaign.entity.MessageLog;

public interface MessageLogRepository extends JpaRepository<MessageLog, Long> {

	Optional<MessageLog> findByClientRef(String clientRef);

	Optional<MessageLog> findByProviderMsgId(String providerMsgId);

	@Query(value = """
			SELECT COUNT(*)
			FROM message_log m
			JOIN campaign_audience ca ON ca.id = m.audience_id
			WHERE ca.user_id = :userId
			  AND m.status IN ('SUBMITTED', 'DELIVERED', 'READ')
			  AND m.created_at >= :since
			""", nativeQuery = true)
	long countRecentMessagesForUser(@Param("userId") String userId, @Param("since") Instant since);

	Optional<MessageLog> findFirstByAudienceIdAndCycleNoOrderByIdDesc(Long audienceId, int cycleNo);

	@Query(value = """
	        SELECT COUNT(*)
	        FROM message_log
	        WHERE audience_id = :audienceId
	          AND node_id = :nodeId
	          AND cycle_no = :cycleNo
	          AND status = 'FAILED'
	        """, nativeQuery = true)
	long countFailedAttemptsForNode(@Param("audienceId") Long audienceId,
	        @Param("nodeId") String nodeId, @Param("cycleNo") int cycleNo);
}
