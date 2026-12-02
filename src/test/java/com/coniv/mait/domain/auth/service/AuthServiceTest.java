package com.coniv.mait.domain.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;

import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.cache.OauthAccessCodeRedisRepository;
import com.coniv.mait.global.auth.jwt.repository.BlackListRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.global.exception.custom.LoginFailException;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

	@InjectMocks
	private AuthService authService;

	@Mock
	private JwtTokenProvider jwtTokenProvider;

	@Mock
	private RefreshTokenRepository refreshTokenRepository;

	@Mock
	private BlackListRepository blackListRepository;

	@Mock
	private OauthAccessCodeRedisRepository oauthAccessCodeRedisRepository;

	@Test
	@DisplayName("유효한 OAuth 코드를 소비하고 액세스 토큰을 반환한다")
	void getAccessTokenFromCode_Success() {
		// given
		String code = "valid-code";
		String accessToken = "test.access.token";
		given(oauthAccessCodeRedisRepository.consumeByCode(code)).willReturn(accessToken);

		// when
		String result = authService.getAccessTokenFromCode(code);

		// then
		assertThat(result).isEqualTo(accessToken);
		then(oauthAccessCodeRedisRepository).should().consumeByCode(code);
	}

	@Test
	@DisplayName("소비할 수 없는 OAuth 코드는 LoginFailException을 던진다")
	void getAccessTokenFromCode_UnavailableCode_ThrowsException() {
		// given
		String code = "unavailable-code";
		given(oauthAccessCodeRedisRepository.consumeByCode(code)).willReturn(null);

		// when & then
		assertThatThrownBy(() -> authService.getAccessTokenFromCode(code))
			.isInstanceOf(LoginFailException.class)
			.hasMessage("유효하지 않은 코드입니다.");
	}

	@Test
	@DisplayName("현재 refresh token을 교체한 경우에만 새 토큰을 반환한다")
	void reissue_Success() {
		// given
		String refreshToken = "valid.refresh.token";
		Long userId = 1L;
		Token newToken = givenReplacementToken(userId);
		long expirationMillis = 1_800_000_000_000L;

		given(jwtTokenProvider.getUserId(refreshToken)).willReturn(userId);
		given(jwtTokenProvider.getExpirationMillis(newToken.refreshToken())).willReturn(expirationMillis);
		given(refreshTokenRepository.rotate(userId, refreshToken, newToken.refreshToken(), expirationMillis))
			.willReturn(true);

		// when
		Token result = authService.reissue(refreshToken);

		// then
		assertThat(result).isEqualTo(newToken);
		then(blackListRepository).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("blacklist에 등록된 refresh token이면 예외를 던진다")
	void reissue_BlacklistedToken_ThrowsException() {
		// given
		String blacklistedToken = "blacklisted.refresh.token";
		willThrow(new BadCredentialsException("Refresh token is blacklisted"))
			.given(jwtTokenProvider).validateRefreshToken(blacklistedToken);

		// when & then
		assertThatThrownBy(() -> authService.reissue(blacklistedToken))
			.isInstanceOf(BadCredentialsException.class)
			.hasMessage("Refresh token is blacklisted");

		then(refreshTokenRepository).shouldHaveNoInteractions();
	}

	@Test
	@DisplayName("저장된 refresh token이 없거나 요청 token과 다르면 LoginFailException을 던진다")
	void reissue_RotationRejected_ThrowsException() {
		// given
		String refreshToken = "valid.refresh.token";
		Long userId = 1L;

		Token newToken = givenReplacementToken(userId);
		given(jwtTokenProvider.getUserId(refreshToken)).willReturn(userId);
		given(refreshTokenRepository.rotate(eq(userId), eq(refreshToken), eq(newToken.refreshToken()), anyLong()))
			.willReturn(false);

		// when & then
		assertThatThrownBy(() -> authService.reissue(refreshToken))
			.isInstanceOf(LoginFailException.class)
			.hasMessage("유효하지 않은 Refresh Token입니다.");
	}

	private Token givenReplacementToken(Long userId) {
		Token token = new Token("new.access.token", "new.refresh.token");
		given(jwtTokenProvider.createToken(userId)).willReturn(token);
		return token;
	}
}
