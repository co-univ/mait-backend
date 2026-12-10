package com.coniv.mait.global.idempotency;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.WebUtils;

import com.coniv.mait.global.auth.model.MaitUser;
import com.coniv.mait.global.exception.CommonExceptionCode;
import com.coniv.mait.global.exception.custom.IdempotencyException;
import com.coniv.mait.global.idempotency.component.IdempotencyRecordStore;
import com.coniv.mait.global.idempotency.dto.IdempotencyExecution;
import com.coniv.mait.global.idempotency.dto.IdempotencyRequest;
import com.coniv.mait.global.idempotency.entity.IdempotencyRecordEntity;
import com.coniv.mait.global.util.HashUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

/**
 * {@link Idempotent}가 붙은 컨트롤러 메서드를 한 번의 요청 시도 단위로 실행한다.
 *
 * <ol>
 *     <li>기록 조회: 본문이 다르면 422, 완료됐으면 저장한 응답 재생, 처리 중이면 409</li>
 *     <li>선점: PROCESSING 기록을 별도 트랜잭션으로 저장한다. 유니크 충돌이면 다시 조회한다.</li>
 *     <li>실행: 메서드와 완료 기록 저장을 하나의 트랜잭션으로 확정한다.</li>
 *     <li>실패: 업무 트랜잭션은 롤백되고, 이 실행이 선점한 기록만 지워 같은 키로 재시도할 수 있게 한다.</li>
 * </ol>
 */
@Slf4j
@Aspect
@Component
public class IdempotencyAspect {

	public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

	private static final int MAX_ATTEMPTS = 3;

	private final IdempotencyRecordStore idempotencyRecordStore;

	private final TransactionTemplate businessTransaction;

	private final ObjectMapper objectMapper;

	public IdempotencyAspect(IdempotencyRecordStore idempotencyRecordStore,
		PlatformTransactionManager transactionManager, ObjectMapper objectMapper) {
		this.idempotencyRecordStore = idempotencyRecordStore;
		this.businessTransaction = new TransactionTemplate(transactionManager);
		this.objectMapper = objectMapper;
	}

	@Around("@annotation(com.coniv.mait.global.idempotency.Idempotent)")
	public Object handle(ProceedingJoinPoint joinPoint) throws Throwable {
		HttpServletRequest request = currentRequest();
		String clientKey = request.getHeader(IDEMPOTENCY_HEADER);
		if (clientKey == null || clientKey.isBlank()) {
			return joinPoint.proceed();
		}

		IdempotencyRequest idempotencyRequest = toIdempotencyRequest(request, clientKey);
		for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
			Optional<IdempotencyRecordEntity> found = idempotencyRecordStore.find(idempotencyRequest);
			if (found.isEmpty()) {
				Optional<IdempotencyExecution> claimed = idempotencyRecordStore.claim(idempotencyRequest);
				if (claimed.isPresent()) {
					return execute(joinPoint, claimed.get());
				}
				continue;
			}

			IdempotencyRecordEntity existing = found.get();
			if (!existing.isSameRequest(idempotencyRequest.fingerprint())) {
				throw new IdempotencyException(CommonExceptionCode.IDEMPOTENCY_KEY_REUSED);
			}
			if (existing.isCompleted()) {
				return replay(existing);
			}
			if (!existing.isLeaseExpired(LocalDateTime.now())) {
				throw new IdempotencyException(CommonExceptionCode.PROCESSING);
			}

			Optional<IdempotencyExecution> takenOver = idempotencyRecordStore.takeOver(existing);
			if (takenOver.isPresent()) {
				log.warn("처리 기한이 지난 멱등성 기록을 이어받습니다. recordId={}", existing.getId());
				return execute(joinPoint, takenOver.get());
			}
		}
		throw new IdempotencyException(CommonExceptionCode.PROCESSING);
	}

	private Object execute(ProceedingJoinPoint joinPoint, IdempotencyExecution execution) throws Throwable {
		ResponseEntity<?> response;
		try {
			response = businessTransaction.execute(status -> proceedAndComplete(joinPoint, execution, status));
		} catch (ProceedFailure failure) {
			release(execution, failure.getCause());
			throw failure.getCause();
		} catch (RuntimeException | Error failure) {
			release(execution, failure);
			throw failure;
		}

		if (!response.getStatusCode().is2xxSuccessful()) {
			idempotencyRecordStore.release(execution);
		}
		return response;
	}

	private ResponseEntity<?> proceedAndComplete(ProceedingJoinPoint joinPoint, IdempotencyExecution execution,
		TransactionStatus status) {
		ResponseEntity<?> response = proceed(joinPoint);
		if (!response.getStatusCode().is2xxSuccessful()) {
			status.setRollbackOnly();
			return response;
		}

		boolean completed = idempotencyRecordStore.complete(execution, response.getStatusCode().value(),
			toJson(response.getBody()));
		if (!completed) {
			log.warn("멱등성 기록의 실행 소유권을 잃어 업무 처리를 롤백합니다. recordId={}", execution.recordId());
			throw new IdempotencyException(CommonExceptionCode.PROCESSING);
		}
		return response;
	}

	private ResponseEntity<?> proceed(ProceedingJoinPoint joinPoint) {
		Object returned;
		try {
			returned = joinPoint.proceed();
		} catch (RuntimeException | Error exception) {
			throw exception;
		} catch (Throwable exception) {
			// 체크 예외도 업무 트랜잭션을 롤백하고 원래 예외로 응답한다.
			throw new ProceedFailure(exception);
		}

		if (returned instanceof ResponseEntity<?> response) {
			return response;
		}
		throw new IllegalStateException("@Idempotent 메서드는 ResponseEntity를 반환해야 합니다.");
	}

	/**
	 * 실패한 실행의 기록을 정리한다. 정리에 실패해도 원래 실패를 응답하도록 정리 예외는 원래 예외에 덧붙인다.
	 * 정리되지 못한 기록은 처리 기한이 지나면 같은 키의 재시도가 이어받는다.
	 */
	private void release(IdempotencyExecution execution, Throwable failure) {
		try {
			idempotencyRecordStore.release(execution);
		} catch (RuntimeException releaseFailure) {
			failure.addSuppressed(releaseFailure);
		}
	}

	private ResponseEntity<byte[]> replay(IdempotencyRecordEntity completed) {
		ResponseEntity.BodyBuilder builder = ResponseEntity.status(completed.getResponseStatus());
		if (completed.getResponseBody() == null) {
			return builder.build();
		}
		return builder.contentType(MediaType.APPLICATION_JSON)
			.body(completed.getResponseBody().getBytes(StandardCharsets.UTF_8));
	}

	private String toJson(Object body) {
		if (body == null) {
			return null;
		}
		try {
			return objectMapper.writeValueAsString(body);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("멱등성 응답을 저장할 수 없습니다.", exception);
		}
	}

	private IdempotencyRequest toIdempotencyRequest(HttpServletRequest request, String clientKey) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()
			|| !(authentication.getPrincipal() instanceof MaitUser user)) {
			throw new JwtException(CommonExceptionCode.JWT_AUTH_EXCEPTION.getMessage());
		}

		IdempotencyRequestWrapper wrapped = WebUtils.getNativeRequest(request, IdempotencyRequestWrapper.class);
		if (wrapped == null) {
			throw new IllegalStateException("멱등성 요청 본문 래퍼가 필요합니다.");
		}
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return new IdempotencyRequest(user.id(), HashUtil.sha256Hex(path), HashUtil.sha256Hex(clientKey),
			HashUtil.sha256Hex(wrapped.getBody()));
	}

	private HttpServletRequest currentRequest() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
			return attributes.getRequest();
		}
		throw new IllegalStateException("@Idempotent는 HTTP 요청 처리 중에만 사용할 수 있습니다.");
	}

	private static class ProceedFailure extends RuntimeException {

		ProceedFailure(Throwable cause) {
			super(cause);
		}
	}
}
