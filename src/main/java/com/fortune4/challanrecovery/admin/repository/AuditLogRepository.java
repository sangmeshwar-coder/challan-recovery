package com.fortune4.challanrecovery.admin.repository;

import com.fortune4.challanrecovery.admin.entity.AuditLog;
import com.fortune4.challanrecovery.admin.enums.AuditAction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
	List<AuditLog> findTop200ByOrderByIdDesc();

	List<AuditLog> findTop200ByActionOrderByIdDesc(AuditAction action);

	List<AuditLog> findByOrderByIdDesc(Pageable pageable);

	List<AuditLog> findByActionOrderByIdDesc(AuditAction action, Pageable pageable);
}
