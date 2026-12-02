package com.fortune4.challanrecovery.admin.repository;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.enums.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {
	Optional<AppUser> findByEmail(String email);

	long countByRoleAndActiveTrue(Role role);
}
