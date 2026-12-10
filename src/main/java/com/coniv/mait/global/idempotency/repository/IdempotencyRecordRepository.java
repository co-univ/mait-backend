package com.coniv.mait.global.idempotency.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.coniv.mait.global.idempotency.entity.IdempotencyRecordEntity;
import com.coniv.mait.global.idempotency.enums.IdempotencyStatus;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecordEntity, Long> {

	Optional<IdempotencyRecordEntity> findByUserIdAndPathHashAndKeyHash(Long userId, String pathHash, String keyHash);

	@Modifying(flushAutomatically = true)
	@Query("""
		update IdempotencyRecordEntity r
		set r.executionId = :executionId, r.leaseUntil = :leaseUntil, r.modifiedAt = :now
		where r.id = :id
			and r.executionId = :expiredExecutionId
			and r.status = :expectedStatus
			and r.leaseUntil < :now
		""")
	int takeOverExpired(@Param("id") Long id, @Param("expiredExecutionId") String expiredExecutionId,
		@Param("expectedStatus") IdempotencyStatus expectedStatus, @Param("executionId") String executionId,
		@Param("leaseUntil") LocalDateTime leaseUntil, @Param("now") LocalDateTime now);

	@Modifying(flushAutomatically = true)
	@Query("""
		update IdempotencyRecordEntity r
		set r.status = :completedStatus,
			r.responseStatus = :responseStatus, r.responseBody = :responseBody, r.modifiedAt = :now
		where r.id = :id
			and r.executionId = :executionId
			and r.status = :expectedStatus
		""")
	int complete(@Param("id") Long id, @Param("executionId") String executionId,
		@Param("expectedStatus") IdempotencyStatus expectedStatus,
		@Param("completedStatus") IdempotencyStatus completedStatus, @Param("responseStatus") int responseStatus,
		@Param("responseBody") String responseBody,
		@Param("now") LocalDateTime now);

	@Modifying(flushAutomatically = true)
	@Query("""
		delete from IdempotencyRecordEntity r
		where r.id = :id
			and r.executionId = :executionId
			and r.status = :expectedStatus
		""")
	int release(@Param("id") Long id, @Param("executionId") String executionId,
		@Param("expectedStatus") IdempotencyStatus expectedStatus);

	@Modifying
	@Query("delete from IdempotencyRecordEntity r where r.modifiedAt < :threshold")
	int deleteModifiedBefore(@Param("threshold") LocalDateTime threshold);
}
