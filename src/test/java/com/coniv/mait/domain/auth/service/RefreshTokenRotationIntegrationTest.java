package com.coniv.mait.domain.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.repository.configuration.EnableRedisRepositories;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.cache.OauthAccessCodeRedisRepository;
import com.coniv.mait.global.auth.jwt.repository.BlackListRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.global.config.RedisConfig;
import com.coniv.mait.global.exception.custom.LoginFailException;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.WeakKeyException;

@SpringBootTest(classes = {RedisConfig.class, AuthService.class, JwtTokenProvider.class,
	RefreshTokenRotationIntegrationTest.RepositoryConfig.class}, properties = {
		"jwt.secretKey=" + RefreshTokenRotationIntegrationTest.SIGNING_KEY,
		"jwt.refresh.expiration=123456"
	})
@ActiveProfiles("test")
class RefreshTokenRotationIntegrationTest {

	static final String SIGNING_KEY = "local-refresh-rotation-integration-test-key";
	private static final DefaultRedisScript<Long> READ_EXPIRATION = new DefaultRedisScript<>(
		"return redis.call('PEXPIRETIME', KEYS[1])", Long.class);

	private final Long userId = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;

	@Autowired
	private AuthService authService;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Autowired
	private BlackListRepository blackListRepository;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@MockitoSpyBean
	private JwtTokenProvider jwtTokenProvider;

	@MockitoBean
	private UserEntityRepository userEntityRepository;

	@MockitoBean
	private BCryptPasswordEncoder bCryptPasswordEncoder;

	@MockitoBean
	private OauthAccessCodeRedisRepository oauthAccessCodeRedisRepository;

	@AfterEach
	void deleteRefreshToken() {
		refreshTokenRepository.deleteById(userId);
	}

	@Test
	@DisplayName("동일한 refresh token을 교체하려는 요청 중 하나만 새 토큰을 받는다")
	void reissue_ConcurrentRequests_OneSucceeds() throws Exception {
		// given
		String currentToken = saveCurrentToken();
		CyclicBarrier signingBarrier = new CyclicBarrier(2);
		willAnswer(invocation -> {
			signingBarrier.await(5, TimeUnit.SECONDS);
			return invocation.callRealMethod();
		}).given(jwtTokenProvider).createToken(userId);

		// when
		try (var executor = Executors.newFixedThreadPool(2)) {
			var first = executor.submit(() -> reissueOrReject(currentToken));
			var second = executor.submit(() -> reissueOrReject(currentToken));
			Token firstToken = first.get(10, TimeUnit.SECONDS);
			Token secondToken = second.get(10, TimeUnit.SECONDS);

			// then
			assertThat(new Token[] {firstToken, secondToken}).filteredOn(token -> token != null)
				.singleElement().satisfies(issued -> {
					assertThat(issued.refreshToken()).isNotEqualTo(currentToken);
					assertThat(refreshTokenRepository.findById(userId)).get()
						.extracting(RefreshToken::getRefreshToken).isEqualTo(issued.refreshToken());
				});
		}
	}

	@Test
	@DisplayName("jti 없는 기존 토큰을 교체하고 Redis 만료 시각을 새 JWT의 exp와 맞춘다")
	void reissue_LegacyToken_SetsSignedExpiration() {
		// given
		Instant now = Instant.now();
		String legacyToken = Jwts.builder()
			.claim("id", userId)
			.claim("type", "REFRESH")
			.setIssuedAt(Date.from(now))
			.setExpiration(Date.from(now.plusSeconds(60)))
			.signWith(Keys.hmacShaKeyFor(SIGNING_KEY.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
			.compact();
		refreshTokenRepository.save(new RefreshToken(userId, legacyToken));

		// when
		Token issued = authService.reissue(legacyToken);

		// then
		Claims claims = Jwts.parserBuilder()
			.setSigningKey(Keys.hmacShaKeyFor(SIGNING_KEY.getBytes(StandardCharsets.UTF_8)))
			.build().parseClaimsJws(issued.refreshToken()).getBody();
		assertThat(claims.getId()).isNotBlank();
		assertThat(storedExpiration()).isEqualTo(claims.getExpiration().getTime());
		assertThat(refreshTokenRepository.findById(userId)).get()
			.extracting(RefreshToken::getRefreshToken).isEqualTo(issued.refreshToken());
		assertThatThrownBy(() -> authService.reissue(legacyToken))
			.isInstanceOf(LoginFailException.class).hasMessage("Refresh Token이 일치하지 않습니다.");
	}

	@Test
	@DisplayName("새 JWT 서명에 실패하면 기존 refresh token과 만료 시각을 보존한다")
	void reissue_SigningFails_PreservesCurrentToken() {
		// given
		String currentToken = saveCurrentToken();
		Long expiration = storedExpiration();
		willThrow(new WeakKeyException("Invalid signing key")).given(jwtTokenProvider).createToken(userId);

		// when & then
		assertThatThrownBy(() -> authService.reissue(currentToken)).isInstanceOf(WeakKeyException.class);
		assertThat(refreshTokenRepository.findById(userId)).get()
			.extracting(RefreshToken::getRefreshToken).isEqualTo(currentToken);
		assertThat(storedExpiration()).isEqualTo(expiration);
		assertThatCode(() -> jwtTokenProvider.validateRefreshToken(currentToken)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("로그아웃하면 교체한 토큰을 폐기한다")
	void logout_RotatedTokens_RevokesSession() {
		// given
		Token issued = authService.reissue(saveCurrentToken());

		try {
			// when
			authService.logout(userId, issued.accessToken(), issued.refreshToken());

			// then
			assertThat(refreshTokenRepository.findById(userId)).isEmpty();
			assertThatThrownBy(() -> jwtTokenProvider.validateAccessToken(issued.accessToken()))
				.isInstanceOf(BadCredentialsException.class);
			assertThatThrownBy(() -> authService.reissue(issued.refreshToken()))
				.isInstanceOf(BadCredentialsException.class);
		} finally {
			blackListRepository.deleteById(issued.accessToken());
			blackListRepository.deleteById(issued.refreshToken());
		}
	}

	private Token reissueOrReject(String token) {
		try {
			return authService.reissue(token);
		} catch (LoginFailException exception) {
			assertThat(exception).hasMessage("Refresh Token이 일치하지 않습니다.");
			return null;
		}
	}

	private String saveCurrentToken() {
		String token = jwtTokenProvider.createToken(userId).refreshToken();
		refreshTokenRepository.save(new RefreshToken(userId, token));
		return token;
	}

	private Long storedExpiration() {
		return redisTemplate.execute(READ_EXPIRATION, List.of(RefreshToken.KEYSPACE + ":" + userId));
	}

	@TestConfiguration(proxyBeanMethods = false)
	@EnableRedisRepositories(basePackageClasses = RefreshTokenRepository.class)
	static class RepositoryConfig {
	}
}
