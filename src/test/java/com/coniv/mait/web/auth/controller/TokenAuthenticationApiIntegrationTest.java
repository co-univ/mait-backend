package com.coniv.mait.web.auth.controller;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.LoginProvider;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.constant.TokenConstants;
import com.coniv.mait.global.auth.jwt.constant.TokenType;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.web.integration.BaseIntegrationTest;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;

public class TokenAuthenticationApiIntegrationTest extends BaseIntegrationTest {

	private static final Instant PAST_EXPIRATION = Instant.parse("2020-01-01T00:00:00Z");

	@Autowired
	private UserEntityRepository userEntityRepository;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Value("${jwt.secretKey}")
	private String secretKey;

	@AfterEach
	void clear() {
		userEntityRepository.deleteAll();
	}

	@Test
	@DisplayName("access token을 Bearer로 전달하면 인증이 필요한 API를 호출할 수 있다")
	void accessToken_Authenticated_Success() throws Exception {
		// given
		UserEntity user = userEntityRepository.save(
			UserEntity.socialLoginUser("test@example.com", "테스트유저", "providerId", LoginProvider.GOOGLE)
		);
		Token token = jwtTokenProvider.createToken(user.getId());

		// when & then
		mockMvc.perform(get("/api/v1/users/me")
				.header("Authorization", "Bearer " + token.accessToken()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.id").value(user.getId()))
			.andExpect(jsonPath("$.data.email").value("test@example.com"));
	}

	@Test
	@DisplayName("액세스 토큰 만료 후 재발급받은 토큰으로 인증 요청을 다시 보낼 수 있다")
	void expiredAccessToken_CanReissueAndRetry() throws Exception {
		// given
		UserEntity user = userEntityRepository.save(
			UserEntity.socialLoginUser("test@example.com", "테스트유저", "providerId", LoginProvider.GOOGLE));
		Long userId = user.getId();
		String expiredAccessToken = signToken(userId, TokenType.ACCESS, PAST_EXPIRATION);
		String refreshToken = signToken(userId, TokenType.REFRESH, Instant.now().plusSeconds(3_600));
		refreshTokenRepository.save(new RefreshToken(userId, refreshToken));

		// when & then
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredAccessToken))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.code").value("A-003"));

		MvcResult reissue = mockMvc.perform(post("/api/v1/auth/reissue")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredAccessToken)
				.cookie(new Cookie(TokenConstants.REFRESH_TOKEN, refreshToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andReturn();
		String accessToken = reissue.getResponse().getHeader(HttpHeaders.AUTHORIZATION);
		assertThat(accessToken).isNotBlank().isNotEqualTo(expiredAccessToken);
		assertThat(refreshTokenRepository.findById(userId)).hasValueSatisfying(rotated -> {
			assertThat(rotated.getRefreshToken()).isNotEqualTo(refreshToken);
			assertThat(reissue.getResponse().getHeader(HttpHeaders.SET_COOKIE))
				.contains(TokenConstants.REFRESH_TOKEN + "=" + rotated.getRefreshToken());
		});

		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.id").value(userId));

		refreshTokenRepository.deleteById(userId);
	}

	@Test
	@DisplayName("만료된 액세스 토큰과 함께 요청해도 공개 API를 호출할 수 있다")
	void expiredAccessToken_PublicEndpoint_Success() throws Exception {
		// given
		String token = signToken(1L, TokenType.ACCESS, PAST_EXPIRATION);

		// when & then
		mockMvc.perform(get("/api/v1/users/nickname/random").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"malformed.token.value"})
	@DisplayName("액세스 토큰이 없거나 잘못된 형식이면 일반 인증 오류를 반환한다")
	void missingOrInvalidAccessToken_ReturnsUnauthorized(String token) throws Exception {
		// given
		MockHttpServletRequestBuilder request = get("/api/v1/users/me");
		if (token != null) {
			request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}

		// when & then
		mockMvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("A-002"));
	}

	@Test
	@DisplayName("만료된 리프레시 토큰을 액세스 토큰으로 보내면 일반 인증 오류를 반환한다")
	void expiredRefreshToken_AsAccessToken_ReturnsUnauthorized() throws Exception {
		// given
		String token = signToken(1L, TokenType.REFRESH, PAST_EXPIRATION);

		// when & then
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("A-002"));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"malformed.token.value"})
	@DisplayName("리프레시 쿠키가 없거나 잘못된 형식이면 재발급 인증 오류를 반환한다")
	void reissue_MissingOrInvalidRefreshToken_ReturnsUnauthorized(String token) throws Exception {
		// given
		String expiredAccessToken = signToken(1L, TokenType.ACCESS, PAST_EXPIRATION);
		MockHttpServletRequestBuilder request = post("/api/v1/auth/reissue")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredAccessToken);
		if (token != null) {
			request.cookie(new Cookie(TokenConstants.REFRESH_TOKEN, token));
		}

		// when & then
		mockMvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("A-002"))
			.andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
	}

	@Test
	@DisplayName("만료된 리프레시 쿠키로는 새 토큰을 발급받을 수 없다")
	void reissue_ExpiredRefreshToken_ReturnsUnauthorized() throws Exception {
		// given
		String token = signToken(1L, TokenType.REFRESH, PAST_EXPIRATION);

		// when & then
		mockMvc.perform(post("/api/v1/auth/reissue").cookie(new Cookie(TokenConstants.REFRESH_TOKEN, token)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("A-002"))
			.andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION))
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
	}

	private String signToken(Long userId, TokenType type, Instant expiration) {
		return Jwts.builder()
			.claim("id", userId)
			.claim("type", type.name())
			.setExpiration(Date.from(expiration))
			.signWith(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
			.compact();
	}
}
