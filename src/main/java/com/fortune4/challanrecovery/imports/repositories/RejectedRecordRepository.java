package com.fortune4.challanrecovery.imports.repositories;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.imports.entity.RejectedRecord;

public interface RejectedRecordRepository extends JpaRepository<RejectedRecord, Long> {
	List<RejectedRecord> findBySyncRunId(Long syncRunId);

	List<RejectedRecord> findTop200BySyncRunIdOrderByIdAsc(Long syncRunId);
}
