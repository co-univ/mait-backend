package com.coniv.mait.domain.solve.service.component;

import org.springframework.stereotype.Component;

import com.coniv.mait.domain.solve.repository.AnswerSubmitRecordEntityRepository;
import com.coniv.mait.domain.solve.repository.QuestionScorerEntityRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ScorerGenerator {

	private final QuestionScorerEntityRepository questionScorerEntityRepository;

	private final AnswerSubmitRecordEntityRepository answerSubmitRecordEntityRepository;

	public void updateScorer(Long questionId, Long userId, Long submitOrder) {
		questionScorerEntityRepository.upsertIfEarlier(questionId, userId, submitOrder);
	}

	public void clearScorer(Long questionId) {
		questionScorerEntityRepository.deleteByQuestionId(questionId);
	}

	public void recalculateScorer(Long questionId) {
		answerSubmitRecordEntityRepository.findFirstByQuestionIdAndIsCorrectTrueOrderBySubmitOrderAsc(questionId)
			.ifPresent(record -> questionScorerEntityRepository.upsertIfEarlier(
				questionId, record.getUserId(), record.getSubmitOrder()));
	}
}
