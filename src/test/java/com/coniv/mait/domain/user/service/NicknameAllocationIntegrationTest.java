package com.coniv.mait.domain.user.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.team.entity.TeamUserEntity;
import com.coniv.mait.domain.team.repository.TeamEntityRepository;
import com.coniv.mait.domain.team.repository.TeamUserEntityRepository;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.LoginProvider;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.service.dto.UserDto;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.cache.OauthPendingRedisRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest(properties =
	"spring.datasource.url=jdbc:h2:mem:nickname_allocation;MODE=MySQL;DATABASE_TO_UPPER=false")
@ActiveProfiles("test")
class NicknameAllocationIntegrationTest {

	private static final String NICKNAME = "테스트닉네임";
	private static final String OCCUPIED_CODE = "0042";
	private static final String FREE_CODE = "0043";

	private final String idSuffix = UUID.randomUUID().toString();
	private final String signupToken = "nickname-test:" + idSuffix;
	private final String signupProviderId = "nickname-signup:" + idSuffix;
	private final List<Long> userIds = new ArrayList<>();

	@Autowired
	private UserService userService;

	@Autowired
	private UserEntityRepository userEntityRepository;

	@Autowired
	private TeamEntityRepository teamEntityRepository;

	@Autowired
	private TeamUserEntityRepository teamUserEntityRepository;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@MockitoSpyBean
	private UserNickNameGenerator userNickNameGenerator;

	@MockitoBean
	private OauthPendingRedisRepository oauthPendingRedisRepository;

	@MockitoBean
	private RefreshTokenRepository refreshTokenRepository;

	@AfterEach
	void cleanUp() {
		userEntityRepository.findByProviderId(signupProviderId).ifPresent(user -> {
			List<TeamUserEntity> memberships = teamUserEntityRepository.findAllByUserFetchJoinActiveTeam(user);
			teamUserEntityRepository.deleteAll(memberships);
			teamEntityRepository.deleteAll(memberships.stream().map(TeamUserEntity::getTeam).toList());
			userEntityRepository.delete(user);
		});
		userEntityRepository.deleteAllById(userIds);
	}

	@Test
	@DisplayName("가입 코드 충돌을 롤백한 뒤 새 트랜잭션에서 가입을 완료한다")
	void signup_CodeCollision_RetriesAfterRollback() throws Exception {
		// given
		seedUser("occupied", NICKNAME, OCCUPIED_CODE);
		preparePendingSignup("new-" + idSuffix + "@example.com");
		List<Integer> completions = recordCodeAllocations(OCCUPIED_CODE, FREE_CODE);

		// when
		Token token = userService.signup(signupToken, "  " + NICKNAME + "  ", List.of());

		// then
		assertThat(token.refreshToken()).isNotBlank();
		assertThat(completions).containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK,
			TransactionSynchronization.STATUS_COMMITTED);
		UserEntity signedUp = userEntityRepository.findByProviderId(signupProviderId).orElseThrow();
		assertThat(signedUp.getFullNickname()).isEqualTo(NICKNAME + "#" + FREE_CODE);
		assertThat(teamUserEntityRepository.findAllByUserFetchJoinActiveTeam(signedUp)).hasSize(1);
	}

	@Test
	@DisplayName("닉네임 변경의 커밋 충돌을 롤백한 뒤 새 코드로 변경한다")
	void updateUserNickname_CodeCollision_RetriesAfterRollback() {
		// given
		seedUser("occupied", NICKNAME, OCCUPIED_CODE);
		UserEntity user = seedUser("rename", "기존닉네임", "1234");
		List<Integer> completions = recordCodeAllocations(OCCUPIED_CODE, FREE_CODE);

		// when
		UserDto renamed = userService.updateUserNickname(user.getId(), "  " + NICKNAME + "  ");

		// then
		assertThat(completions).containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK,
			TransactionSynchronization.STATUS_COMMITTED);
		assertThat(renamed.getFullNickname()).isEqualTo(NICKNAME + "#" + FREE_CODE);
		assertThat(userEntityRepository.findById(user.getId())).get()
			.extracting(UserEntity::getFullNickname).isEqualTo(renamed.getFullNickname());
	}

	@Test
	@DisplayName("닉네임이 같으면 기존 네 자리 코드를 유지한다")
	void updateUserNickname_Unchanged_KeepsCode() {
		// given
		UserEntity user = seedUser("unchanged", NICKNAME, OCCUPIED_CODE);

		// when
		UserDto unchanged = userService.updateUserNickname(user.getId(), "  " + NICKNAME + "  ");

		// then
		assertThat(unchanged.getFullNickname()).isEqualTo(NICKNAME + "#" + OCCUPIED_CODE);
		then(userNickNameGenerator).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("닉네임 코드가 세 번 충돌하면 원래 닉네임을 보존한다")
	void updateUserNickname_ThreeCollisions_PreservesOriginalNickname() {
		// given
		seedUser("occupied", NICKNAME, OCCUPIED_CODE);
		UserEntity user = seedUser("rename", "기존닉네임", "1234");
		List<Integer> completions = recordCodeAllocations(OCCUPIED_CODE, OCCUPIED_CODE, OCCUPIED_CODE);

		// when & then
		assertThatThrownBy(() -> userService.updateUserNickname(user.getId(), NICKNAME))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(completions).containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK,
			TransactionSynchronization.STATUS_ROLLED_BACK, TransactionSynchronization.STATUS_ROLLED_BACK);
		assertThat(userEntityRepository.findById(user.getId())).get()
			.extracting(UserEntity::getFullNickname).isEqualTo("기존닉네임#1234");
	}

	@Test
	@DisplayName("호출자 트랜잭션의 닉네임 변경 충돌은 해당 트랜잭션에서 처리한다")
	void updateUserNickname_ExistingTransaction_LeavesRollbackToCaller() {
		// given
		seedUser("occupied", NICKNAME, OCCUPIED_CODE);
		UserEntity user = seedUser("rename", "기존닉네임", "1234");
		List<Integer> completions = recordCodeAllocations(OCCUPIED_CODE);
		// when & then
		assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
			userService.updateUserNickname(user.getId(), NICKNAME);
			userEntityRepository.flush();
		})).isInstanceOf(DataIntegrityViolationException.class);
		assertThat(completions).containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertThat(userEntityRepository.findById(user.getId())).get()
			.extracting(UserEntity::getFullNickname).isEqualTo("기존닉네임#1234");
	}

	@Test
	@DisplayName("가입 이메일 유니크 제약 위반은 재시도하지 않는다")
	void signup_EmailCollision_DoesNotRetry() throws Exception {
		// given
		UserEntity existingUser = seedUser("registered", "기존닉네임", OCCUPIED_CODE);
		preparePendingSignup(existingUser.getEmail());
		List<Integer> completions = recordCodeAllocations(FREE_CODE);

		// when & then
		assertThatThrownBy(() -> userService.signup(signupToken, NICKNAME, List.of()))
			.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(completions).containsExactly(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertThat(userEntityRepository.findByProviderId(signupProviderId)).isEmpty();
		then(oauthPendingRedisRepository).should(never()).deleteByKey(signupToken);
		then(refreshTokenRepository).shouldHaveNoInteractions();
	}

	private UserEntity seedUser(String prefix, String nickname, String code) {
		String identity = prefix + "-" + idSuffix;
		UserEntity user = UserEntity.socialLoginUser(identity + "@example.com", prefix, identity, LoginProvider.GOOGLE);
		user.updateNickname(nickname, code);
		UserEntity saved = userEntityRepository.save(user);
		userIds.add(saved.getId());
		return saved;
	}

	private void preparePendingSignup(String email) throws JsonProcessingException {
		OauthPendingPayload pending = OauthPendingPayload.builder()
			.provider("google").providerId(signupProviderId).email(email).name("가입사용자").build();
		given(oauthPendingRedisRepository.findByKey(signupToken)).willReturn(objectMapper.writeValueAsString(pending));
	}

	private List<Integer> recordCodeAllocations(String... codes) {
		List<Integer> completions = new ArrayList<>();
		willAnswer(invocation -> {
			String code = codes[completions.size()];
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCompletion(int status) {
					completions.add(status);
				}
			});
			return code;
		}).given(userNickNameGenerator).generateNicknameCode(anyString());
		return completions;
	}
}
