package dev.payday.earning;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "earnings")
public class Earning {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "creator_id", nullable = false)
	private long creatorId;

	@Column(name = "reference", nullable = false, length = 64)
	private String reference;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "period", nullable = false, length = 7)
	private String period;

	@Column(name = "amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "currency", nullable = false, length = 3)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 16)
	private EarningStatus status;

	@Column(name = "note", length = 200)
	private String note;

	@Column(name = "created_by", nullable = false)
	private long createdBy;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Earning() {
	}

	Earning(long creatorId, String reference, String period, BigDecimal amount, String currency, String note,
			long createdBy, Instant now) {
		this.creatorId = creatorId;
		this.reference = reference;
		this.period = period;
		this.amount = amount;
		this.currency = currency;
		this.status = EarningStatus.UNPAID;
		this.note = note;
		this.createdBy = createdBy;
		this.createdAt = now;
		this.updatedAt = now;
	}

	/**
	 * The idempotency rule: a repeated request is "the same" when creator, period, amount (as a number, so 12.5 equals
	 * 12.50), currency and note are all equal. The reference is the lookup key, so it is equal by construction.
	 */
	boolean sameContentAs(Earning other) {
		return creatorId == other.creatorId && period.equals(other.period) && amount.compareTo(other.amount) == 0
				&& currency.equals(other.currency) && Objects.equals(note, other.note);
	}

	public Long getId() {
		return id;
	}

	public long getCreatorId() {
		return creatorId;
	}

	public String getReference() {
		return reference;
	}

	public String getPeriod() {
		return period;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public String getCurrency() {
		return currency;
	}

	public EarningStatus getStatus() {
		return status;
	}

	public String getNote() {
		return note;
	}

	public long getCreatedBy() {
		return createdBy;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
