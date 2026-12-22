package com.example.gymtrack.user;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(unique = true, nullable = false)
	private String email;

	@Column(nullable = false)
	private String passwordHash;

	@CreationTimestamp
	private Instant createdAt;

	private Integer weeklyGoal;

	@Column(precision = 5, scale = 2)
	private BigDecimal targetWeightKg;

	@Column(nullable = false)
	private boolean emailVerified = true;

	@Column(nullable = false)
	private int tokenVersion;

	protected User() {
	}

	public User(String email, String passwordHash) {
		this.email = email;
		this.passwordHash = passwordHash;
	}

	/** A new account that has to confirm its email address before it can log in. */
	public static User unverified(String email, String passwordHash) {
		User user = new User(email, passwordHash);
		user.emailVerified = false;
		return user;
	}

	public UUID getId() {
		return id;
	}

	public String getEmail() {
		return email;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public boolean isEmailVerified() {
		return emailVerified;
	}

	public int getTokenVersion() {
		return tokenVersion;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Integer getWeeklyGoal() {
		return weeklyGoal;
	}

	public void setWeeklyGoal(Integer weeklyGoal) {
		this.weeklyGoal = weeklyGoal;
	}

	public BigDecimal getTargetWeightKg() {
		return targetWeightKg;
	}

	public void setTargetWeightKg(BigDecimal targetWeightKg) {
		this.targetWeightKg = targetWeightKg;
	}

}
