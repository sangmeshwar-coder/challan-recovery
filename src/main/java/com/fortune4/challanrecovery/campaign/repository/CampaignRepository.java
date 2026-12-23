package com.fortune4.challanrecovery.campaign.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.fortune4.challanrecovery.campaign.entity.Campaign;

import jakarta.persistence.LockModeType;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {

	interface AudienceSummaryProjection {
		long getPeopleWithUnpaidChallans();

		long getPeoplePendingAboveMin();

		long getExcludedInvalidMobile();

		long getExcludedDnd();

		long getExcludedOptedOut();

		long getExcludedPaidLast48h();

		long getPeopleAfterAlwaysLeftOut();

		long getExcludedHoldout();

		long getFinalPeople();

		long getTotalChallans();

		long getTotalPendingPaise();

		long getBandLt200();

		long getBand200();

		long getBand300();

		long getBand500();

		long getBand1k();

		long getBand2k();
	}

	String AUDIENCE_CTE = """
			WITH paid_48h AS (
			    SELECT DISTINCT v2.user_id
			    FROM payment p
			    JOIN challan c2 ON c2.id = p.challan_id
			    JOIN vehicle v2 ON v2.id = c2.vehicle_id
			    WHERE p.status = 'SUCCESS'
			      AND p.paid_at >= :cutoff48h
			),
			citizen_pool AS (
			    SELECT z.user_id,
			           MAX(z.mobile) AS mobile,
			           MAX(z.language) AS language,
			           COALESCE(SUM(c.amount_paise), 0) AS pending_paise,
			           COUNT(c.id) AS challan_count,
			           BOOL_OR(z.mobile_valid) AS mobile_valid,
			           BOOL_OR(z.dnd_registered) AS dnd_registered,
			           BOOL_OR(z.opted_out) AS opted_out,
			           MAX(z.holdout_group) AS holdout_group,
			           BOOL_OR(p48.user_id IS NOT NULL) AS paid_last_48h
			    FROM challan c
			    JOIN vehicle v ON v.id = c.vehicle_id
			    JOIN citizen z ON z.user_id = v.user_id
			    LEFT JOIN paid_48h p48 ON p48.user_id = z.user_id
			    WHERE c.status = 'PENDING'
			      AND (CAST(:minIssuedAt AS timestamptz) IS NULL OR c.issued_at <= CAST(:minIssuedAt AS timestamptz))
			      AND (:filterRanges = false OR EXISTS (SELECT 1 FROM jsonb_to_recordset(CAST(:rangesJson AS jsonb)) AS r(f timestamptz, t timestamptz) WHERE (r.f IS NULL OR c.issued_at >= r.f) AND (r.t IS NULL OR c.issued_at < r.t)))
			      AND (CAST(:vehicleType AS text) IS NULL OR v.vehicle_type = CAST(:vehicleType AS text))
			      AND (CAST(:offenceCode AS text) IS NULL OR c.offence_code = CAST(:offenceCode AS text))
			      AND (CAST(:language AS text) IS NULL OR z.language = CAST(:language AS text))
			      AND (CAST(:source AS text) IS NULL OR c.source = CAST(:source AS text))
			      AND (:filterDivisions = false OR c.division_code IN (:divisions))
			    GROUP BY z.user_id
			),
			classified AS (
			    SELECT *,
			           EXISTS (SELECT 1 FROM jsonb_to_recordset(CAST(:amountRangesJson AS jsonb)) AS a(lo bigint, hi bigint) WHERE (a.lo IS NULL OR pending_paise >= a.lo) AND (a.hi IS NULL OR pending_paise <= a.hi)) AS above_min,
			           (:exInvalid AND NOT mobile_valid) AS ex_invalid,
			           (:exDnd AND dnd_registered) AS ex_dnd,
			           (:exOptedOut AND opted_out) AS ex_opted_out,
			           (:exPaid48h AND paid_last_48h) AS ex_paid_48h,
			           (:exHoldout AND holdout_group IS NOT NULL AND LOWER(holdout_group) LIKE 'control%') AS ex_holdout
			    FROM citizen_pool
			)
			""";

	@Query(value = "SELECT DISTINCT division_code FROM challan WHERE division_code IS NOT NULL ORDER BY division_code", nativeQuery = true)
	List<String> findDistinctDivisions();

	@Query(value = "SELECT DISTINCT offence_code FROM challan WHERE offence_code IS NOT NULL ORDER BY offence_code", nativeQuery = true)
	List<String> findDistinctOffences();

	@Query(value = "SELECT DISTINCT language FROM citizen WHERE language IS NOT NULL ORDER BY language", nativeQuery = true)
	List<String> findDistinctLanguages();

	@Query(value = "SELECT DISTINCT source FROM challan WHERE source IS NOT NULL ORDER BY source", nativeQuery = true)
	List<String> findDistinctSources();

	@Query(value = "SELECT MAX(finished_at) FROM sync_run WHERE status = 'SUCCESS'", nativeQuery = true)
	Instant findLatestSyncTime();

	@Query(value = AUDIENCE_CTE + """
			SELECT
			    COUNT(*) AS peopleWithUnpaidChallans,
			    COUNT(*) FILTER (WHERE above_min) AS peoplePendingAboveMin,
			    COUNT(*) FILTER (WHERE above_min AND ex_invalid) AS excludedInvalidMobile,
			    COUNT(*) FILTER (WHERE above_min AND NOT ex_invalid AND ex_dnd) AS excludedDnd,
			    COUNT(*) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND ex_opted_out) AS excludedOptedOut,
			    COUNT(*) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND NOT ex_opted_out AND ex_paid_48h) AS excludedPaidLast48h,
			    COUNT(*) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND NOT ex_opted_out AND NOT ex_paid_48h) AS peopleAfterAlwaysLeftOut,
			    COUNT(*) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND NOT ex_opted_out AND NOT ex_paid_48h AND ex_holdout) AS excludedHoldout,
			    COUNT(*) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND NOT ex_opted_out AND NOT ex_paid_48h AND NOT ex_holdout) AS finalPeople,
			    COALESCE(SUM(challan_count) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND NOT ex_opted_out AND NOT ex_paid_48h AND NOT ex_holdout), 0) AS totalChallans,
			    COALESCE(SUM(pending_paise) FILTER (WHERE above_min AND NOT ex_invalid AND NOT ex_dnd AND NOT ex_opted_out AND NOT ex_paid_48h AND NOT ex_holdout), 0) AS totalPendingPaise,
			    COUNT(*) FILTER (WHERE pending_paise < 20000) AS bandLt200,
			    COUNT(*) FILTER (WHERE pending_paise >= 20000 AND pending_paise < 30000) AS band200,
			    COUNT(*) FILTER (WHERE pending_paise >= 30000 AND pending_paise < 50000) AS band300,
			    COUNT(*) FILTER (WHERE pending_paise >= 50000 AND pending_paise < 100000) AS band500,
			    COUNT(*) FILTER (WHERE pending_paise >= 100000 AND pending_paise < 200000) AS band1k,
			    COUNT(*) FILTER (WHERE pending_paise >= 200000) AS band2k
			FROM classified
			""", nativeQuery = true)
	AudienceSummaryProjection computeAudienceSummary(
			@Param("minIssuedAt") Instant minIssuedAt,
			@Param("filterRanges") boolean filterRanges,
			@Param("rangesJson") String rangesJson,
			@Param("vehicleType") String vehicleType,
			@Param("offenceCode") String offenceCode,
			@Param("language") String language,
			@Param("source") String source,
			@Param("filterDivisions") boolean filterDivisions,
			@Param("divisions") List<String> divisions,
			@Param("cutoff48h") Instant cutoff48h,
			@Param("amountRangesJson") String amountRangesJson,
			@Param("exInvalid") boolean exInvalid,
			@Param("exDnd") boolean exDnd,
			@Param("exOptedOut") boolean exOptedOut,
			@Param("exPaid48h") boolean exPaid48h,
			@Param("exHoldout") boolean exHoldout);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT c FROM Campaign c WHERE c.id = :id")
	Optional<Campaign> findByIdForUpdate(@Param("id") Long id);

	@Modifying
	@Query(value = AUDIENCE_CTE + """
			INSERT INTO campaign_audience (
			    campaign_id, user_id, mobile, language, pending_paise, challan_count,
			    is_holdout, exclusion_reason, state, current_step, next_action_at
			)
			SELECT :campaignId,
			       user_id,
			       mobile,
			       language,
			       pending_paise,
			       challan_count,
			       ex_holdout,
			       CASE
			           WHEN ex_invalid THEN 'INVALID_MOBILE'
			           WHEN ex_dnd THEN 'DND'
			           WHEN ex_opted_out THEN 'OPTED_OUT'
			           WHEN ex_paid_48h THEN 'PAID_48H'
			           WHEN ex_holdout THEN 'HOLDOUT'
			           ELSE NULL
			       END,
			       CASE
			           WHEN ex_invalid OR ex_dnd OR ex_opted_out OR ex_paid_48h OR ex_holdout THEN 'EXCLUDED'
			           ELSE 'PENDING'
			       END,
			       0,
			       CASE
			           WHEN ex_invalid OR ex_dnd OR ex_opted_out OR ex_paid_48h OR ex_holdout THEN CAST(NULL AS timestamptz)
			           ELSE CAST(:nextActionAt AS timestamptz)
			       END
			FROM classified
			WHERE above_min
			ON CONFLICT (campaign_id, user_id) DO NOTHING
			""", nativeQuery = true)
	int insertAudienceSnapshot(
			@Param("campaignId") Long campaignId,
			@Param("nextActionAt") Instant nextActionAt,
			@Param("minIssuedAt") Instant minIssuedAt,
			@Param("filterRanges") boolean filterRanges,
			@Param("rangesJson") String rangesJson,
			@Param("vehicleType") String vehicleType,
			@Param("offenceCode") String offenceCode,
			@Param("language") String language,
			@Param("source") String source,
			@Param("filterDivisions") boolean filterDivisions,
			@Param("divisions") List<String> divisions,
			@Param("cutoff48h") Instant cutoff48h,
			@Param("amountRangesJson") String amountRangesJson,
			@Param("exInvalid") boolean exInvalid,
			@Param("exDnd") boolean exDnd,
			@Param("exOptedOut") boolean exOptedOut,
			@Param("exPaid48h") boolean exPaid48h,
			@Param("exHoldout") boolean exHoldout);

	@Modifying
	@Query(value = """
			INSERT INTO campaign_audience_challan (audience_id, challan_id, amount_paise)
			SELECT ca.id, c.id, c.amount_paise
			FROM campaign_audience ca
			JOIN vehicle v ON v.user_id = ca.user_id
			JOIN challan c ON c.vehicle_id = v.id
			WHERE ca.campaign_id = :campaignId
			  AND ca.exclusion_reason IS NULL
			  AND c.status = 'PENDING'
			  AND (CAST(:minIssuedAt AS timestamptz) IS NULL OR c.issued_at <= CAST(:minIssuedAt AS timestamptz))
			  AND (:filterRanges = false OR EXISTS (SELECT 1 FROM jsonb_to_recordset(CAST(:rangesJson AS jsonb)) AS r(f timestamptz, t timestamptz) WHERE (r.f IS NULL OR c.issued_at >= r.f) AND (r.t IS NULL OR c.issued_at < r.t)))
			  AND (CAST(:vehicleType AS text) IS NULL OR v.vehicle_type = CAST(:vehicleType AS text))
			  AND (CAST(:offenceCode AS text) IS NULL OR c.offence_code = CAST(:offenceCode AS text))
			  AND (CAST(:source AS text) IS NULL OR c.source = CAST(:source AS text))
			  AND (:filterDivisions = false OR c.division_code IN (:divisions))
			ON CONFLICT (audience_id, challan_id) DO NOTHING
			""", nativeQuery = true)
	int insertAudienceChallans(
			@Param("campaignId") Long campaignId,
			@Param("minIssuedAt") Instant minIssuedAt,
			@Param("filterRanges") boolean filterRanges,
			@Param("rangesJson") String rangesJson,
			@Param("vehicleType") String vehicleType,
			@Param("offenceCode") String offenceCode,
			@Param("source") String source,
			@Param("filterDivisions") boolean filterDivisions,
			@Param("divisions") List<String> divisions);
	
	@Modifying
	@Query(value = """
	        UPDATE campaign_audience
	        SET current_node_id = :startNode,
	            node_entered_at = now(),
	            cycle_started_at = next_action_at,
	            cycle_no = 1,
	            updated_at = now()
	        WHERE campaign_id = :campaignId
	        """, nativeQuery = true)
	int initJourneyState(@Param("campaignId") Long campaignId, @Param("startNode") String startNode);
	
	@Query(value = """
			SELECT * FROM campaign
			WHERE status = 'DRAFT'
			AND name = :name
			AND filter_json = CAST(:filterJson AS jsonb)
			ORDER BY id DESC
			LIMIT 1
			""", nativeQuery = true)
	Optional<Campaign> findSameDraft(@Param("name") String name, @Param("filterJson") String filterJson);

	@Modifying
	@Query(value = "UPDATE campaign SET updated_at = now() WHERE id = :id", nativeQuery = true)
	int touch(@Param("id") Long id);
	
	@Query(value = """
			SELECT * FROM campaign
			WHERE status = 'DRAFT'
			AND name = :name
			AND filter_json = CAST(:filterJson AS jsonb)
			AND audience_rule_set_id IS NOT DISTINCT FROM CAST(:ruleSetId AS BIGINT)
			ORDER BY id DESC
			LIMIT 1
			""", nativeQuery = true)
	Optional<Campaign> findSameDraft(@Param("name") String name,
			@Param("filterJson") String filterJson,
			@Param("ruleSetId") Long ruleSetId);
	
	@Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtext(:key)) AS text)", nativeQuery = true)
	String lockKey(@Param("key") String key);

	@Modifying
	@Query(value = "UPDATE campaign SET status = 'RUNNING', updated_at = now() WHERE id = :id AND status = 'SCHEDULED'", nativeQuery = true)
	int markRunning(@Param("id") Long id);

	@Modifying
	@Query(value = "UPDATE campaign SET status = 'DRAFT', updated_at = now() WHERE id = :id AND status = 'PREPARING'", nativeQuery = true)
	int revertPreparingToDraft(@Param("id") Long id);
	
	@Query(value = "SELECT set_config('work_mem', '128MB', true)", nativeQuery = true)
	String useLargerWorkMem();
}
