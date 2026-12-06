package dev.payday.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "firebase_uid", nullable = false, unique = true, length = 128)
	private String firebaseUid;

	@Column(name = "email", length = 320)
	private String email;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, length = 16)
	private Role role;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected User() {
	}

	User(String firebaseUid, String email, Role role, Instant now) {
		this.firebaseUid = firebaseUid;
		this.email = email;
		this.role = role;
		this.createdAt = now;
		this.updatedAt = now;
	}

	void update(String email, Role role, Instant now) {
		this.email = email;
		this.role = role;
		this.updatedAt = now;
	}

	public Long getId() {
		return id;
	}

	public String getFirebaseUid() {
		return firebaseUid;
	}

	public String getEmail() {
		return email;
	}

	public Role getRole() {
		return role;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
