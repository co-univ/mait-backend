package com.coniv.mait.domain.solve.service.component;

import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.coniv.mait.domain.solve.entity.AnswerSubmitRecordEntity;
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
	@DisplayName("득점자 재계산 - 가장 빠른 정답 기록으로 득점자를 upsert한다")
	void recalculateScorer_fastestCorrectRecord_upsertsScorer() {
		// given
		Long questionId = 10L;
		AnswerSubmitRecordEntity fastestCorrect = mock(AnswerSubmitRecordEntity.class);
		doReturn(2L).when(fastestCorrect).getUserId();
		doReturn(3L).when(fastestCorrect).getSubmitOrder();
		doReturn(Optional.of(fastestCorrect)).when(answerSubmitRecordEntityRepository)
			.findFirstByQuestionIdAndIsCorrectTrueAndSubmitOrderIsNotNullOrderBySubmitOrderAsc(questionId);

		// when
		scorerGenerator.recalculateScorer(questionId);

		// then
		verify(questionScorerEntityRepository).upsertIfEarlier(questionId, 2L, 3L);
	}

	@Test
	@DisplayName("득점자 재계산 - 정답 기록이 없으면 득점자를 건드리지 않는다")
	void recalculateScorer_noCorrectRecord_doesNotTouchScorer() {
		// given
		Long questionId = 10L;
		doReturn(Optional.empty()).when(answerSubmitRecordEntityRepository)
			.findFirstByQuestionIdAndIsCorrectTrueAndSubmitOrderIsNotNullOrderBySubmitOrderAsc(questionId);

		// when
		scorerGenerator.recalculateScorer(questionId);

		// then
		verifyNoInteractions(questionScorerEntityRepository);
	}
}
