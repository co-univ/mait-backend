package com.coniv.mait.domain.solve.service.component;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.coniv.mait.domain.solve.repository.AnswerSubmitRecordEntityRepository;
import com.coniv.mait.domain.solve.repository.QuestionScorerEntityRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ScorerGenerator {

	private final QuestionScorerEntityRepository questionScorerEntityRepository;

	private final AnswerSubmitRecordEntityRepository answerSubmitRecordEntityRepository;

	// 제출 트랜잭션에 합류해 제출 기록과 함께 커밋·롤백된다. 같은 문제의 동시 정답은 득점자 행 락으로 줄을 선다.
	@Transactional(propagation = Propagation.MANDATORY)
	public void updateScorer(Long questionId, Long userId, Long submitOrder) {
		questionScorerEntityRepository.upsertIfEarlier(questionId, userId, submitOrder);
	}

	// 재채점 트랜잭션의 첫 쿼리로 호출해야 한다. 득점자 행(없으면 그 자리)을 잠가 진행 중인 정답 제출의 커밋을 기다리고,
	// REPEATABLE READ 스냅샷이 그 이후에 잡혀 재채점이 방금 커밋된 제출 기록까지 읽는다.
	@Transactional(propagation = Propagation.MANDATORY)
	public void clearScorer(Long questionId) {
		questionScorerEntityRepository.deleteByQuestionId(questionId);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void recalculateScorer(Long questionId) {
		answerSubmitRecordEntityRepository.findFirstByQuestionIdAndIsCorrectTrueOrderBySubmitOrderAsc(questionId)
			.ifPresent(record -> questionScorerEntityRepository.upsertIfEarlier(
				questionId, record.getUserId(), record.getSubmitOrder()));
	}
}
