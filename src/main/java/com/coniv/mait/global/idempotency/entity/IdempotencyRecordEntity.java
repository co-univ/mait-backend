package com.coniv.mait.global.idempotency.entity;

import java.time.LocalDateTime;

import com.coniv.mait.global.entity.BaseTimeEntity;
import com.coniv.mait.global.idempotency.dto.IdempotencyRequest;
import com.coniv.mait.global.idempotency.enums.IdempotencyStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 한 번의 요청 시도(사용자·경로·멱등성 키)에 대한 처리 기록.
 * PROCESSING 행은 별도 트랜잭션으로 선점하고, COMPLETED 전환과 응답 저장은 업무 데이터와 같은 트랜잭션에서 확정한다.
 */
@Table(name = "idempotency_records",
	uniqueConstraints = @UniqueConstraint(name = "uk_idempotency_records_request",
		columnNames = {"userId", "pathHash", "keyHash"}),
	indexes = @Index(name = "idx_idempotency_records_modified_at", columnList = "modifiedAt"))
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotencyRecordEntity extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private Long userId;

	@Column(nullable = false, length = 64)
	private String pathHash;

	@Column(nullable = false, length = 64)
	private String keyHash;

	@Column(nullable = false, length = 64)
	private String fingerprint;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private IdempotencyStatus status;

	@Column(nullable = false, length = 36)
	private String executionId;

	@Column(nullable = false)
	private LocalDateTime leaseUntil;

	private Integer responseStatus;

	@Column(columnDefinition = "TEXT")
	private String responseBody;

	private IdempotencyRecordEntity(IdempotencyRequest request, String executionId, LocalDateTime leaseUntil) {
		this.userId = request.userId();
		this.pathHash = request.pathHash();
		this.keyHash = request.keyHash();
		this.fingerprint = request.fingerprint();
		this.status = IdempotencyStatus.PROCESSING;
		this.executionId = executionId;
		this.leaseUntil = leaseUntil;
	}

	public static IdempotencyRecordEntity processing(IdempotencyRequest request, String executionId,
		LocalDateTime leaseUntil) {
		return new IdempotencyRecordEntity(request, executionId, leaseUntil);
	}

	public boolean isSameRequest(String fingerprint) {
		return this.fingerprint.equals(fingerprint);
	}

	public boolean isCompleted() {
		return status == IdempotencyStatus.COMPLETED;
	}

	public boolean isLeaseExpired(LocalDateTime now) {
		return leaseUntil.isBefore(now);
	}
}
