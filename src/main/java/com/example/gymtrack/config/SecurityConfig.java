package com.example.gymtrack.config;

import com.example.gymtrack.auth.JwtAuthenticationFilter;
import com.example.gymtrack.mail.DevOutboxController;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsUtils;

/**
 * Stateless API security: no session, no CSRF token (there's no cookie to
 * forge), JWT filter in front resolving the principal from the bearer
 * token's claims.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

	private final JwtAuthenticationFilter jwtAuthenticationFilter;

	/** Whether the local-only outbox endpoint exists; without it, its path gets no exception. */
	private final boolean devOutboxEnabled;

	public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
			ObjectProvider<DevOutboxController> devOutboxController) {
		this.jwtAuthenticationFilter = jwtAuthenticationFilter;
		this.devOutboxEnabled = devOutboxController.getIfAvailable() != null;
	}

	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
			// Uses the mappings from WebConfig. Without it a 401 from this chain has no CORS headers, and the SPA
			// (another origin) cannot see that its session ended.
			.cors(Customizer.withDefaults())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> {
				if (devOutboxEnabled) {
					auth.requestMatchers(HttpMethod.GET, DevOutboxController.PATH).permitAll();
				}
				auth
					.requestMatchers(CorsUtils::isPreFlightRequest).permitAll()
					.requestMatchers(HttpMethod.GET, "/api/health").permitAll()
					.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
						"/api/auth/forgot-password", "/api/auth/reset-password",
						"/api/auth/verify-email", "/api/auth/resend-verification").permitAll()
					.requestMatchers("/api/**").authenticated()
					.anyRequest().authenticated();
			})
			// Explicit entry point: with no httpBasic()/formLogin() configured,
			// Spring Security's default entry point for an unauthenticated
			// request to a protected route is Http403ForbiddenEntryPoint (403),
			// not 401 - the contract here requires 401.
			.exceptionHandling(exceptions -> exceptions
				.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
			.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

		return http.build();
	}

}
