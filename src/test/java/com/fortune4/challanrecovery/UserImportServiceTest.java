package com.fortune4.challanrecovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import com.fortune4.challanrecovery.challan.enums.VehicleType;
import com.fortune4.challanrecovery.citizen.entity.Citizen;
import com.fortune4.challanrecovery.citizen.repository.CitizenRepository;
import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.RejectedRecordRepository;
import com.fortune4.challanrecovery.imports.service.SyncService;
import com.fortune4.challanrecovery.imports.service.UserFileImportService;
import com.fortune4.challanrecovery.imports.service.UserImportService;
import com.fortune4.challanrecovery.vehicle.entity.Vehicle;
import com.fortune4.challanrecovery.vehicle.repository.VehicleRepository;

@SpringBootTest
@ActiveProfiles("test")
class UserImportServiceTest {

	@Autowired
	private UserImportService userImportService;

	@Autowired
	private UserFileImportService userFileImportService;

	@Autowired
	private SyncService syncService;

	@Autowired
	private CitizenRepository citizens;

	@Autowired
	private VehicleRepository vehicles;

	@Autowired
	private RejectedRecordRepository rejects;

	@Autowired
	private JdbcTemplate jdbc;

	@AfterEach
	void cleanup() {
		jdbc.update("DELETE FROM payment");
		jdbc.update("DELETE FROM contact_attempt");
		jdbc.update("DELETE FROM challan");
		jdbc.update("DELETE FROM vehicle");
		jdbc.update("DELETE FROM citizen");
		jdbc.update("DELETE FROM rejected_record");
		jdbc.update("DELETE FROM sync_job");
		jdbc.update("DELETE FROM sync_run");
	}

	private SyncRun importCsv(String csv) throws Exception {
		Path temp = Files.createTempFile("users-test-", ".csv");
		Files.writeString(temp, csv, StandardCharsets.UTF_8);
		SyncRun run = syncService.startRun("users");
		return userImportService.executeFileRun(run.getId(), temp);
	}

	@Test
	void multiVehicleUserNormalizesVehicleTypes() throws Exception {
		String csv = """
				user_id,owner_name,mobile,mobile_valid,language,whatsapp_capable,dnd_registered,opted_out,holdout_group,division,vehicle_no,vehicle_type
				U1000001,Sunita Pawar,5397606665,Yes,Hindi,Yes,No,No,Reminders,Swargate,mh12 mh 3998,Two-wheeler
				U1000001,Sunita Pawar,5397606665,Yes,Hindi,Yes,No,No,Reminders,Swargate,MH12AB1111,Two-wheeler
				U1000001,Sunita Pawar,5397606665,Yes,Hindi,Yes,No,No,Reminders,Swargate,MH12CD2222,Car
				""";

		SyncRun run = importCsv(csv);
		assertThat(run.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(run.getRecordsReceived()).isEqualTo(3);
		assertThat(run.getRecordsInserted()).isEqualTo(3);
		assertThat(run.getRecordsRejected()).isZero();

		Citizen c = citizens.findById("U1000001").orElseThrow();
		assertThat(c.getOwnerName()).isEqualTo("Sunita Pawar");
		assertThat(c.isMobileValid()).isTrue();

		List<Vehicle> userVehicles = vehicles.findByUserId("U1000001");
		assertThat(userVehicles).hasSize(3);
		assertThat(vehicles.findByVehicleNo("MH12MH3998").orElseThrow().getVehicleType())
				.isEqualTo(VehicleType.TWO_WHEELER);
		assertThat(vehicles.findByVehicleNo("MH12CD2222").orElseThrow().getVehicleType())
				.isEqualTo(VehicleType.CAR);
	}

	@Test
	void reimportIsIdempotentAndMarksUnchanged() throws Exception {
		String csv = """
				user_id,owner_name,mobile,mobile_valid,language,whatsapp_capable,dnd_registered,opted_out,holdout_group,division,vehicle_no,vehicle_type
				U2000001,Amit Joshi,9876543210,Yes,Marathi,Yes,No,No,Reminders,Kothrud,MH12XY0001,Car
				""";

		SyncRun first = importCsv(csv);
		assertThat(first.getRecordsInserted()).isEqualTo(1);

		SyncRun second = importCsv(csv);
		assertThat(second.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
		assertThat(second.getRecordsInserted()).isZero();
		assertThat(second.getRecordsUpdated()).isZero();
		assertThat(second.getRecordsUnchanged()).isEqualTo(1);
		assertThat(vehicles.count()).isEqualTo(1);
		assertThat(citizens.count()).isEqualTo(1);
	}

	@Test
	void optedOutIsSticky() throws Exception {
		String initial = """
				user_id,vehicle_no,opted_out
				U3000001,MH12OP0001,No
				""";
		importCsv(initial);
		assertThat(citizens.findById("U3000001").orElseThrow().isOptedOut()).isFalse();

		String optOut = """
				user_id,vehicle_no,opted_out
				U3000001,MH12OP0001,Yes
				""";
		importCsv(optOut);
		assertThat(citizens.findById("U3000001").orElseThrow().isOptedOut()).isTrue();

		String laterNo = """
				user_id,vehicle_no,opted_out
				U3000001,MH12OP0001,No
				""";
		importCsv(laterNo);
		assertThat(citizens.findById("U3000001").orElseThrow().isOptedOut()).isTrue();
	}

	@Test
	void holdoutGroupIsNeverOverwritten() throws Exception {
		String first = """
				user_id,vehicle_no,holdout_group
				U4000001,MH12HG0001,Control
				""";
		importCsv(first);
		assertThat(citizens.findById("U4000001").orElseThrow().getHoldoutGroup()).isEqualTo("Control");

		String second = """
				user_id,vehicle_no,holdout_group
				U4000001,MH12HG0001,Reminders
				""";
		importCsv(second);
		assertThat(citizens.findById("U4000001").orElseThrow().getHoldoutGroup()).isEqualTo("Control");
	}

	@Test
	void conflictingOwnerIsRejectedAndFirstOwnerKept() throws Exception {
		String csv = """
				user_id,vehicle_no
				U5000001,MH12CF0001
				U5000002,MH12CF0001
				""";

		SyncRun run = importCsv(csv);
		assertThat(run.getRecordsInserted()).isEqualTo(1);
		assertThat(run.getRecordsRejected()).isEqualTo(1);
		assertThat(vehicles.findByVehicleNo("MH12CF0001").orElseThrow().getUserId()).isEqualTo("U5000001");

		List<RejectedRecord> runRejects = rejects.findTop200BySyncRunIdOrderByIdAsc(run.getId());
		assertThat(runRejects).hasSize(1);
		assertThat(runRejects.get(0).getReasonCode()).isEqualTo(RejectReason.CONFLICTING_OWNER);
	}

	@Test
	void missingRequiredFieldsAndBadBooleanAreRejected() throws Exception {
		String csv = """
				user_id,vehicle_no,opted_out
				,MH12ER0001,No
				U6000001,,No
				U6000002,MH12ER0002,Maybe
				""";

		SyncRun run = importCsv(csv);
		assertThat(run.getRecordsReceived()).isEqualTo(3);
		assertThat(run.getRecordsRejected()).isEqualTo(3);

		List<RejectedRecord> runRejects = rejects.findTop200BySyncRunIdOrderByIdAsc(run.getId());
		assertThat(runRejects).extracting(RejectedRecord::getReasonCode)
				.containsExactly(RejectReason.MISSING_FIELD, RejectReason.MISSING_FIELD, RejectReason.INVALID_VALUE);
	}

	@Test
	void triggersLinkChallanVehicleIdRegardlessOfImportOrder() throws Exception {
		// Challan inserted BEFORE users import
		jdbc.update("""
				INSERT INTO challan (challan_no, vehicle_no, offence_code, offence_desc, amount_paise, issued_at, division_code, status, portal_updated_at, source)
				VALUES ('CH-BEFORE-1', 'MH12TR0001', 'OFF1', 'Speeding', 50000, now(), 'DIV1', 'PENDING', now(), 'echallan')
				""");
		Long beforeId = jdbc.queryForObject("SELECT vehicle_id FROM challan WHERE challan_no = 'CH-BEFORE-1'", Long.class);
		assertThat(beforeId).isNull();

		String csv = """
				user_id,vehicle_no
				U7000001,MH12TR0001
				""";
		importCsv(csv);

		Vehicle v = vehicles.findByVehicleNo("MH12TR0001").orElseThrow();
		Long linkedAfterUsers = jdbc.queryForObject("SELECT vehicle_id FROM challan WHERE challan_no = 'CH-BEFORE-1'",
				Long.class);
		assertThat(linkedAfterUsers).isEqualTo(v.getId());

		// Challan inserted AFTER users import
		jdbc.update("""
				INSERT INTO challan (challan_no, vehicle_no, offence_code, offence_desc, amount_paise, issued_at, division_code, status, portal_updated_at, source)
				VALUES ('CH-AFTER-1', 'MH12TR0001', 'OFF1', 'Signal', 50000, now(), 'DIV1', 'PENDING', now(), 'echallan')
				""");
		Long linkedOnInsert = jdbc.queryForObject("SELECT vehicle_id FROM challan WHERE challan_no = 'CH-AFTER-1'",
				Long.class);
		assertThat(linkedOnInsert).isEqualTo(v.getId());
	}

	@Test
	void mobileValidNoIsStoredNotRejected() throws Exception {
		String csv = """
				user_id,mobile,mobile_valid,vehicle_no
				U8000001,999,No,MH12MV0001
				""";

		SyncRun run = importCsv(csv);
		assertThat(run.getRecordsInserted()).isEqualTo(1);
		assertThat(run.getRecordsRejected()).isZero();

		Citizen c = citizens.findById("U8000001").orElseThrow();
		assertThat(c.getMobile()).isEqualTo("999");
		assertThat(c.isMobileValid()).isFalse();
	}

	@Test
	void missingUserIdHeaderThrowsValidationFailed() {
		MockMultipartFile file = new MockMultipartFile("file", "users.csv", "text/csv",
				"vehicle_no,owner_name\nMH12HD0001,Test\n".getBytes(StandardCharsets.UTF_8));

		assertThatThrownBy(() -> userFileImportService.enqueueFileImport(file, null))
				.isInstanceOf(ApiException.class)
				.hasMessageContaining("Missing columns: user_id");
	}
}
