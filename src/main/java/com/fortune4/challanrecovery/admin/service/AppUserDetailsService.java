package com.fortune4.challanrecovery.admin.service;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the logged-in user (authorities from role) once password AND
 * authenticator code are verified.
 */
@Service
public class AppUserDetailsService implements UserDetailsService {
	private final AppUserRepository users;

	public AppUserDetailsService(AppUserRepository users) {
		this.users = users;
	}

	@Override
	public UserDetails loadUserByUsername(String email) {
		AppUser u = users.findByEmail(email).orElseThrow(() -> new UsernameNotFoundException("Bad credentials"));
		List<GrantedAuthority> authorities = new ArrayList<>();
		authorities.add(new SimpleGrantedAuthority("ROLE_" + u.getRole()));
		u.getRole().getPermissions().forEach(p -> authorities.add(new SimpleGrantedAuthority("PERM_" + p)));
		if (u.isPiiUnmask())
			authorities.add(new SimpleGrantedAuthority("PII_UNMASK"));
		return User.withUsername(u.getEmail()).password(u.getPasswordHash()).authorities(authorities)
				.disabled(!u.isActive()).build();
	}
}
