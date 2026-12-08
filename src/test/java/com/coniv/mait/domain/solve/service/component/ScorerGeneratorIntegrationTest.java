package com.coniv.mait.domain.solve.service.component;

import static org.assertj.core.api.Assertions.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.coniv.mait.domain.solve.entity.AnswerSubmitRecordEntity;
import com.coniv.mait.domain.solve.entity.QuestionScorerEntity;
import com.coniv.mait.domain.solve.repository.AnswerSubmitRecordEntityRepository;
import com.coniv.mait.domain.solve.repository.QuestionScorerEntityRepository;

@SpringBootTest
@ActiveProfiles("test")
class ScorerGeneratorIntegrationTest {

	@Autowired
	private ScorerGenerator scorerGenerator;

	@Autowired
	private QuestionScorerEntityRepository questionScorerEntityRepository;

	@Autowired
	private AnswerSubmitRecordEntityRepository answerSubmitRecordEntityRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private TransactionTemplate transactionTemplate;

	private Long questionId;

	@BeforeEach
	void setUp() {
		transactionTemplate = new TransactionTemplate(transactionManager);
		questionId = ThreadLocalRandom.current().nextLong(1_000_000L, 9_000_000L);
	}

	@AfterEach
	void tearDown() {
		questionScorerEntityRepository.findByQuestionId(questionId).ifPresent(questionScorerEntityRepository::delete);
		answerSubmitRecordEntityRepository.deleteAll(
			answerSubmitRecordEntityRepository.findAllByQuestionId(questionId));
	}

	@Test
	@DisplayName("득점자 갱신 - 더 빠른 제출만 득점자를 바꾸고 늦은 제출은 기존 득점자를 유지한다")
	void updateScorer_keepsEarliestSubmitOrder() {
		// when
		transactionTemplate.executeWithoutResult(status -> scorerGenerator.updateScorer(questionId, 5L, 5L));
		transactionTemplate.executeWithoutResult(status -> scorerGenerator.updateScorer(questionId, 3L, 3L));
		transactionTemplate.executeWithoutResult(status -> scorerGenerator.updateScorer(questionId, 4L, 4L));

		// then
		assertThat(questionScorerEntityRepository.findByQuestionId(questionId))
			.hasValueSatisfying(scorer -> assertThat(scorer)
				.extracting(QuestionScorerEntity::getUserId, QuestionScorerEntity::getSubmitOrder)
				.containsExactly(3L, 3L));
	}

	@Test
	@DisplayName("득점자 갱신 - 제출 트랜잭션이 롤백되면 득점자도 저장되지 않는다")
	void updateScorer_rollsBackWithCallerTransaction() {
		// when
		transactionTemplate.executeWithoutResult(status -> {
			scorerGenerator.updateScorer(questionId, 1L, 1L);
			status.setRollbackOnly();
		});

		// then
		assertThat(questionScorerEntityRepository.findByQuestionId(questionId)).isEmpty();
	}

	@Test
	@DisplayName("득점자 갱신 - 제출 트랜잭션 밖에서 호출하면 예외가 발생한다")
	void updateScorer_withoutTransaction_throwsException() {
		// when & then
		assertThatThrownBy(() -> scorerGenerator.updateScorer(questionId, 1L, 1L))
			.isInstanceOf(InvalidDataAccessApiUsageException.class);
		assertThat(questionScorerEntityRepository.findByQuestionId(questionId)).isEmpty();
	}

	@Test
	@DisplayName("득점자 갱신 - 같은 문제에 정답이 동시에 제출돼도 실패 없이 가장 빠른 제출자 한 명만 득점자로 남는다")
	void concurrentUpdateScorer_keepsFastestSubmitter() throws Exception {
		// given
		int submitters = 8;
		List<Long> submitOrders = new ArrayList<>(LongStream.rangeClosed(1, submitters).boxed().toList());
		Collections.shuffle(submitOrders);
		ExecutorService executor = Executors.newFixedThreadPool(submitters);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<?>> results = new ArrayList<>();

		try {
			for (Long submitOrder : submitOrders) {
				results.add(executor.submit(() -> {
					start.await();
					transactionTemplate.executeWithoutResult(
						status -> scorerGenerator.updateScorer(questionId, 100L + submitOrder, submitOrder));
					return null;
				}));
			}

			// when
			start.countDown();

			// then
			for (Future<?> result : results) {
				assertThatCode(() -> result.get(30, TimeUnit.SECONDS)).doesNotThrowAnyException();
			}
		} finally {
			executor.shutdownNow();
		}
		assertThat(questionScorerEntityRepository.findAll().stream()
			.filter(scorer -> scorer.getQuestionId().equals(questionId)))
			.singleElement()
			.extracting(QuestionScorerEntity::getUserId, QuestionScorerEntity::getSubmitOrder)
			.containsExactly(101L, 1L);
	}

	@Test
	@DisplayName("득점자 재계산 - 기존 득점자 행을 유지한 채 가장 빠른 정답 기록으로 갱신한다")
	void recalculateScorer_updatesScorerWithFastestCorrectRecord() {
		// given
		transactionTemplate.executeWithoutResult(status -> scorerGenerator.updateScorer(questionId, 1L, 1L));
		Long scorerId = questionScorerEntityRepository.findByQuestionId(questionId).orElseThrow().getId();
		answerSubmitRecordEntityRepository.saveAll(List.of(
			submitRecord(1L, 1L, false),
			submitRecord(2L, 2L, true),
			submitRecord(3L, 3L, true)));

		// when
		transactionTemplate.executeWithoutResult(status -> {
			scorerGenerator.lockScorer(questionId);
			scorerGenerator.recalculateScorer(questionId);
		});

		// then
		assertThat(questionScorerEntityRepository.findByQuestionId(questionId))
			.hasValueSatisfying(scorer -> assertThat(scorer)
				.extracting(QuestionScorerEntity::getId, QuestionScorerEntity::getUserId,
					QuestionScorerEntity::getSubmitOrder)
				.containsExactly(scorerId, 2L, 2L));
	}

	@Test
	@DisplayName("득점자 재계산 - 제출 순번이 없는 정답 기록은 득점자로 정하지 않는다")
	void recalculateScorer_ignoresCorrectRecordWithoutSubmitOrder() {
		// given
		answerSubmitRecordEntityRepository.saveAll(List.of(
			submitRecord(1L, null, true),
			submitRecord(2L, 2L, true)));

		// when
		transactionTemplate.executeWithoutResult(status -> {
			scorerGenerator.lockScorer(questionId);
			scorerGenerator.recalculateScorer(questionId);
		});

		// then
		assertThat(questionScorerEntityRepository.findByQuestionId(questionId))
			.hasValueSatisfying(scorer -> assertThat(scorer)
				.extracting(QuestionScorerEntity::getUserId, QuestionScorerEntity::getSubmitOrder)
				.containsExactly(2L, 2L));
	}

	@Test
	@DisplayName("득점자 재계산 - 정답 기록이 없으면 득점자가 남지 않는다")
	void recalculateScorer_noCorrectRecord_leavesNoScorer() {
		// given
		transactionTemplate.executeWithoutResult(status -> scorerGenerator.updateScorer(questionId, 1L, 1L));
		answerSubmitRecordEntityRepository.save(submitRecord(1L, 1L, false));

		// when
		transactionTemplate.executeWithoutResult(status -> {
			scorerGenerator.lockScorer(questionId);
			scorerGenerator.recalculateScorer(questionId);
		});

		// then
		assertThat(questionScorerEntityRepository.findByQuestionId(questionId)).isEmpty();
	}

	private AnswerSubmitRecordEntity submitRecord(Long userId, Long submitOrder, boolean isCorrect) {
		return AnswerSubmitRecordEntity.builder()
			.userId(userId)
			.questionId(questionId)
			.isCorrect(isCorrect)
			.submitOrder(submitOrder)
			.build();
	}
}
