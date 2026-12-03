package com.coniv.mait.domain.solve.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.coniv.mait.domain.solve.entity.QuestionScorerEntity;

public interface QuestionScorerEntityRepository extends JpaRepository<QuestionScorerEntity, Long> {
	Optional<QuestionScorerEntity> findByQuestionId(Long questionId);

	List<QuestionScorerEntity> findAllByQuestionIdIn(List<Long> questionIds);

	@Modifying
	@Query("DELETE FROM QuestionScorerEntity s WHERE s.questionId IN :questionIds")
	void deleteAllByQuestionIdIn(@Param("questionIds") List<Long> questionIds);

	@Modifying
	@Query("DELETE FROM QuestionScorerEntity s WHERE s.questionId = :questionId")
	void deleteByQuestionId(@Param("questionId") Long questionId);

	// 득점자가 없으면 저장하고, 있으면 더 빠른 순번일 때만 바꾼다. user_id 를 submit_order 보다 먼저 갱신해야 기존 순번과 비교된다.
	@Modifying
	@Query(value = "INSERT INTO question_scorers (question_id, user_id, submit_order, created_at, modified_at) "
		+ "VALUES (:questionId, :userId, :submitOrder, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) "
		+ "ON DUPLICATE KEY UPDATE "
		+ "user_id = CASE WHEN VALUES(submit_order) < submit_order THEN VALUES(user_id) ELSE user_id END, "
		+ "submit_order = LEAST(submit_order, VALUES(submit_order)), "
		+ "modified_at = CURRENT_TIMESTAMP",
		nativeQuery = true)
	void upsertIfEarlier(@Param("questionId") Long questionId, @Param("userId") Long userId,
		@Param("submitOrder") Long submitOrder);
}
