package com.example.gymtrack.user;

import java.time.Duration;

/** What a one-time token may be used for, and how long its link stays valid. */
public enum AuthTokenPurpose {

	EMAIL_VERIFICATION(Duration.ofHours(24)),
	PASSWORD_RESET(Duration.ofHours(1));

	private final Duration ttl;

	AuthTokenPurpose(Duration ttl) {
		this.ttl = ttl;
	}

	public Duration ttl() {
		return ttl;
	}

}
