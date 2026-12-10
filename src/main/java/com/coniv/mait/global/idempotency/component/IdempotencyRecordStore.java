package com.coniv.mait.global.idempotency.component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.coniv.mait.global.idempotency.dto.IdempotencyExecution;
import com.coniv.mait.global.idempotency.dto.IdempotencyRequest;
import com.coniv.mait.global.idempotency.entity.IdempotencyRecordEntity;
import com.coniv.mait.global.idempotency.enums.IdempotencyStatus;
import com.coniv.mait.global.idempotency.repository.IdempotencyRecordRepository;

/**
 * 요청 처리 전후의 기록 변경을 업무 트랜잭션과 분리된 트랜잭션으로 확정한다.
 * 선점(PROCESSING)과 실패 정리는 다른 요청이 바로 볼 수 있어야 하므로 업무 트랜잭션에 참여하지 않는다.
 */
@Component
public class IdempotencyRecordStore {

	static final Duration PROCESSING_LEASE = Duration.ofSeconds(60);

	private final IdempotencyRecordRepository idempotencyRecordRepository;

	private final TransactionTemplate newTransaction;

	public IdempotencyRecordStore(IdempotencyRecordRepository idempotencyRecordRepository,
		PlatformTransactionManager transactionManager) {
		this.idempotencyRecordRepository = idempotencyRecordRepository;
		this.newTransaction = new TransactionTemplate(transactionManager);
		this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public Optional<IdempotencyRecordEntity> find(IdempotencyRequest request) {
		return idempotencyRecordRepository.findByUserIdAndPathHashAndKeyHash(request.userId(), request.pathHash(),
			request.keyHash());
	}

	/**
	 * 새 기록을 PROCESSING으로 선점한다. 같은 키를 다른 요청이 먼저 저장했다면 빈 값을 반환한다.
	 */
	public Optional<IdempotencyExecution> claim(IdempotencyRequest request) {
		String executionId = UUID.randomUUID().toString();
		IdempotencyRecordEntity processing = IdempotencyRecordEntity.processing(request, executionId,
			LocalDateTime.now().plus(PROCESSING_LEASE));
		try {
			IdempotencyRecordEntity saved = newTransaction.execute(
				status -> idempotencyRecordRepository.saveAndFlush(processing));
			return Optional.of(new IdempotencyExecution(saved.getId(), executionId));
		} catch (DataIntegrityViolationException exception) {
			return Optional.empty();
		}
	}

	/**
	 * 처리 기한이 지난 PROCESSING 기록을 이어받는다. 그 사이 다른 요청이 이어받았거나 완료됐다면 빈 값을 반환한다.
	 */
	public Optional<IdempotencyExecution> takeOver(IdempotencyRecordEntity expired) {
		String executionId = UUID.randomUUID().toString();
		LocalDateTime now = LocalDateTime.now();
		Integer updated = newTransaction.execute(status -> idempotencyRecordRepository.takeOverExpired(
			expired.getId(), expired.getExecutionId(), IdempotencyStatus.PROCESSING, executionId,
			now.plus(PROCESSING_LEASE), now));
		if (updated == null || updated == 0) {
			return Optional.empty();
		}
		return Optional.of(new IdempotencyExecution(expired.getId(), executionId));
	}

	/**
	 * 업무 트랜잭션 안에서 호출해 업무 데이터와 완료 기록을 함께 확정한다.
	 * 실행 소유권을 잃었다면 false를 반환하며, 호출자는 업무 트랜잭션을 롤백해야 한다.
	 */
	public boolean complete(IdempotencyExecution execution, int responseStatus, String responseBody) {
		int updated = idempotencyRecordRepository.complete(execution.recordId(), execution.executionId(),
			IdempotencyStatus.PROCESSING, IdempotencyStatus.COMPLETED, responseStatus, responseBody,
			LocalDateTime.now());
		return updated == 1;
	}

	public void release(IdempotencyExecution execution) {
		newTransaction.executeWithoutResult(
			status -> idempotencyRecordRepository.release(execution.recordId(), execution.executionId(),
				IdempotencyStatus.PROCESSING));
	}
}
