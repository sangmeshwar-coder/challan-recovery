package com.fortune4.challanrecovery.imports.repositories;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;

public interface SyncRunRepository extends JpaRepository<SyncRun, Long> {
	Optional<SyncRun> findFirstBySourceAndStatusOrderByStartedAtDesc(String source, SyncRunStatus status);

	boolean existsBySourceAndStatus(String source, SyncRunStatus status);
	
	List<SyncRun> findTop20ByOrderByStartedAtDesc();
}
