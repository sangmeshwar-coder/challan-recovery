package com.fortune4.challanrecovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fortune4.challanrecovery.imports.client.ChallanPortalClient;
import com.fortune4.challanrecovery.imports.client.PaymentPortalClient;
import com.fortune4.challanrecovery.imports.client.PortalHttpClient;
import com.fortune4.challanrecovery.imports.dto.PaymentPage;
import com.fortune4.challanrecovery.imports.dto.PortalChallan;
import com.fortune4.challanrecovery.imports.dto.PortalPage;
import com.fortune4.challanrecovery.imports.dto.PortalPayment;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.service.ChallanFileImportService;
import com.fortune4.challanrecovery.imports.service.ChallanImportService;
import com.fortune4.challanrecovery.imports.service.SyncJobQueue;
import com.fortune4.challanrecovery.imports.service.SyncService;
import com.sun.net.httpserver.HttpServer;

@SpringBootTest
@ActiveProfiles("test")
class SyncBatchAndQueueTest {

	@FunctionalInterface
	interface PortalHandler {
		PortalPage fetch(String source, Instant updatedSince, String cursor);
	}

	@FunctionalInterface
	interface PaymentHandler {
		PaymentPage fetch(Instant updatedSince, String cursor);
	}

	static class StubPortalClient implements ChallanPortalClient {
		volatile PortalHandler handler = (s, u, c) -> new PortalPage(List.of(), null, false);

		@Override
		public PortalPage fetchPending(String source, Instant updatedSince, String cursor) {
			return handler.fetch(source, updatedSince, cursor);
		}
	}

	static class StubPaymentPortalClient implements PaymentPortalClient {
		volatile PaymentHandler handler = (u, c) -> new PaymentPage(List.of(), null);

		@Override
		public PaymentPage fetchPayments(Instant updatedSince, String cursor) {
			return handler.fetch(updatedSince, cursor);
		}
	}

	@TestConfiguration
	static class StubConfig {
		@Bean
		@Primary
		StubPortalClient stubPortalClient() {
			return new StubPortalClient();
		}

		@Bean
		@Primary
		StubPaymentPortalClient stubPaymentPortalClient() {
			return new StubPaymentPortalClient();
		}
	}

	@Autowired
	WebApplicationContext wac;
	@Autowired
	ChallanImportService importService;
	@Autowired
	SyncService syncService;
	@Autowired
	ChallanFileImportService fileService;
	@Autowired
	SyncJobQueue jobQueue;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	StubPortalClient stubPortal;
	@Autowired
	StubPaymentPortalClient stubPaymentPortal;
	@Value("${spring.servlet.multipart.max-file-size}")
	String maxFileSize;
	@Value("${spring.servlet.multipart.max-request-size}")
	String maxRequestSize;

	MockMvc mvc;
	String prefix;
	final List<Long> createdRunIds = new ArrayList<>();

	@BeforeEach
	void setup() {
		mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
		prefix = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
		stubPortal.handler = (s, u, c) -> new PortalPage(List.of(), null, false);
		stubPaymentPortal.handler = (u, c) -> new PaymentPage(List.of(), null);
		jobQueue.recoverOnStartup();
	}

	@AfterEach
	void cleanup() {
		for (Long runId : createdRunIds) {
			jdbc.update("DELETE FROM rejected_record WHERE sync_run_id = ?", runId);
			jdbc.update("DELETE FROM sync_job WHERE sync_run_id = ?", runId);
			jdbc.update("DELETE FROM sync_run WHERE id = ?", runId);
		}
		createdRunIds.clear();
		jdbc.update("DELETE FROM payment WHERE challan_id IN (SELECT id FROM challan WHERE challan_no LIKE ?)",
				prefix + "%");
		jdbc.update("DELETE FROM challan WHERE challan_no LIKE ?", prefix + "%");
	}

	@Test
	void batchApiImportHandlesMultiPageInsertUpdateUnchangedAndRejects() {
		Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
		Instant t2 = Instant.parse("2026-12-01T12:00:00Z");

		List<PortalChallan> page1 = new ArrayList<>();
		for (int i = 0; i < 1000; i++) {
			page1.add(validPortalChallan(prefix + "-" + i, 50000L, "Ravi", "9876543210", t1));
		}
		List<PortalChallan> page2 = new ArrayList<>();
		for (int i = 1000; i < 1500; i++) {
			page2.add(validPortalChallan(prefix + "-" + i, 60000L, "Asha", null, t1));
		}
		// One invalid row (zero amount) + one update for row 0 with null ownerName/mobile
		page2.add(validPortalChallan(prefix + "-BAD", 0L, "Bad", null, t1));
		page2.add(validPortalChallan(prefix + "-0", 75000L, null, null, t2));
		// One unchanged row (same timestamp t1)
		page2.add(validPortalChallan(prefix + "-1", 50000L, "Ravi", "9876543210", t1));

		stubPortal.handler = (source, since, cursor) -> {
			if (cursor == null) {
				return new PortalPage(page1, "c2", true);
			}
			if ("c2".equals(cursor)) {
				return new PortalPage(page2, null, false);
			}
			throw new IllegalStateException("Unexpected cursor: " + cursor);
		};

		SyncRun run = importService.runImport("echallan");
		createdRunIds.add(run.getId());

		assertThat(run.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(run.getRecordsReceived()).isEqualTo(1503);
		assertThat(run.getRecordsInserted()).isEqualTo(1500);
		assertThat(run.getRecordsUpdated()).isEqualTo(1);
		assertThat(run.getRecordsUnchanged()).isEqualTo(1);
		assertThat(run.getRecordsRejected()).isEqualTo(1);

		var updatedRow = jdbc.queryForMap(
				"SELECT amount_paise, owner_name, owner_mobile FROM challan WHERE challan_no = ?", prefix + "-0");
		assertThat(((Number) updatedRow.get("amount_paise")).longValue()).isEqualTo(75000L);
		assertThat(updatedRow.get("owner_name")).isEqualTo("Ravi");
		assertThat(updatedRow.get("owner_mobile")).isEqualTo("9876543210");
	}

	@Test
	void asyncCsvUploadProcessesInChunksViaQueueAndCleansUp() throws Exception {
		StringBuilder csv = new StringBuilder(
				"challan_no,vehicle_no,vehicle_type,offence_code,offence_desc,amount_paise,issued_at,location,division_code,status,owner_name,owner_mobile,evidence_url,due_date,updated_at\n");
		for (int i = 0; i < 2200; i++) {
			csv.append(prefix).append("-CSV-").append(i)
					.append(",MH12AB1234,CAR,SIG-01,Signal jump,100000,2026-12-01T08:00:00Z,Pune,PUN-1,PENDING,Test,9876543210,,2026-12-31,2026-12-01T09:00:00Z\n");
		}
		csv.append(prefix).append("-CSV-BAD")
				.append(",MH12AB1234,CAR,SIG-01,Signal jump,not-a-number,2026-12-01T08:00:00Z,Pune,PUN-1,PENDING,Test,9876543210,,2026-12-31,2026-12-01T09:00:00Z\n");

		byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
		String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));

		MockMultipartFile csvFile = new MockMultipartFile("file", "challans_state_20261201_1200.csv", "text/csv",
				bytes);
		MockMultipartFile checksumFile = new MockMultipartFile("checksum", "challans_state_20261201_1200.sha256",
				"text/plain", (sha + " 2201").getBytes(StandardCharsets.UTF_8));

		SyncRun started = fileService.enqueueFileImport("state_portal", csvFile, checksumFile);
		createdRunIds.add(started.getId());

		SyncRun finished = awaitRunFinished("state_portal", started.getId());
		assertThat(finished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(finished.getRecordsReceived()).isEqualTo(2201);
		assertThat(finished.getRecordsInserted()).isEqualTo(2200);
		assertThat(finished.getRecordsRejected()).isEqualTo(1);

		String jobStatus = jdbc.queryForObject("SELECT status FROM sync_job WHERE sync_run_id = ?", String.class,
				started.getId());
		assertThat(jobStatus).isEqualTo("COMPLETED");
	}

	@Test
	void apiSyncControllerQueuesJobAndReturnsAccepted() throws Exception {
		stubPortal.handler = (s, u, c) -> new PortalPage(
				List.of(validPortalChallan(prefix + "-API-1", 50000L, "ApiUser", "9999999999",
						Instant.parse("2026-12-01T10:00:00Z"))),
				null, false);

		mvc.perform(post("/v1/admin/sync/echallan/runs")
				.with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_admin"))))
				.andExpect(status().isAccepted())
				.andExpect(header().exists("Location"))
				.andExpect(jsonPath("$.status").value("RUNNING"));

		Long latestRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'echallan' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(latestRunId);

		SyncRun finished = awaitRunFinished("echallan", latestRunId);
		assertThat(finished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);

		mvc.perform(get("/v1/admin/sync/echallan/runs/" + latestRunId)
				.with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_admin"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.run_id").value(latestRunId))
				.andExpect(jsonPath("$.status").value("SUCCESS"))
				.andExpect(jsonPath("$.records_inserted").value(1));
	}

	@Test
	void adminPanelGetAndAsyncPostEndpointsWorkProperly() throws Exception {
		stubPortal.handler = (s, u, c) -> new PortalPage(
				List.of(validPortalChallan(prefix + "-ADM-1", 50000L, "AdminTest", "9999999999",
						Instant.parse("2026-12-01T10:00:00Z"))),
				null, false);

		mvc.perform(post("/admin/data-sync/echallan/run").with(csrf()).with(user("admin@test.local")
				.authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/admin/data-sync"));

		Long latestRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'echallan' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(latestRunId);

		SyncRun finished = awaitRunFinished("echallan", latestRunId);
		assertThat(finished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);

		// Admin panel HTML GET
		mvc.perform(get("/admin/data-sync").with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().isOk());

		// Admin panel JSON polling GET (list)
		mvc.perform(get("/admin/data-sync/runs").accept(MediaType.APPLICATION_JSON)
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].run_id").value(latestRunId))
				.andExpect(jsonPath("$[0].status").value("SUCCESS"));

		// Admin panel GET single run (even with browser navigation headers)
		mvc.perform(get("/admin/data-sync/echallan/runs/" + latestRunId)
				.header("Sec-Fetch-Mode", "navigate")
				.accept(MediaType.TEXT_HTML, MediaType.APPLICATION_JSON)
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.run_id").value(latestRunId))
				.andExpect(jsonPath("$.records_inserted").value(1));
	}

	@Test
	void adminUploadEndpointQueuesFileAsynchronously() throws Exception {
		String csv = "challan_no,vehicle_no,vehicle_type,offence_code,offence_desc,amount_paise,issued_at,division_code,status,updated_at\n"
				+ prefix
				+ "-UPL-1,MH12XY9999,TWO_WHEELER,SIG-02,No helmet,50000,2026-12-01T08:00:00Z,PUN-1,PENDING,2026-12-01T09:00:00Z\n";
		MockMultipartFile file = new MockMultipartFile("file", "challans_state_20261201_1201.csv", "text/csv",
				csv.getBytes(StandardCharsets.UTF_8));

		mvc.perform(multipart("/admin/data-sync/upload").file(file).param("source", "state_portal").with(csrf())
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/admin/data-sync"));

		Long latestRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'state_portal' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(latestRunId);

		SyncRun finished = awaitRunFinished("state_portal", latestRunId);
		assertThat(finished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(finished.getRecordsInserted()).isEqualTo(1);
	}

	@Test
	void recoverOnStartupClearsStaleRunningLock() {
		SyncRun orphaned = importService.startRun("echallan");
		createdRunIds.add(orphaned.getId());
		jdbc.update("""
				INSERT INTO sync_job (sync_run_id, source, job_type, status)
				VALUES (?, 'echallan', 'API_SYNC', 'RUNNING')
				""", orphaned.getId());

		jobQueue.recoverOnStartup();

		SyncRun recovered = importService.getRun("echallan", orphaned.getId());
		assertThat(recovered.getStatus()).isEqualTo(SyncRunStatus.FAILED);
		assertThat(recovered.getErrorMessage()).contains("restart");

		String jobStatus = jdbc.queryForObject("SELECT status FROM sync_job WHERE sync_run_id = ?", String.class,
				orphaned.getId());
		assertThat(jobStatus).isEqualTo("FAILED");
	}

	@Test
	void portalHttpClientRetriesTransient5xxResponses() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/challans", exchange -> {
			int n = calls.incrementAndGet();
			if (n == 1) {
				byte[] body = "temporary error".getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(503, body.length);
				try (OutputStream os = exchange.getResponseBody()) {
					os.write(body);
				}
				return;
			}
			byte[] ok = "{\"data\":[],\"next_cursor\":null,\"has_more\":false}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, ok.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(ok);
			}
		});
		server.start();
		try {
			int port = server.getAddress().getPort();
			PortalHttpClient httpClient = new PortalHttpClient("http://127.0.0.1:" + port);
			PortalPage page = httpClient.fetchPending("echallan", null, null);
			assertThat(page).isNotNull();
			assertThat(page.hasMore()).isFalse();
			assertThat(calls.get()).isEqualTo(2);
		} finally {
			server.stop(0);
		}
	}

	@Test
	void batchPaymentImportHandlesMultiPageUpsertsReversalsAndRejects() throws Exception {
		Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
		Instant t2 = Instant.parse("2026-12-01T12:00:00Z");

		List<PortalChallan> challansPage1 = new ArrayList<>();
		List<PortalChallan> challansPage2 = new ArrayList<>();
		for (int i = 0; i < 1200; i++) {
			PortalChallan ch = validPortalChallan(prefix + "-PAY-" + i, 100000L, "Payer", "9876543210", t1);
			if (i < 1000) {
				challansPage1.add(ch);
			} else {
				challansPage2.add(ch);
			}
		}
		stubPortal.handler = (s, u, cursor) -> cursor == null ? new PortalPage(challansPage1, "p2", true)
				: new PortalPage(challansPage2, null, false);
		SyncRun challanRun = importService.runImport("echallan");
		createdRunIds.add(challanRun.getId());
		assertThat(challanRun.getRecordsInserted()).isEqualTo(1200);

		List<PortalPayment> payPage1 = new ArrayList<>();
		for (int i = 0; i < 1000; i++) {
			payPage1.add(validPortalPayment(prefix + "-PAY-" + i, "SUCCESS", 100000L, "RCPT-" + i, t1));
		}
		List<PortalPayment> payPage2 = new ArrayList<>();
		for (int i = 1000; i < 1200; i++) {
			payPage2.add(validPortalPayment(prefix + "-PAY-" + i, "SUCCESS", 100000L, "RCPT-" + i, t1));
		}
		// Reversal on -PAY-0 (same receipt, newer updatedAt -> should reopen challan to PENDING)
		payPage2.add(validPortalPayment(prefix + "-PAY-0", "REVERSED", 100000L, "RCPT-0", t2));
		// Unchanged duplicate on -PAY-1 (same updatedAt)
		payPage2.add(validPortalPayment(prefix + "-PAY-1", "SUCCESS", 100000L, "RCPT-1", t1));
		// Unknown challan and zero amount rejects
		payPage2.add(validPortalPayment(prefix + "-MISSING", "SUCCESS", 100000L, "RCPT-X", t1));
		payPage2.add(validPortalPayment(prefix + "-PAY-2", "SUCCESS", 0L, "RCPT-ZERO", t1));

		stubPaymentPortal.handler = (since, cursor) -> cursor == null ? new PaymentPage(payPage1, "pp2")
				: new PaymentPage(payPage2, null);

		mvc.perform(post("/v1/admin/sync/payments/runs")
				.with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_admin"))))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.source").value("payments"))
				.andExpect(jsonPath("$.status").value("RUNNING"));

		Long payRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'payments' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(payRunId);

		SyncRun finished = awaitRunFinished("payments", payRunId);
		assertThat(finished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(finished.getRecordsReceived()).isEqualTo(1204);
		assertThat(finished.getRecordsInserted()).isEqualTo(1200);
		assertThat(finished.getRecordsUpdated()).isEqualTo(1);
		assertThat(finished.getRecordsUnchanged()).isEqualTo(1);
		assertThat(finished.getRecordsRejected()).isEqualTo(2);

		String status0 = jdbc.queryForObject("SELECT status FROM challan WHERE challan_no = ?", String.class,
				prefix + "-PAY-0");
		String status1 = jdbc.queryForObject("SELECT status FROM challan WHERE challan_no = ?", String.class,
				prefix + "-PAY-1");
		String status1199 = jdbc.queryForObject("SELECT status FROM challan WHERE challan_no = ?", String.class,
				prefix + "-PAY-1199");
		assertThat(status0).isEqualTo("PENDING");
		assertThat(status1).isEqualTo("PAID");
		assertThat(status1199).isEqualTo("PAID");
	}

	@Test
	void adminPanelSupportsPaymentsAsyncRunAndUnlimitedMultipartConfig() throws Exception {
		assertThat(maxFileSize).isEqualTo("-1");
		assertThat(maxRequestSize).isEqualTo("-1");

		Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
		stubPortal.handler = (s, u, c) -> new PortalPage(
				List.of(validPortalChallan(prefix + "-ADMPAY-1", 50000L, "PayAdmin", "9876543210", t1)), null, false);
		SyncRun chRun = importService.runImport("echallan");
		createdRunIds.add(chRun.getId());

		stubPaymentPortal.handler = (since, cursor) -> new PaymentPage(
				List.of(validPortalPayment(prefix + "-ADMPAY-1", "SUCCESS", 50000L, "RCPT-ADMPAY-1", t1)), null);

		mvc.perform(post("/admin/data-sync/payments/run").with(csrf())
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/admin/data-sync"));

		Long payRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'payments' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(payRunId);

		SyncRun finished = awaitRunFinished("payments", payRunId);
		assertThat(finished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);

		mvc.perform(get("/admin/data-sync/payments/runs/" + payRunId)
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.source").value("payments"))
				.andExpect(jsonPath("$.records_inserted").value(1));
	}

	@Test
	void adminUploadPaymentCsvAndXlsxAndInspectHistoryAndRejects() throws Exception {
		Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
		stubPortal.handler = (s, u, c) -> new PortalPage(
				List.of(
						validPortalChallan(prefix + "-PCSV-1", 50000L, "CsvPayer", "9876543210", t1),
						validPortalChallan(prefix + "-PXLS-1", 100000L, "XlsPayer", "9876543211", t1)),
				null, false);
		SyncRun chRun = importService.runImport("echallan");
		createdRunIds.add(chRun.getId());

		// 1) Payment CSV upload with IST timestamp and invalid row for reject inspection
		String csv = "challan_no,payment_status,amount_paise,paid_at,payment_channel,receipt_ref\n"
				+ prefix + "-PCSV-1,SUCCESS,50000,2026-12-01 14:30:00,WEBSITE,RCPT-PCSV-1\n"
				+ prefix + "-NO-SUCH,SUCCESS,50000,2026-12-01 14:35:00,POS,RCPT-PCSV-2\n";
		MockMultipartFile csvFile = new MockMultipartFile("file", "payments.csv", "text/csv",
				csv.getBytes(StandardCharsets.UTF_8));

		mvc.perform(multipart("/admin/data-sync/upload-payments").file(csvFile).with(csrf())
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/admin/data-sync"));

		Long csvRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'payments' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(csvRunId);

		SyncRun csvFinished = awaitRunFinished("payments", csvRunId);
		assertThat(csvFinished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(csvFinished.getRecordsInserted()).isEqualTo(1);
		assertThat(csvFinished.getRecordsRejected()).isEqualTo(1);

		// History filter + File type + Rejects GET endpoints
		mvc.perform(get("/admin/data-sync/runs").param("source", "payments")
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].run_id").value(csvRunId))
				.andExpect(jsonPath("$[0].job_type").value("File"))
				.andExpect(jsonPath("$[0].records_rejected").value(1));

		mvc.perform(get("/admin/data-sync/runs/" + csvRunId + "/rejects")
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].challan_no").value(prefix + "-NO-SUCH"))
				.andExpect(jsonPath("$[0].reason_code").value("UNKNOWN_CHALLAN"));

		// 2) Payment Excel (.xlsx) upload
		byte[] xlsxBytes = buildMinimalXlsx(prefix + "-PXLS-1", "SUCCESS", "100000", "2026-12-01T15:00:00+05:30",
				"APP", "RCPT-PXLS-1");
		MockMultipartFile xlsxFile = new MockMultipartFile("file", "payments_dec.xlsx",
				"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsxBytes);

		mvc.perform(multipart("/admin/data-sync/upload-payments").file(xlsxFile).with(csrf())
				.with(user("admin@test.local").authorities(() -> "PERM_SYNC_HEALTH")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/admin/data-sync"));

		Long xlsxRunId = jdbc.queryForObject(
				"SELECT id FROM sync_run WHERE source = 'payments' ORDER BY id DESC LIMIT 1", Long.class);
		createdRunIds.add(xlsxRunId);

		SyncRun xlsxFinished = awaitRunFinished("payments", xlsxRunId);
		assertThat(xlsxFinished.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(xlsxFinished.getRecordsInserted()).isEqualTo(1);

		String statusCsv = jdbc.queryForObject("SELECT status FROM challan WHERE challan_no = ?", String.class,
				prefix + "-PCSV-1");
		String statusXlsx = jdbc.queryForObject("SELECT status FROM challan WHERE challan_no = ?", String.class,
				prefix + "-PXLS-1");
		assertThat(statusCsv).isEqualTo("PAID");
		assertThat(statusXlsx).isEqualTo("PAID");
	}

	private static byte[] buildMinimalXlsx(String challanNo, String status, String amountPaise, String paidAt,
			String channel, String receiptRef) throws Exception {
		List<String> strings = List.of("challan_no", "payment_status", "amount_paise", "paid_at", "payment_channel",
				"receipt_ref", challanNo, status, paidAt, channel, receiptRef);
		StringBuilder ss = new StringBuilder(
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?><sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
		for (String s : strings) {
			ss.append("<si><t>").append(s).append("</t></si>");
		}
		ss.append("</sst>");

		String sheet = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
				+ "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
				+ "<row r=\"1\">"
				+ "<c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c>"
				+ "<c r=\"C1\" t=\"s\"><v>2</v></c><c r=\"D1\" t=\"s\"><v>3</v></c>"
				+ "<c r=\"E1\" t=\"s\"><v>4</v></c><c r=\"F1\" t=\"s\"><v>5</v></c>"
				+ "</row>"
				+ "<row r=\"2\">"
				+ "<c r=\"A2\" t=\"s\"><v>6</v></c><c r=\"B2\" t=\"s\"><v>7</v></c>"
				+ "<c r=\"C2\"><v>" + amountPaise + "</v></c><c r=\"D2\" t=\"s\"><v>8</v></c>"
				+ "<c r=\"E2\" t=\"s\"><v>9</v></c><c r=\"F2\" t=\"s\"><v>10</v></c>"
				+ "</row>"
				+ "</sheetData></worksheet>";

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (ZipOutputStream zos = new ZipOutputStream(baos)) {
			zos.putNextEntry(new ZipEntry("xl/sharedStrings.xml"));
			zos.write(ss.toString().getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();
			zos.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
			zos.write(sheet.getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();
		}
		return baos.toByteArray();
	}

	private SyncRun awaitRunFinished(String source, Long runId) throws InterruptedException {
		long deadline = System.currentTimeMillis() + Duration.ofSeconds(15).toMillis();
		while (System.currentTimeMillis() < deadline) {
			SyncRun run = syncService.getRun(source, runId);
			if (run.getStatus() != SyncRunStatus.RUNNING) {
				return run;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("Timed out waiting for run " + runId + " to finish");
	}

	private static PortalChallan validPortalChallan(String challanNo, Long amountPaise, String ownerName,
			String ownerMobile, Instant updatedAt) {
		return new PortalChallan(challanNo, "MH12AB1234", "CAR", "SIG-01", "Signal jump", amountPaise,
				Instant.parse("2026-12-01T08:00:00Z"), "Pune", "PUN-1", "PENDING", ownerName, ownerMobile, null, null,
				updatedAt);
	}

	private static PortalPayment validPortalPayment(String challanNo, String paymentStatus, Long amountPaise,
			String receiptRef, Instant updatedAt) {
		return new PortalPayment(challanNo, paymentStatus, amountPaise, Instant.parse("2026-12-01T09:00:00Z"), "POS",
				receiptRef, "POS-001", "PUN-1", updatedAt);
	}
}
