package com.fortune4.challanrecovery.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

	private final BlockBrowserNavigationFilter blockBrowserNavigationFilter = new BlockBrowserNavigationFilter();

	// Chain 1: the OAuth 2.0 token endpoint (/oauth2/token and friends)
	@Bean
	@Order(1)
	public SecurityFilterChain authorizationServerFilterChain(HttpSecurity http) throws Exception {
		http.oauth2AuthorizationServer(
				(authorizationServer) -> http.securityMatcher(authorizationServer.getEndpointsMatcher()))
				.authorizeHttpRequests((authorize) -> authorize.anyRequest().authenticated());
		return http.build();
	}

	// Chain 2: the platform API, protected by bearer tokens
	@Bean
	@Order(2)
	public SecurityFilterChain apiFilterChain(HttpSecurity http, JsonAuthErrorHandler errors) throws Exception {
		http.csrf((csrf) -> csrf.disable())
				.sessionManagement((s) -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests((authorize) -> authorize
						.requestMatchers("/actuator/health", "/actuator/health/**", "/v1/webhooks/whatsapp/**").permitAll()
						.requestMatchers("/v1/admin/**").hasAuthority("SCOPE_admin").anyRequest().authenticated())
				.addFilterBefore(blockBrowserNavigationFilter, BearerTokenAuthenticationFilter.class)
				.oauth2ResourceServer((oauth2) -> oauth2.jwt(Customizer.withDefaults()).authenticationEntryPoint(errors)
						.accessDeniedHandler(errors));
		return http.build();
	}
}
