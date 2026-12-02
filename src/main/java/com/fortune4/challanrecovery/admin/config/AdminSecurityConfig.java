package com.fortune4.challanrecovery.admin.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;

/**
 * Browser (session + CSRF) security for the admin panel. Login (password, then
 * authenticator code) is done by LoginController, and a session is created only
 * after BOTH steps pass. Your OAuth chains for /v1/** are untouched.
 */
@Configuration
@EnableWebSecurity
public class AdminSecurityConfig {

	@Bean
	@Order(1)
	SecurityFilterChain adminChain(HttpSecurity http) throws Exception {
		http.securityMatcher("/admin/**", "/login", "/login/**", "/logout", "/css/**", "/js/**")
				.authorizeHttpRequests(a -> a.requestMatchers("/login", "/login/**", "/css/**", "/js/**").permitAll()
						.requestMatchers("/admin/users/**").hasAuthority("PERM_USER_MANAGE")
						.requestMatchers("/admin/audit", "/admin/audit/**").hasAuthority("PERM_AUDIT_VIEW").anyRequest()
						.authenticated())
				.exceptionHandling(e -> e.authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")))
				.logout(l -> l.logoutSuccessUrl("/login?logout"));
		return http.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {

		DelegatingPasswordEncoder encoder = (DelegatingPasswordEncoder) PasswordEncoderFactories
				.createDelegatingPasswordEncoder();

		// Support existing BCrypt hashes without a {bcrypt} prefix
		encoder.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());

		return encoder;
	}

//    @Bean
//    public PasswordEncoder passwordEncoder() {
//        return new BCryptPasswordEncoder();
//    }
}
