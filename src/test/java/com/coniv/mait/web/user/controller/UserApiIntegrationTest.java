package com.coniv.mait.web.user.controller;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.team.entity.TeamEntity;
import com.coniv.mait.domain.team.entity.TeamUserEntity;
import com.coniv.mait.domain.team.enums.TeamType;
import com.coniv.mait.domain.team.enums.TeamUserRole;
import com.coniv.mait.domain.team.repository.TeamEntityRepository;
import com.coniv.mait.domain.team.repository.TeamUserEntityRepository;
import com.coniv.mait.domain.user.entity.PolicyEntity;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.PolicyCategory;
import com.coniv.mait.domain.user.enums.PolicyTiming;
import com.coniv.mait.domain.user.enums.PolicyType;
import com.coniv.mait.domain.user.repository.PolicyEntityRepository;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.repository.UserPolicyCheckHistoryRepository;
import com.coniv.mait.domain.user.service.PolicyService;
import com.coniv.mait.domain.user.service.UserService;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.cache.OauthPendingRedisRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.global.filter.JwtAuthorizationFilter;
import com.coniv.mait.login.WithCustomUser;
import com.coniv.mait.web.integration.BaseIntegrationTest;
import com.coniv.mait.web.user.dto.PolicyCheckRequest;
import com.coniv.mait.web.user.dto.SignUpApiRequest;
import com.coniv.mait.web.user.dto.UpdateNicknameRequest;
import com.coniv.mait.global.exception.custom.IdempotencyException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.Cookie;

@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:signup_api;MODE=MySQL;DATABASE_TO_UPPER=false")
public class UserApiIntegrationTest extends BaseIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	JwtAuthorizationFilter jwtAuthenticationFilter;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private UserEntityRepository userEntityRepository;

	@Autowired
	private PolicyEntityRepository policyEntityRepository;

	@Autowired
	private TeamEntityRepository teamEntityRepository;

	@Autowired
	private TeamUserEntityRepository teamUserEntityRepository;

	@Autowired
	private OauthPendingRedisRepository oauthPendingRedisRepository;

	@Autowired
	private UserPolicyCheckHistoryRepository userPolicyCheckHistoryRepository;

	@Autowired
	private UserService userService;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@MockitoSpyBean
	private PolicyService policyService;

	@MockitoSpyBean
	private RefreshTokenRepository refreshTokenRepository;

	private SignupFixture signupFixture;

	@AfterEach
	void clearSignup() {
		if (signupFixture == null) {
			return;
		}

		oauthPendingRedisRepository.deleteByKey(signupFixture.token());
		userEntityRepository.findByProviderId(signupFixture.providerId()).ifPresent(user -> {
			refreshTokenRepository.deleteById(user.getId());
			userPolicyCheckHistoryRepository.deleteAll(userPolicyCheckHistoryRepository.findAllByUserId(user.getId()));
			List<TeamUserEntity> memberships = teamUserEntityRepository.findAllByUserFetchJoinActiveTeam(user);
			teamUserEntityRepository.deleteAll(memberships);
			teamEntityRepository.deleteAll(memberships.stream().map(TeamUserEntity::getTeam).toList());
			userEntityRepository.delete(user);
		});
		policyEntityRepository.deleteById(signupFixture.policyId());
	}

	@BeforeEach
	void passThroughJwtFilter() throws Exception {
		Mockito.doAnswer(inv -> {
			ServletRequest request = inv.getArgument(0);
			ServletResponse response = inv.getArgument(1);
			FilterChain chain = inv.getArgument(2);
			chain.doFilter(request, response);
			return null;
		}).when(jwtAuthenticationFilter).doFilter(Mockito.any(), Mockito.any(), Mockito.any());
	}

	@Test
	@Transactional
	@WithCustomUser(email = "test@example.com", name = "테스트유저")
	@DisplayName("사용자 정보 반환 API 통합 테스트")
	void getUserInfo_Success() throws Exception {
		// when & then
		mockMvc.perform(get("/api/v1/users/me")
				.with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.email").value("test@example.com"))
			.andExpect(jsonPath("$.data.name").value("테스트유저"));
	}

	@Test
	@Transactional
	@WithCustomUser(email = "test@example.com", name = "테스트유저")
	@DisplayName("닉네임 변경 API 통합 테스트")
	void updateUserNickname_Success() throws Exception {
		// given
		UpdateNicknameRequest request = new UpdateNicknameRequest("빠른고양이");

		// when & then
		mockMvc.perform(patch("/api/v1/users/nickname")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request))
				.with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.nickname").value("빠른고양이"))
			.andExpect(jsonPath("$.data.fullNickname").exists());

		// then
		UserEntity user = userEntityRepository.findByEmail("test@example.com").orElseThrow();
		assertThat(user.getNickname()).isEqualTo("빠른고양이");
		assertThat(user.getNicknameCode()).isNotNull();
		assertThat(user.getNicknameCode()).hasSize(4);
		assertThat(user.getFullNickname()).startsWith("빠른고양이#");
	}

	@Test
	@Transactional
	@WithCustomUser(email = "test@example.com", name = "테스트유저")
	@DisplayName("랜덤 닉네임 반환 API 통합 테스트 - 성공")
	void getRandomNickname_Success() throws Exception {
		// when & then
		mockMvc.perform(get("/api/v1/users/nickname/random")
				.with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.nickname").exists())
			.andExpect(jsonPath("$.data.nickname").isNotEmpty());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	@DisplayName("회원가입 API 통합 테스트 - 가입 완료 시 개인 워크스페이스가 함께 생성된다")
	void signup_Success_CreatesPersonalWorkspace() throws Exception {
		// given
		signupFixture = prepareSignup();
		SignUpApiRequest request = new SignUpApiRequest("신규닉네임", signupFixture.policyChecks());

		// when
		mockMvc.perform(post("/api/v1/users/sign-up")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request))
				.cookie(new Cookie("OAUTH_SIGNUP_KEY", signupFixture.token()))
				.with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true));

		// then
		UserEntity savedUser = assertSignupSaved("신규닉네임");
		assertThat(refreshTokenRepository.findById(savedUser.getId())).isPresent();
		assertThat(oauthPendingRedisRepository.findByKey(signupFixture.token())).isNull();
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	@DisplayName("가입 DB 커밋에 실패하면 가입 토큰이 남고 같은 요청을 다시 처리할 수 있다")
	void signup_CommitFailure_RetriesWithoutOrphanRefreshToken() throws Exception {
		// given
		signupFixture = prepareSignup();
		List<PolicyCheckRequest> policyChecks = signupFixture.policyChecks();
		long teamCount = teamEntityRepository.count();
		long membershipCount = teamUserEntityRepository.count();
		long policyHistoryCount = userPolicyCheckHistoryRepository.count();
		Mockito.doAnswer(invocation -> {
			Object checkTime = invocation.callRealMethod();
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void beforeCommit(boolean readOnly) {
					throw new DataIntegrityViolationException("가입 DB 커밋 실패 테스트");
				}
			});
			return checkTime;
		}).when(policyService).checkPolicies(Mockito.anyLong(), Mockito.eq(policyChecks));

		// when
		assertThatThrownBy(() -> userService.signup(signupFixture.token(), "신규닉네임", policyChecks))
			.isInstanceOf(DataIntegrityViolationException.class);

		// then
		assertThat(userEntityRepository.findByProviderId(signupFixture.providerId())).isEmpty();
		assertThat(teamEntityRepository.count()).isEqualTo(teamCount);
		assertThat(teamUserEntityRepository.count()).isEqualTo(membershipCount);
		assertThat(userPolicyCheckHistoryRepository.count()).isEqualTo(policyHistoryCount);
		assertThat(oauthPendingRedisRepository.findByKey(signupFixture.token())).isNotNull();
		Mockito.verify(refreshTokenRepository, Mockito.never()).save(Mockito.any(RefreshToken.class));

		Mockito.reset(policyService);
		Token retried = userService.signup(signupFixture.token(), "신규닉네임", policyChecks);
		UserEntity savedUser = assertSignupSaved("신규닉네임");
		assertIssuedTokens(retried, savedUser.getId());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	@DisplayName("가입 커밋 후 Redis 저장 실패를 재시도해도 가입 DB 데이터가 중복 생성되지 않는다")
	void signup_RefreshSaveFailure_ReusesCommittedSignup() throws Exception {
		// given
		signupFixture = prepareSignup();
		List<PolicyCheckRequest> policyChecks = signupFixture.policyChecks();
		Mockito.doThrow(new RedisConnectionFailureException("리프레시 토큰 저장 실패 테스트"))
			.when(refreshTokenRepository).save(Mockito.any(RefreshToken.class));

		// when
		assertThatThrownBy(() -> userService.signup(signupFixture.token(), "신규닉네임", policyChecks))
			.isInstanceOf(RedisConnectionFailureException.class);

		// then
		UserEntity committedUser = assertSignupSaved("신규닉네임");
		assertThat(refreshTokenRepository.findById(committedUser.getId())).isEmpty();
		assertThat(oauthPendingRedisRepository.findByKey(signupFixture.token())).isNotNull();

		Mockito.reset(refreshTokenRepository);
		Token retried = userService.signup(signupFixture.token(), "다른닉네임", policyChecks);
		assertThat(assertSignupSaved("신규닉네임").getId()).isEqualTo(committedUser.getId());
		assertIssuedTokens(retried, committedUser.getId());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	@DisplayName("같은 소셜 계정의 다른 가입 토큰으로는 로그인 토큰을 발급하지 않는다")
	void signup_DifferentTokenForExistingAccount_IsRejected() throws Exception {
		signupFixture = prepareSignup();
		String payload = oauthPendingRedisRepository.findByKey(signupFixture.token());
		userService.signup(signupFixture.token(), "최초닉네임", signupFixture.policyChecks());
		String otherToken = UUID.randomUUID().toString();
		oauthPendingRedisRepository.save(otherToken, payload);
		try {
			Mockito.clearInvocations(refreshTokenRepository);
			assertThatThrownBy(() -> userService.signup(otherToken, "다른닉네임", signupFixture.policyChecks()))
				.isInstanceOf(IdempotencyException.class)
				.hasMessage("이미 가입된 소셜 계정입니다.");
			Mockito.verify(refreshTokenRepository, Mockito.never()).save(Mockito.any(RefreshToken.class));
			assertSignupSaved("최초닉네임");
		} finally {
			oauthPendingRedisRepository.deleteByKey(otherToken);
		}
	}

	private SignupFixture prepareSignup() throws Exception {
		String suffix = UUID.randomUUID().toString();
		PolicyEntity policy = PolicyEntity.builder()
			.title("서비스 이용약관")
			.policyType(PolicyType.ESSENTIAL)
			.category(PolicyCategory.TERMS_OF_SERVICE)
			.timing(PolicyTiming.SIGN_UP)
			.code("TERMS_SERVICE_" + suffix)
			.version(1)
			.content("내용")
			.build();
		Long policyId = policyEntityRepository.save(policy).getId();

		String signupToken = UUID.randomUUID().toString();
		String providerId = "google_" + suffix;
		OauthPendingPayload payload = OauthPendingPayload.builder()
			.provider("google")
			.providerId(providerId)
			.email(suffix + "@example.com")
			.name("신규유저")
			.build();
		oauthPendingRedisRepository.save(signupToken, objectMapper.writeValueAsString(payload));
		return new SignupFixture(signupToken, providerId, policyId);
	}

	private UserEntity assertSignupSaved(String nickname) {
		UserEntity savedUser = userEntityRepository.findByProviderId(signupFixture.providerId()).orElseThrow();
		assertThat(savedUser.getNickname()).isEqualTo(nickname);

		List<TeamUserEntity> joinedTeams = teamUserEntityRepository.findAllByUserFetchJoinActiveTeam(savedUser);
		assertThat(joinedTeams).hasSize(1);

		TeamUserEntity personalMembership = joinedTeams.get(0);
		assertThat(personalMembership.getUserRole()).isEqualTo(TeamUserRole.OWNER);

		TeamEntity personalTeam = personalMembership.getTeam();
		assertThat(personalTeam.getType()).isEqualTo(TeamType.PERSONAL);
		assertThat(personalTeam.getCreatorId()).isEqualTo(savedUser.getId());
		assertThat(personalTeam.getName()).isEqualTo(savedUser.getNickname() + "의 워크스페이스");

		assertThat(teamEntityRepository.findById(personalTeam.getId())).isPresent();
		assertThat(userPolicyCheckHistoryRepository.findAllByUserId(savedUser.getId())).hasSize(1);
		return savedUser;
	}

	private void assertIssuedTokens(Token token, Long userId) {
		assertThat(jwtTokenProvider.getUserId(token.accessToken())).isEqualTo(userId);
		assertThat(refreshTokenRepository.findById(userId).orElseThrow().getRefreshToken())
			.isEqualTo(token.refreshToken());
		assertThat(oauthPendingRedisRepository.findByKey(signupFixture.token())).isNull();
	}

	private record SignupFixture(String token, String providerId, Long policyId) {

		List<PolicyCheckRequest> policyChecks() {
			return List.of(new PolicyCheckRequest(policyId, true));
		}
	}
}
