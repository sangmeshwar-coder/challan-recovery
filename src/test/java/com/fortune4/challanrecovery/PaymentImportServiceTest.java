package com.fortune4.challanrecovery;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.challan.repository.ChallanRepository;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.RejectedRecordRepository;
import com.fortune4.challanrecovery.imports.service.SyncService;

import jakarta.transaction.Transactional;

@SpringBootTest 
@Transactional 
@ActiveProfiles ("test")
class PaymentImportServiceTest {

    @Autowired SyncService sync;
    @Autowired ChallanRepository challans;
    @Autowired RejectedRecordRepository rejects;

    @Test
    void successMarksPaidAndReversalReopens() {
        sync.runImport("echallan");
        SyncRun run = sync.runImport("payments");

        assertThat(run.getStatus()).isEqualTo(SyncRunStatus.SUCCESS);
        assertThat(run.getRecordsReceived()).isEqualTo(5);
        assertThat(run.getRecordsInserted()).isEqualTo(2);
        assertThat(run.getRecordsUpdated()).isEqualTo(1);   // the reversal
        assertThat(run.getRecordsRejected()).isEqualTo(2);

        assertThat(challans.findByChallanNo("MH2026091400123").orElseThrow().getStatus())
                .isEqualTo(ChallanStatus.PAID);
        assertThat(challans.findByChallanNo("MH2026091400124").orElseThrow().getStatus())
                .isEqualTo(ChallanStatus.PENDING);          // paid, then reversed

        List<RejectReason> reasons = rejects.findBySyncRunId(run.getId()).stream()
                .map(RejectedRecord::getReasonCode).toList();
        assertThat(reasons)
                .containsExactlyInAnyOrder(RejectReason.UNKNOWN_CHALLAN, RejectReason.INVALID_AMOUNT);
    }

    @Test
    void secondRunAsksOnlyForChanges() {
        sync.runImport("echallan");
        sync.runImport("payments");
        assertThat(sync.runImport("payments").getRecordsReceived()).isZero();
    }
}
