package com.coniv.mait.global.idempotency.dto;

/**
 * 기록을 선점한 현재 실행. executionId가 일치하는 실행만 기록을 완료하거나 정리할 수 있다.
 */
public record IdempotencyExecution(Long recordId, String executionId) {
}
