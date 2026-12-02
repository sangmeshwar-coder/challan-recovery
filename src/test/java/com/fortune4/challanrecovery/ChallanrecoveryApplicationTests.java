package com.fortune4.challanrecovery;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.fortune4.challanrecovery.challan.entity.Challan;
import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.challan.enums.VehicleType;
import com.fortune4.challanrecovery.challan.repository.ChallanRepository;

import jakarta.transaction.Transactional;

@SpringBootTest
@Transactional
@ActiveProfiles("test")
class ChallanrecoveryApplicationTests {
	
	@Autowired ChallanRepository repo;

    private Challan sample(String no, long paise) {
        return new Challan(no, "MH12AB1234", VehicleType.TWO_WHEELER, "SIG-01",
                "Signal jump", paise, Instant.now(), "PUN-SN",
                ChallanStatus.PENDING, Instant.now(), "echallan");
    }

    @Test
    void savesAndReadsBack() {
        repo.save(sample("MH2026091400123", 100000));
        assertThat(repo.findByChallanNo("MH2026091400123")).isPresent();
    }

    @Test
    void duplicateChallanNoIsRejectedByDatabase() {
        repo.saveAndFlush(sample("MH2026091400124", 100000));
        assertThatThrownBy(() -> repo.saveAndFlush(sample("MH2026091400124", 50000)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

	@Test
	void contextLoads() {
	}

}
