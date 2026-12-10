package com.coniv.mait.global.idempotency.schedule;

import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.coniv.mait.global.idempotency.repository.IdempotencyRecordRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 보관 기간이 지난 멱등성 기록을 지운다. 지워진 키로 다시 요청하면 새로운 시도로 처리하며,
 * 중복 제출 여부는 각 업무 규칙이 판단한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdempotencyRecordCleanupJob {

	static final Duration RETENTION = Duration.ofHours(24);

	private final IdempotencyRecordRepository idempotencyRecordRepository;

	@Transactional
	@Scheduled(cron = "${mait.idempotency.cleanup-cron:0 30 4 * * *}", zone = "Asia/Seoul")
	public void deleteExpiredRecords() {
		int deleted = idempotencyRecordRepository.deleteModifiedBefore(LocalDateTime.now().minus(RETENTION));
		log.info("보관 기간이 지난 멱등성 기록을 삭제했습니다. count={}", deleted);
	}
}
