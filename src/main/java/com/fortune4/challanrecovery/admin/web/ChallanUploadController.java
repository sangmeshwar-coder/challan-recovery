package com.fortune4.challanrecovery.admin.web;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.fortune4.challanrecovery.challan.repository.ChallanRepository;
import com.fortune4.challanrecovery.imports.dto.SyncRunResponse;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.RejectedRecordRepository;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;
import com.fortune4.challanrecovery.imports.service.ChallanFileImportService;
import com.fortune4.challanrecovery.imports.service.PaymentFileImportService;
import com.fortune4.challanrecovery.imports.service.SyncJobQueue;
import com.fortune4.challanrecovery.imports.service.SyncService;
import com.fortune4.challanrecovery.imports.service.UserFileImportService;

@Controller
@AdminPanelController
@RequestMapping("/admin/data-sync")
public class ChallanUploadController {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final Set<String> VALID_SOURCES = Set.of("echallan", "state_portal", "payments", "users");

	public record AdminRunHistoryItem(Long runId, String source, String jobType, SyncRunStatus status,
			OffsetDateTime startedAt, OffsetDateTime finishedAt, String duration, int recordsReceived,
			int recordsInserted, int recordsUpdated, int recordsUnchanged, int recordsRejected, String errorMessage) {
	}

	public record PaymentChallanRow(String challanNo, String vehicleNo, String status, long amountPaise) {
	}

	public record PaymentRunSummary(Long runId, long challansMarkedPaid, long challansReopened,
			List<PaymentChallanRow> sampleChallans) {
	}

	private final ChallanFileImportService fileService;
	private final PaymentFileImportService paymentFileService;
	private final UserFileImportService userFileService;
	private final SyncService syncService;
	private final RejectedRecordRepository rejects;
	private final SyncJobQueue jobQueue;
	private final JdbcTemplate jdbc;
	private final SyncRunRepository syncRuns;
	private final ChallanRepository challans;

	public ChallanUploadController(ChallanFileImportService fileService, PaymentFileImportService paymentFileService,
			UserFileImportService userFileService, SyncService syncService, RejectedRecordRepository rejects,
			SyncJobQueue jobQueue, JdbcTemplate jdbc, SyncRunRepository syncRuns, ChallanRepository challans) {
		this.fileService = fileService;
		this.paymentFileService = paymentFileService;
		this.userFileService = userFileService;
		this.syncService = syncService;
		this.rejects = rejects;
		this.jobQueue = jobQueue;
		this.jdbc = jdbc;
		this.syncRuns = syncRuns;
		this.challans = challans;
	}

	@GetMapping
	public String page(@RequestParam(required = false) String source, Model model) {
		String activeFilter = normalizeSource(source);
		model.addAttribute("sources", List.of("echallan", "state_portal", "payments"));
		model.addAttribute("selectedSource", activeFilter);
		model.addAttribute("runs", fetchHistory(activeFilter));
		return "admin/data-sync";
	}

	@GetMapping("/runs")
	@ResponseBody
	public List<AdminRunHistoryItem> recentRuns(@RequestParam(required = false) String source) {
		return fetchHistory(normalizeSource(source));
	}

	@GetMapping("/{source}/runs/{runId}")
	@ResponseBody
	public SyncRunResponse runStatus(@PathVariable String source, @PathVariable Long runId) {
		return SyncRunResponse.from(syncService.getRun(source, runId));
	}

	@GetMapping("/runs/{runId}/rejects")
	@ResponseBody
	public List<RejectedRecord> runRejects(@PathVariable Long runId) {
		return rejects.findTop200BySyncRunIdOrderByIdAsc(runId);
	}

	@GetMapping("/runs/{runId}/payment-summary")
	@ResponseBody
	public PaymentRunSummary paymentRunSummary(@PathVariable Long runId) {
		var run = syncService.getRun("payments", runId);
		Instant start = run.getStartedAt();
		Instant end = run.getFinishedAt() != null ? run.getFinishedAt() : Instant.now();

		long paidCount = challans.countPaidChallansUpdatedBetween(start, end);
		long reopenedCount = challans.countReopenedChallansUpdatedBetween(start, end);
		List<PaymentChallanRow> samples = challans.findPaymentImpactedChallansBetween(start, end).stream()
				.map(p -> new PaymentChallanRow(p.getChallanNo(), p.getVehicleNo(), p.getStatus(), p.getAmountPaise()))
				.toList();

		return new PaymentRunSummary(runId, paidCount, reopenedCount, samples);
	}

	@PostMapping("/{source}/run")
	public String runNow(@PathVariable String source, RedirectAttributes ra) {
		try {
			if (syncRuns.existsBySourceAndStatus(source, SyncRunStatus.RUNNING)) {
				ra.addFlashAttribute("error", "An import for " + source + " is already running.");
			    return "redirect:/admin/data-sync";
			}
			var run = syncService.startRun(source);
			jobQueue.enqueueApiSync(run.getId(), source);
			ra.addFlashAttribute("ok", "Run #" + run.getId() + " queued for " + source + ".");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/admin/data-sync";
	}

	@PostMapping("/upload")
	public String upload(@RequestParam("source") String source, @RequestParam("file") MultipartFile file,
			@RequestParam(value = "checksum", required = false) MultipartFile checksum, RedirectAttributes ra) {
		try {
			if (syncRuns.existsBySourceAndStatus(source, SyncRunStatus.RUNNING)) {
				ra.addFlashAttribute("error", "An import for " + source + " is already running.");
			    return "redirect:/admin/data-sync";
			}
			var run = fileService.enqueueFileImport(source, file, checksum);
			ra.addFlashAttribute("ok", "File queued for import. Run #" + run.getId() + " started for " + source + ".");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/admin/data-sync";
	}

	@PostMapping("/upload-payments")
	public String uploadPayments(@RequestParam("file") MultipartFile file,
			@RequestParam(value = "checksum", required = false) MultipartFile checksum, RedirectAttributes ra) {
		try {
			if (syncRuns.existsBySourceAndStatus("payments", SyncRunStatus.RUNNING)) {
				ra.addFlashAttribute("error", "An import for " + "payments" + " is already running.");
			    return "redirect:/admin/data-sync";
			}
			var run = paymentFileService.enqueueFileImport(file, checksum);
			ra.addFlashAttribute("ok",
					"Payment file queued for import. Run #" + run.getId() + " started for payments.");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/admin/data-sync";
	}

	@PostMapping("/upload-users")
	public String uploadUsers(@RequestParam("file") MultipartFile file,
			@RequestParam(value = "checksum", required = false) MultipartFile checksum, RedirectAttributes ra) {
		try {
			if (syncRuns.existsBySourceAndStatus("users", SyncRunStatus.RUNNING)) {
				ra.addFlashAttribute("error", "An import for users is already running.");
				return "redirect:/admin/data-sync";
			}
			var run = userFileService.enqueueFileImport(file, checksum);
			ra.addFlashAttribute("ok",
					"Users file queued for import. Run #" + run.getId() + " started for users.");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/admin/data-sync";
	}

	private List<AdminRunHistoryItem> fetchHistory(String sourceFilter) {
		String sql = """
				SELECT r.id, r.source, r.status, r.started_at, r.finished_at,
				       r.records_received, r.records_inserted, r.records_updated,
				       r.records_unchanged, r.records_rejected, r.error_message,
				       COALESCE(j.job_type, 'API_SYNC') AS job_type
				FROM sync_run r
				LEFT JOIN LATERAL (
				    SELECT job_type FROM sync_job
				    WHERE sync_run_id = r.id
				    ORDER BY id DESC
				    LIMIT 1
				) j ON TRUE
				""" + (sourceFilter != null ? "WHERE r.source = ? " : "")
				+ "ORDER BY r.started_at DESC, r.id DESC LIMIT 50";

		Object[] args = sourceFilter != null ? new Object[] { sourceFilter } : new Object[0];
		return jdbc.query(sql, (rs, rowNum) -> {
			Timestamp startTs = rs.getTimestamp("started_at");
			Timestamp endTs = rs.getTimestamp("finished_at");
			Instant start = startTs != null ? startTs.toInstant() : null;
			Instant end = endTs != null ? endTs.toInstant() : null;
			String jobType = "FILE_IMPORT".equals(rs.getString("job_type")) ? "File" : "API";

			return new AdminRunHistoryItem(rs.getLong("id"), rs.getString("source"), jobType,
					SyncRunStatus.valueOf(rs.getString("status")), ist(start), ist(end), formatDuration(start, end),
					rs.getInt("records_received"), rs.getInt("records_inserted"), rs.getInt("records_updated"),
					rs.getInt("records_unchanged"), rs.getInt("records_rejected"), rs.getString("error_message"));
		}, args);
	}

	private static String normalizeSource(String source) {
		if (source == null || source.isBlank()) {
			return null;
		}
		String trimmed = source.trim();
		return VALID_SOURCES.contains(trimmed) ? trimmed : null;
	}

	private static OffsetDateTime ist(Instant i) {
		return i == null ? null : i.atZone(IST).toOffsetDateTime();
	}

	private static String formatDuration(Instant start, Instant end) {
		if (start == null || end == null) {
			return "—";
		}
		long secs = Math.max(0, Duration.between(start, end).toSeconds());
		if (secs < 60) {
			return secs + "s";
		}
		long mins = secs / 60;
		long rem = secs % 60;
		return mins + "m " + rem + "s";
	}
}
