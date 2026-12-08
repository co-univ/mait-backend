package com.coniv.mait.domain.solve.service.component;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.coniv.mait.domain.solve.entity.AnswerSubmitRecordEntity;
import com.coniv.mait.domain.solve.entity.QuestionScorerEntity;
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

	public void lockScorer(Long questionId) {
		questionScorerEntityRepository.findWithLockByQuestionId(questionId);
	}

	public void recalculateScorer(Long questionId) {
		Optional<QuestionScorerEntity> scorer = questionScorerEntityRepository.findByQuestionId(questionId);
		Optional<AnswerSubmitRecordEntity> fastestCorrect = answerSubmitRecordEntityRepository
			.findFirstByQuestionIdAndIsCorrectTrueAndSubmitOrderIsNotNullOrderBySubmitOrderAsc(questionId);

		if (fastestCorrect.isEmpty()) {
			scorer.ifPresent(questionScorerEntityRepository::delete);
			return;
		}

		AnswerSubmitRecordEntity record = fastestCorrect.get();
		scorer.ifPresentOrElse(
			existing -> existing.updateScorer(record.getUserId(), record.getSubmitOrder()),
			() -> questionScorerEntityRepository.save(QuestionScorerEntity.builder()
				.questionId(questionId)
				.userId(record.getUserId())
				.submitOrder(record.getSubmitOrder())
				.build()));
	}
}
