package com.coniv.mait.global.idempotency.dto;

/**
 * 저장 키(userId·pathHash·keyHash)는 같은 시도를 찾는 데, fingerprint는 같은 키에 다른 본문을 보냈는지 검증하는 데 쓴다.
 */
public record IdempotencyRequest(Long userId, String pathHash, String keyHash, String fingerprint) {
}
