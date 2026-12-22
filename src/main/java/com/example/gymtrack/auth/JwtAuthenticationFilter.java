package com.example.gymtrack.auth;

import java.io.IOException;
import java.util.List;

import com.example.gymtrack.user.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reconstructs the authenticated principal from the bearer token's claims. A
 * single-column lookup of the user's {@code token_version} per request makes
 * sure the user still exists and the token's session version is current.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	private static final String AUTHORIZATION_HEADER = "Authorization";
	private static final String BEARER_PREFIX = "Bearer ";

	private final JwtService jwtService;
	private final UserRepository userRepository;

	public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
		this.jwtService = jwtService;
		this.userRepository = userRepository;
	}

	@Override
	protected void doFilterInternal(
		HttpServletRequest request,
		HttpServletResponse response,
		FilterChain filterChain
	) throws ServletException, IOException {
		String header = request.getHeader(AUTHORIZATION_HEADER);

		if (header != null && header.startsWith(BEARER_PREFIX)) {
			String token = header.substring(BEARER_PREFIX.length());

			jwtService.parseToken(token).filter(this::isCurrentSession).ifPresent(claims -> {
				CurrentUser currentUser = new CurrentUser(claims.userId(), claims.email());
				Authentication authentication =
					new UsernamePasswordAuthenticationToken(currentUser, null, List.of());
				SecurityContextHolder.getContext().setAuthentication(authentication);
			});
		}

		filterChain.doFilter(request, response);
	}

	private boolean isCurrentSession(JwtClaims claims) {
		return userRepository.findTokenVersionById(claims.userId())
			.map(version -> version == claims.tokenVersion())
			.orElse(false);
	}

}
