package com.fortune4.challanrecovery;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fortune4.challanrecovery.challan.repository.ChallanRepository;
import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.RejectedRecordRepository;
import com.fortune4.challanrecovery.imports.service.ChallanImportService;

import jakarta.transaction.Transactional;

@SpringBootTest
@Transactional
@ActiveProfiles("test")
class ChallanImportServiceTest {

    @Autowired
    ChallanImportService service;
    @Autowired
    ChallanRepository challans;
    @Autowired
    RejectedRecordRepository rejects;

    @Test
    void firstRunImportsGoodRowsAndSetsAsideBadOnes() {
        SyncRun run = service.runImport("echallan");

        assertThat(run.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
        assertThat(run.getRecordsReceived()).isEqualTo(5);
        assertThat(run.getRecordsInserted()).isEqualTo(3);
        assertThat(run.getRecordsRejected()).isEqualTo(2);
        assertThat(challans.findByChallanNo("MH2026091400126")).isEmpty();
        assertThat(rejects.findBySyncRunId(run.getId()))
                .extracting(RejectedRecord::getReasonCode)
                .containsExactlyInAnyOrder(RejectReason.INVALID_AMOUNT, RejectReason.INVALID_MOBILE);
    }

    @Test
    void secondRunAsksOnlyForChanges() {
        service.runImport("echallan");
        SyncRun second = service.runImport("echallan");
        assertThat(second.getRecordsReceived()).isZero();
    }

    @Test
    void sameChallansFromAnotherSourceAreNotDuplicated() {
        service.runImport("echallan");
        SyncRun other = service.runImport("state_portal"); // no earlier success, so it asks for everything
        assertThat(other.getRecordsInserted()).isZero();
        assertThat(other.getRecordsUnchanged()).isEqualTo(3);
    }

    @Test
    void secondStartWhileRunningIsRejected() {
        service.startRun("echallan");
        assertThatThrownBy(() -> service.startRun("echallan"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "RUN_IN_PROGRESS");
    }

    @Test
    void unknownSourceIsRejected() {
        assertThatThrownBy(() -> service.startRun("bogus"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "VALIDATION_FAILED");
    }
}
