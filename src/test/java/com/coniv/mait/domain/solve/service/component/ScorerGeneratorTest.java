package com.coniv.mait.domain.solve.service.component;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.coniv.mait.domain.solve.entity.AnswerSubmitRecordEntity;
import com.coniv.mait.domain.solve.entity.QuestionScorerEntity;
import com.coniv.mait.domain.solve.repository.AnswerSubmitRecordEntityRepository;
import com.coniv.mait.domain.solve.repository.QuestionScorerEntityRepository;

@ExtendWith(MockitoExtension.class)
class ScorerGeneratorTest {

	@Mock
	private QuestionScorerEntityRepository questionScorerEntityRepository;

	@Mock
	private AnswerSubmitRecordEntityRepository answerSubmitRecordEntityRepository;

	@InjectMocks
	private ScorerGenerator scorerGenerator;

	@Test
	@DisplayName("득점자 갱신 - 제출 순번으로 득점자 upsert 를 요청한다")
	void updateScorer_upsertsScorer() {
		// when
		scorerGenerator.updateScorer(10L, 7L, 2L);

		// then
		verify(questionScorerEntityRepository).upsertIfEarlier(10L, 7L, 2L);
	}

	@Test
	@DisplayName("득점자 잠금 - 문제의 득점자 행을 잠그며 조회한다")
	void lockScorer_locksScorerRow() {
		// when
		scorerGenerator.lockScorer(10L);

		// then
		verify(questionScorerEntityRepository).findWithLockByQuestionId(10L);
	}

	@Test
	@DisplayName("득점자 재계산 - 기존 득점자가 있으면 같은 행을 가장 빠른 정답자로 갱신한다")
	void recalculateScorer_existingScorer_updatesSameRow() {
		// given
		Long questionId = 10L;
		givenFastestCorrect(questionId, 2L, 3L);
		QuestionScorerEntity existingScorer = mock(QuestionScorerEntity.class);
		doReturn(Optional.of(existingScorer)).when(questionScorerEntityRepository).findByQuestionId(questionId);

		// when
		scorerGenerator.recalculateScorer(questionId);

		// then
		verify(existingScorer).updateScorer(2L, 3L);
		verify(questionScorerEntityRepository, never()).save(any());
		verify(questionScorerEntityRepository, never()).delete(any());
	}

	@Test
	@DisplayName("득점자 재계산 - 기존 득점자가 없으면 가장 빠른 정답자로 새로 저장한다")
	void recalculateScorer_noExistingScorer_savesNewScorer() {
		// given
		Long questionId = 10L;
		givenFastestCorrect(questionId, 5L, 1L);
		doReturn(Optional.empty()).when(questionScorerEntityRepository).findByQuestionId(questionId);

		// when
		scorerGenerator.recalculateScorer(questionId);

		// then
		ArgumentCaptor<QuestionScorerEntity> captor = ArgumentCaptor.forClass(QuestionScorerEntity.class);
		verify(questionScorerEntityRepository).save(captor.capture());
		assertThat(captor.getValue())
			.extracting(QuestionScorerEntity::getQuestionId, QuestionScorerEntity::getUserId,
				QuestionScorerEntity::getSubmitOrder)
			.containsExactly(questionId, 5L, 1L);
	}

	@Test
	@DisplayName("득점자 재계산 - 정답 기록이 없으면 기존 득점자를 삭제한다")
	void recalculateScorer_noCorrectRecord_deletesExistingScorer() {
		// given
		Long questionId = 10L;
		doReturn(Optional.empty()).when(answerSubmitRecordEntityRepository)
			.findFirstByQuestionIdAndIsCorrectTrueAndSubmitOrderIsNotNullOrderBySubmitOrderAsc(questionId);
		QuestionScorerEntity existingScorer = mock(QuestionScorerEntity.class);
		doReturn(Optional.of(existingScorer)).when(questionScorerEntityRepository).findByQuestionId(questionId);

		// when
		scorerGenerator.recalculateScorer(questionId);

		// then
		verify(questionScorerEntityRepository).delete(existingScorer);
		verify(questionScorerEntityRepository, never()).save(any());
	}

	private void givenFastestCorrect(Long questionId, Long userId, Long submitOrder) {
		AnswerSubmitRecordEntity fastestCorrect = mock(AnswerSubmitRecordEntity.class);
		doReturn(userId).when(fastestCorrect).getUserId();
		doReturn(submitOrder).when(fastestCorrect).getSubmitOrder();
		doReturn(Optional.of(fastestCorrect)).when(answerSubmitRecordEntityRepository)
			.findFirstByQuestionIdAndIsCorrectTrueAndSubmitOrderIsNotNullOrderBySubmitOrderAsc(questionId);
	}
}
