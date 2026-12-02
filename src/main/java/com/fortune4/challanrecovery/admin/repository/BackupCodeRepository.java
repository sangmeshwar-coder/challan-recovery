package com.fortune4.challanrecovery.admin.repository;

import com.fortune4.challanrecovery.admin.entity.BackupCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

public interface BackupCodeRepository extends JpaRepository<BackupCode, Long> {
	List<BackupCode> findByUserIdAndUsedAtIsNull(Long userId);

	long countByUserIdAndUsedAtIsNull(Long userId);

	@Transactional
	void deleteByUserId(Long userId);
}
