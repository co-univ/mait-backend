package com.coniv.mait.domain.user.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.service.component.SignupUserWriter;
import com.coniv.mait.domain.user.service.dto.UserDto;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.cache.OauthPendingRedisRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.global.util.HashUtil;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityNotFoundException;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

	@Mock
	private UserEntityRepository userEntityRepository;

	@Mock
	private UserNickNameGenerator userNickNameGenerator;

	@Mock
	private SignupUserWriter signupUserWriter;

	@Mock
	private OauthPendingRedisRepository oauthPendingRedisRepository;

	@Mock
	private ObjectMapper objectMapper;

	@Mock
	private JwtTokenProvider jwtTokenProvider;

	@Mock
	private RefreshTokenRepository refreshTokenRepository;

	@InjectMocks
	private UserService userService;

	@Test
	@DisplayName("닉네임 업데이트 성공 - 사용자의 닉네임과 코드가 올바르게 업데이트된다")
	void updateUserNickname_Success() {
		// given
		Long userId = 1L;
		String newNickname = "새로운닉네임";
		String generatedCode = "1234";

		UserEntity mockUser = mock(UserEntity.class);
		when(mockUser.getId()).thenReturn(userId);
		when(mockUser.getNickname()).thenReturn(newNickname);
		when(mockUser.getNicknameCode()).thenReturn(generatedCode);

		when(userEntityRepository.findById(userId)).thenReturn(Optional.of(mockUser));
		when(userNickNameGenerator.generateNicknameCode(newNickname)).thenReturn(generatedCode);

		// when
		UserDto result = userService.updateUserNickname(userId, newNickname);

		// then
		verify(userEntityRepository).findById(userId);
		verify(userNickNameGenerator).generateNicknameCode(newNickname);
		verify(mockUser).updateNickname(newNickname, generatedCode);

		assertThat(result.getNickname()).isEqualTo(newNickname);
		assertThat(result.getNicknameCode()).isEqualTo(generatedCode);
	}

	@Test
	@DisplayName("닉네임 업데이트 실패 - 사용자가 존재하지 않음")
	void updateUserNickname_Failure_UserNotFound() {
		// given
		Long userId = 999L;
		String newNickname = "새로운닉네임";

		UserEntity mockUser = mock(UserEntity.class);

		when(userEntityRepository.findById(userId)).thenReturn(Optional.empty());

		// when & then
		assertThatThrownBy(() -> userService.updateUserNickname(userId, newNickname))
			.isInstanceOf(EntityNotFoundException.class)
			.hasMessageContaining("User not found with id: " + userId);

		verify(userEntityRepository).findById(userId);
		verify(userNickNameGenerator, never()).generateNicknameCode(any());
	}

	@Test
	@DisplayName("랜덤 닉네임 생성 - 형용사와 명사의 조합으로 닉네임이 생성된다")
	void getRandomNickname_ReturnsRandomNickname() {
		// when
		String randomNickname = userService.getRandomNickname();

		// then
		assertThat(randomNickname).isNotNull();
		assertThat(randomNickname).isNotEmpty();
		assertThat(randomNickname.length()).isGreaterThanOrEqualTo(3);
	}

	@Test
	@DisplayName("회원가입 성공 - 가입 완료와 리프레시 토큰 저장 후 가입 토큰을 소비한다")
	void signup_Success_SavesRefreshBeforeConsumingPendingToken() throws Exception {
		// given
		String signupToken = "signup-token";
		String requestHash = HashUtil.sha256Hex(signupToken);
		String nickname = "신규유저";
		String pendingJson = "{\"provider\":\"google\",\"providerId\":\"pid\","
			+ "\"email\":\"new@example.com\",\"name\":\"홍길동\"}";

		OauthPendingPayload payload = OauthPendingPayload.builder()
			.provider("google")
			.providerId("pid")
			.email("new@example.com")
			.name("홍길동")
			.build();

		Long userId = 10L;
		Token expectedToken = new Token("access", "refresh");

		when(oauthPendingRedisRepository.findByKey(signupToken)).thenReturn(pendingJson);
		when(objectMapper.readValue(pendingJson, OauthPendingPayload.class)).thenReturn(payload);
		when(signupUserWriter.createOrFind(requestHash, payload, nickname, List.of())).thenReturn(userId);
		when(jwtTokenProvider.createToken(userId)).thenReturn(expectedToken);

		// when
		Token result = userService.signup(signupToken, nickname, List.of());

		// then
		assertThat(result).isEqualTo(expectedToken);

		InOrder tokenOrder = inOrder(signupUserWriter, jwtTokenProvider, refreshTokenRepository,
			oauthPendingRedisRepository);
		ArgumentCaptor<RefreshToken> refreshTokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);
		tokenOrder.verify(signupUserWriter).createOrFind(requestHash, payload, nickname, List.of());
		tokenOrder.verify(jwtTokenProvider).createToken(userId);
		tokenOrder.verify(refreshTokenRepository).save(refreshTokenCaptor.capture());
		tokenOrder.verify(oauthPendingRedisRepository).deleteByKey(signupToken);
		assertThat(refreshTokenCaptor.getValue().getId()).isEqualTo(userId);
		assertThat(refreshTokenCaptor.getValue().getRefreshToken()).isEqualTo(expectedToken.refreshToken());
	}

	@Test
	@DisplayName("회원가입 실패 - 가입 토큰이 만료되었거나 존재하지 않으면 예외 발생")
	void signup_Failure_SignupTokenNotFound() {
		// given
		String signupToken = "expired-token";
		when(oauthPendingRedisRepository.findByKey(signupToken)).thenReturn(null);

		// when & then
		assertThatThrownBy(() -> userService.signup(signupToken, "닉네임", List.of()))
			.isInstanceOf(EntityNotFoundException.class)
			.hasMessageContaining("Signup token not found or expired");

		verifyNoInteractions(signupUserWriter, jwtTokenProvider, refreshTokenRepository);
		verify(oauthPendingRedisRepository, never()).deleteByKey(any());
	}
}
