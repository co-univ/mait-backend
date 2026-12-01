package com.coniv.mait.domain.user.service.component;

import java.util.regex.Pattern;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.coniv.mait.domain.user.entity.UserEntity;

@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1)
class NicknameAllocationRetryAspect {

	private static final int MAX_ATTEMPTS = 3;
	private static final Pattern H2_NICKNAME_CODE_INDEX = Pattern.compile(
		Pattern.quote(UserEntity.NICKNAME_CODE_CONSTRAINT) + "_INDEX_[0-9A-F]+", Pattern.CASE_INSENSITIVE);

	@Around("execution(* com.coniv.mait.domain.user.service.UserService.signup(..)) || "
		+ "execution(* com.coniv.mait.domain.user.service.UserService.updateUserNickname(..))")
	Object retryAllocation(ProceedingJoinPoint invocation) throws Throwable {
		// An existing transaction's owner controls its rollback and retry.
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			return invocation.proceed();
		}

		for (int attempt = 1; ; attempt++) {
			try {
				return invocation.proceed();
			} catch (RuntimeException exception) {
				if (attempt == MAX_ATTEMPTS || !isNicknameCodeCollision(exception)) {
					throw exception;
				}
			}
		}
	}

	private boolean isNicknameCodeCollision(Throwable failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				return isNicknameCodeConstraint(violation);
			}
		}
		return false;
	}

	private boolean isNicknameCodeConstraint(ConstraintViolationException violation) {
		String constraint = violation.getConstraintName();
		if (constraint == null || violation.getKind() != ConstraintViolationException.ConstraintKind.UNIQUE) {
			return false;
		}

		String indexName = constraint.substring(constraint.lastIndexOf('.') + 1);
		return UserEntity.NICKNAME_CODE_CONSTRAINT.equalsIgnoreCase(indexName)
			|| ("23505".equals(violation.getSQLState()) && H2_NICKNAME_CODE_INDEX.matcher(indexName).matches());
	}
}
