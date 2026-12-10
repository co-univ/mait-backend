package com.coniv.mait.global.idempotency;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.coniv.mait.domain.question.entity.MultipleChoiceEntity;
import com.coniv.mait.domain.question.entity.MultipleQuestionEntity;
import com.coniv.mait.domain.question.entity.QuestionSetEntity;
import com.coniv.mait.domain.question.entity.QuestionSetParticipantEntity;
import com.coniv.mait.domain.question.enums.ParticipantStatus;
import com.coniv.mait.domain.question.enums.QuestionStatusType;
import com.coniv.mait.domain.question.repository.MultipleChoiceEntityRepository;
import com.coniv.mait.domain.question.repository.QuestionEntityRepository;
import com.coniv.mait.domain.question.repository.QuestionSetEntityRepository;
import com.coniv.mait.domain.question.repository.QuestionSetParticipantRepository;
import com.coniv.mait.domain.question.service.component.QuestionRedisKeys;
import com.coniv.mait.domain.solve.entity.AnswerSubmitRecordEntity;
import com.coniv.mait.domain.solve.repository.AnswerSubmitRecordEntityRepository;
import com.coniv.mait.domain.solve.repository.QuestionScorerEntityRepository;
import com.coniv.mait.domain.team.entity.TeamEntity;
import com.coniv.mait.domain.team.entity.TeamUserEntity;
import com.coniv.mait.domain.team.repository.TeamEntityRepository;
import com.coniv.mait.domain.team.repository.TeamUserEntityRepository;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.model.MaitUser;
import com.coniv.mait.global.idempotency.dto.IdempotencyRequest;
import com.coniv.mait.global.idempotency.entity.IdempotencyRecordEntity;
import com.coniv.mait.global.idempotency.repository.IdempotencyRecordRepository;
import com.coniv.mait.global.util.HashUtil;
import com.coniv.mait.login.WithCustomUser;
import com.coniv.mait.web.integration.BaseIntegrationTest;

@WithCustomUser
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class IdempotencyIntegrationTest extends BaseIntegrationTest {

	@Autowired
	private TestRestTemplate http;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@Autowired
	private UserEntityRepository users;

	@Autowired
	private TeamEntityRepository teams;

	@Autowired
	private TeamUserEntityRepository memberships;

	@Autowired
	private QuestionSetParticipantRepository participants;

	@Autowired
	private QuestionSetEntityRepository questionSets;

	@Autowired
	private QuestionEntityRepository questions;

	@MockitoSpyBean
	private AnswerSubmitRecordEntityRepository submissions;

	@Autowired
	private MultipleChoiceEntityRepository choices;

	@Autowired
	private QuestionScorerEntityRepository scorers;

	@Autowired
	private IdempotencyRecordRepository idempotencyRecords;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private StringRedisTemplate redis;

	private Fixture fixture;
	private String clientKey;
	private String body;

	@BeforeEach
	void setUp() {
		Long userId = ((MaitUser)SecurityContextHolder.getContext().getAuthentication().getPrincipal()).id();
		fixture = transactions.execute(status -> {
			UserEntity user = users.findById(userId).orElseThrow();
			TeamEntity team = teams.save(TeamEntity.ofGroup("idempotency-test", userId));
			TeamUserEntity membership = memberships.save(TeamUserEntity.createPlayerUser(user, team));
			QuestionSetEntity questionSet = questionSets.save(QuestionSetEntity.builder().teamId(team.getId()).build());
			QuestionSetParticipantEntity participant = participants.save(QuestionSetParticipantEntity.builder()
				.status(ParticipantStatus.ACTIVE).questionSet(questionSet).user(user).winner(false).build());
			MultipleQuestionEntity question = questions.save(MultipleQuestionEntity.builder().number(1L)
				.questionSet(questionSet).lexoRank("m").questionStatus(QuestionStatusType.SOLVE_PERMISSION).build());
			return new Fixture(userId, team.getId(), membership.getId(), questionSet.getId(), participant.getId(),
				question.getId());
		});
		clientKey = "test-" + UUID.randomUUID();
		body = "{\"type\":\"MULTIPLE\",\"userId\":" + userId + ",\"submitAnswers\":[1]}";
	}

	@AfterEach
	void tearDown() throws Exception {
		transactions.executeWithoutResult(status -> {
			idempotencyRecords.deleteAll();
			submissions.deleteAllByQuestionIdIn(List.of(fixture.questionId()));
			scorers.findByQuestionId(fixture.questionId()).ifPresent(scorers::delete);
			choices.deleteBulkAllByQuestionId(fixture.questionId());
			participants.deleteById(fixture.participantId());
			questions.deleteById(fixture.questionId());
			questionSets.deleteById(fixture.questionSetId());
			memberships.deleteById(fixture.membershipId());
			teams.deleteById(fixture.teamId());
		});
		redis.delete(List.of(QuestionRedisKeys.submitOrder(fixture.questionId()),
			QuestionRedisKeys.submitFirstTime(fixture.questionId())));
	}

	@Test
	@DisplayName("실제 Tomcat HTTP 재시도는 상태·본문·Content-Type을 복원하고 DB 기록을 한 건 유지한다")
	void realHttpRetryRestoresResponseAndSingleRecord() {
		// given
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(jwtTokenProvider.createToken(fixture.userId()).accessToken());
		headers.setContentType(MediaType.APPLICATION_JSON);
		headers.set("Idempotency-Key", clientKey);
		HttpEntity<String> request = new HttpEntity<>(body, headers);

		// when
		var first = http.exchange(path(), HttpMethod.POST, request, byte[].class);
		var replay = http.exchange(path(), HttpMethod.POST, request, byte[].class);

		// then
		assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(replay.getStatusCode()).isEqualTo(first.getStatusCode());
		assertThat(replay.getBody()).isEqualTo(first.getBody());
		assertThat(first.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
		assertThat(replay.getHeaders().getContentType()).isEqualTo(first.getHeaders().getContentType());
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
	}

	@Test
	@DisplayName("동일한 정답 제출 요청을 재시도해도 DB에 한 번만 저장하고 동일 응답을 반환한다")
	void repeatedSubmissionReturnsSameResponseAndSingleRecord() throws Exception {
		// when
		MvcResult first = submit(body);
		MvcResult replay = submit(body);
		// then
		assertThat(replay.getResponse().getContentAsByteArray()).isEqualTo(first.getResponse().getContentAsByteArray());
		assertThat(replay.getResponse().getContentType()).isEqualTo(first.getResponse().getContentType());
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
	}

	@Test
	@DisplayName("동시에 같은 답안을 제출해도 DB 기록과 성공 응답은 하나로 유지한다")
	void concurrentSubmissionsProduceOneRecord() throws Exception {
		// given
		int count = 8;
		CountDownLatch ready = new CountDownLatch(count);
		CountDownLatch start = new CountDownLatch(1);
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		try (var executor = Executors.newFixedThreadPool(count)) {
			List<Future<MvcResult>> requests = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				requests.add(executor.submit(() -> {
					ready.countDown();
					if (!start.await(5, TimeUnit.SECONDS)) {
						throw new IllegalStateException("동시 시작 대기 시간 초과");
					}
					return mockMvc.perform(post(path()).with(authentication(auth))
						.header("Idempotency-Key", clientKey).contentType(MediaType.APPLICATION_JSON).content(body))
						.andReturn();
				}));
			}
			// when
			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			List<String> successfulBodies = new ArrayList<>();
			for (Future<MvcResult> request : requests) {
				var response = request.get(10, TimeUnit.SECONDS).getResponse();
				assertThat(response.getStatus()).isIn(200, 409);
				if (response.getStatus() == 200) {
					successfulBodies.add(response.getContentAsString());
				} else {
					assertThat(objectMapper.readTree(response.getContentAsByteArray()).path("code").asText())
						.isEqualTo("C-005");
				}
			}
			// then
			assertThat(successfulBodies).isNotEmpty();
			assertThat(successfulBodies.stream().distinct()).hasSize(1);
			assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
		}
	}

	@Test
	@DisplayName("실패 응답 직후 같은 키로 재시도하면 실제 제출을 수행한다")
	void failedRequestCanRetryImmediately() throws Exception {
		// given
		transactions.executeWithoutResult(status -> questions.findById(fixture.questionId()).orElseThrow()
			.updateQuestionStatus(QuestionStatusType.NOT_OPEN));
		// when
		mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isBadRequest());
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).isEmpty();
		transactions.executeWithoutResult(status -> questions.findById(fixture.questionId()).orElseThrow()
			.updateQuestionStatus(QuestionStatusType.SOLVE_PERMISSION));
		submit(body);
		// then
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
	}

	@Test
	@DisplayName("서비스에서 저장 후 실패하면 DB 롤백 후 동일 키로 재시도할 수 있다")
	void rolledBackSubmissionCanRetry() throws Exception {
		// given
		var repositoryAnswer = mockingDetails(submissions).getMockCreationSettings().getDefaultAnswer();
		doAnswer(invocation -> {
			AnswerSubmitRecordEntity saved = (AnswerSubmitRecordEntity)repositoryAnswer.answer(invocation);
			assertThat(saved.getId()).isNotNull();
			throw new IllegalStateException("답안 저장 이후 실패");
		}).doAnswer(repositoryAnswer).when(submissions).save(any(AnswerSubmitRecordEntity.class));
		// when
		mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isInternalServerError());
		// then
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).isEmpty();
		submit(body);
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
	}

	@Test
	@DisplayName("완료된 키로 다른 답안을 제출하면 캐시를 반환하지 않고 422로 거절한다")
	void changedAnswerRejected() throws Exception {
		submit(body);
		mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body.replace("[1]", "[2]")))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("C-011"));
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
	}

	@Test
	@DisplayName("정답 제출 후 같은 키로 재요청하면 이미 정답 처리됨(QS-003) 대신 최초 200 응답을 반환한다")
	void correctSubmissionReplaysFirstResponse() throws Exception {
		// given
		transactions.executeWithoutResult(status -> {
			MultipleQuestionEntity question = (MultipleQuestionEntity)questions.findById(fixture.questionId())
				.orElseThrow();
			choices.save(MultipleChoiceEntity.builder().question(question).number(1).isCorrect(true).build());
		});
		// when
		MvcResult first = submit(body);
		MvcResult replay = submit(body);
		// then
		assertThat(objectMapper.readTree(first.getResponse().getContentAsByteArray()).path("data").path("isCorrect")
			.asBoolean()).isTrue();
		assertThat(replay.getResponse().getContentAsByteArray()).isEqualTo(first.getResponse().getContentAsByteArray());
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
		mockMvc.perform(post(path()).header("Idempotency-Key", "other-" + clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("QS-003"));
	}

	@Test
	@DisplayName("다른 실행이 처리 중인 키는 같은 본문이면 409, 다른 본문이면 422로 거절한다")
	void processingKeyRejected() throws Exception {
		// given
		saveProcessingRecord(body, LocalDateTime.now().plusMinutes(1));
		// when / then
		mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("C-005"));
		mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body.replace("[1]", "[2]")))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("C-011"));
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).isEmpty();
	}

	@Test
	@DisplayName("처리 기한이 지난 PROCESSING 기록은 같은 키의 재시도가 이어받아 처리한다")
	void expiredProcessingRecordIsTakenOver() throws Exception {
		// given
		IdempotencyRecordEntity abandoned = saveProcessingRecord(body, LocalDateTime.now().minusSeconds(1));
		// when
		submit(body);
		// then
		IdempotencyRecordEntity record = idempotencyRecords.findById(abandoned.getId()).orElseThrow();
		assertThat(record.isCompleted()).isTrue();
		assertThat(record.getExecutionId()).isNotEqualTo(abandoned.getExecutionId());
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).hasSize(1);
	}

	@Test
	@DisplayName("처리 중 다른 실행에 소유권을 넘겨준 실행은 업무 데이터를 롤백하고 기록을 건드리지 않는다")
	void executionThatLostOwnershipRollsBack() throws Exception {
		// given
		var repositoryAnswer = mockingDetails(submissions).getMockCreationSettings().getDefaultAnswer();
		TransactionTemplate otherExecution = new TransactionTemplate(transactions.getTransactionManager());
		otherExecution.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		doAnswer(invocation -> {
			otherExecution.executeWithoutResult(status -> idempotencyRecords.findAll()
				.forEach(record -> ReflectionTestUtils.setField(record, "executionId", "other-execution")));
			return repositoryAnswer.answer(invocation);
		}).when(submissions).save(any(AnswerSubmitRecordEntity.class));
		// when
		mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("C-005"));
		// then
		assertThat(submissions.findAllByQuestionId(fixture.questionId())).isEmpty();
		IdempotencyRecordEntity record = idempotencyRecords.findAll().getFirst();
		assertThat(record.isCompleted()).isFalse();
		assertThat(record.getExecutionId()).isEqualTo("other-execution");
	}

	private IdempotencyRecordEntity saveProcessingRecord(String content, LocalDateTime leaseUntil) {
		IdempotencyRequest request = new IdempotencyRequest(fixture.userId(), HashUtil.sha256Hex(path()),
			HashUtil.sha256Hex(clientKey), HashUtil.sha256Hex(content));
		return idempotencyRecords.save(IdempotencyRecordEntity.processing(request, "abandoned-execution", leaseUntil));
	}

	private MvcResult submit(String content) throws Exception {
		return mockMvc.perform(post(path()).header("Idempotency-Key", clientKey)
				.contentType(MediaType.APPLICATION_JSON).content(content))
			.andExpect(status().isOk()).andReturn();
	}

	private String path() {
		return "/api/v1/question-sets/" + fixture.questionSetId() + "/questions/" + fixture.questionId() + "/submit";
	}

	private record Fixture(Long userId, Long teamId, Long membershipId, Long questionSetId, Long participantId,
		Long questionId) {
	}
}
