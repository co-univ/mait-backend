package com.coniv.mait.web.auth.controller;

import static com.coniv.mait.global.auth.jwt.constant.TokenConstants.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.net.HttpCookie;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.coniv.mait.domain.auth.enums.PendingSignupKey;
import com.coniv.mait.domain.auth.oauth.Oauth2UserDetails;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.LoginProvider;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.global.auth.jwt.BlackList;
import com.coniv.mait.global.auth.jwt.JwtClaimsReader;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.constant.TokenType;
import com.coniv.mait.global.auth.jwt.repository.BlackListRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.global.oauth.OAuth2SuccessHandler;
import com.coniv.mait.web.integration.BaseIntegrationTest;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;

@SpringBootTest(properties = {"jwt.access.expiration=43000", "jwt.refresh.expiration=125000",
	"jwt.secretKey=" + TokenLifetimeApiIntegrationTest.SIGNING_KEY})
class TokenLifetimeApiIntegrationTest extends BaseIntegrationTest {

	static final String SIGNING_KEY = "test-signing-key-only-for-token-lifetime-verification-256-bits";

	private static final DefaultRedisScript<Long> READ_EXPIRATION = new DefaultRedisScript<>(
		"return redis.call('PEXPIRETIME', KEYS[1])", Long.class);

	@Autowired
	private UserEntityRepository users;

	@Autowired
	private BCryptPasswordEncoder passwordEncoder;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@Autowired
	private JwtClaimsReader jwtClaimsReader;

	@Autowired
	private RefreshTokenRepository refreshTokens;

	@Autowired
	private BlackListRepository blackList;

	@Autowired
	private OAuth2SuccessHandler oauthSuccessHandler;

	@Autowired
	private StringRedisTemplate redis;

	private final List<String> blackListIds = new ArrayList<>();
	private UserEntity user;

	@BeforeEach
	void setUp() {
		user = users.save(UserEntity.localLoginUser(UUID.randomUUID() + "@example.com",
			passwordEncoder.encode("test-password"), "테스트 사용자", "닉네임"));
	}

	@AfterEach
	void clear() {
		refreshTokens.deleteById(user.getId());
		for (String token : blackListIds) {
			redis.delete(blackListKey(token));
			redis.opsForSet().remove(BlackList.KEYSPACE, token);
		}
	}

	@Test
	@DisplayName("설정에서 발급한 JWT 만료 시각을 로그인 쿠키와 Redis에 반영한다")
	void login_UsesSignedRefreshExpiration() throws Exception {
		// given
		String request = objectMapper.writeValueAsString(Map.of("email", user.getEmail(), "password", "test-password"));
		long started = System.currentTimeMillis();

		// when
		MockHttpServletResponse response = mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON).content(request))
			.andExpect(status().isOk()).andReturn().getResponse();

		// then
		assertRefreshLifetime(response, started);
	}

	@Test
	@DisplayName("이전 형식의 Redis 해시와 JWT를 읽고 올바른 TTL로 재발급한다")
	void reissue_UsesLegacyStoredToken() throws Exception {
		// given
		String legacy = signedToken(user.getId(), "REFRESH", Instant.now().plusSeconds(60));
		blackListIds.add(legacy);
		String id = user.getId().toString();
		redis.opsForHash().putAll(refreshKey(), Map.of("_class", RefreshToken.class.getName(), "id", id,
			"refreshToken", legacy));
		redis.opsForSet().add(RefreshToken.KEYSPACE, id);
		redis.expire(refreshKey(), Duration.ofDays(7));
		long started = System.currentTimeMillis();

		// when
		MockHttpServletResponse response = mockMvc.perform(post("/api/v1/auth/reissue")
				.cookie(new Cookie(REFRESH_TOKEN, legacy)))
			.andExpect(status().isOk()).andReturn().getResponse();

		// then
		assertRefreshLifetime(response, started);
	}

	@Test
	@DisplayName("로그아웃 때 각 토큰의 서명된 만료 시각을 블랙리스트 Redis TTL에 반영한다")
	void logout_UsesEachTokensExpiration() throws Exception {
		// given
		String access = signedToken(user.getId(), "ACCESS", Instant.now().plusSeconds(19));
		String refresh = signedToken(user.getId(), "REFRESH", Instant.now().plusSeconds(67));
		blackListIds.addAll(List.of(access, refresh));
		refreshTokens.save(new RefreshToken(user.getId(), refresh));

		// when
		MockHttpServletResponse response = mockMvc.perform(post("/api/v1/auth/logout")
				.header("Authorization", "Bearer " + access).cookie(new Cookie(REFRESH_TOKEN, refresh)))
			.andExpect(status().isOk()).andReturn().getResponse();

		// then
		assertThat(readCookie(response, REFRESH_TOKEN).getMaxAge()).isZero();
		assertThat(refreshTokens.findById(user.getId())).isEmpty();
		assertBlackListExpiration(access);
		assertBlackListExpiration(refresh);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"expired", "malformed", "wrong-user"})
	@DisplayName("만료되거나 유효하지 않은 리프레시 쿠키로도 로그아웃할 수 있다")
	void logout_UnusableRefreshCookieStillClearsSession(String cookieKind) throws Exception {
		// given
		Token token = jwtTokenProvider.createToken(user.getId());
		blackListIds.add(token.accessToken());
		refreshTokens.save(new RefreshToken(user.getId(), token.refreshToken()));
		String cookie = switch (cookieKind) {
			case null -> null;
			case "expired" -> signedToken(user.getId(), "REFRESH", Instant.now().minusSeconds(2));
			case "wrong-user" -> signedToken(user.getId() + 1, "REFRESH", Instant.now().plusSeconds(60));
			default -> "malformed-refresh-cookie";
		};
		MockHttpServletRequestBuilder request = post("/api/v1/auth/logout")
			.header("Authorization", "Bearer " + token.accessToken());
		if (cookie != null) {
			blackListIds.add(cookie);
			request.cookie(new Cookie(REFRESH_TOKEN, cookie));
		}

		// when
		MockHttpServletResponse response = mockMvc.perform(request)
			.andExpect(status().isOk()).andReturn().getResponse();

		// then
		assertThat(readCookie(response, REFRESH_TOKEN).getMaxAge()).isZero();
		assertThat(refreshTokens.findById(user.getId())).isEmpty();
		assertBlackListExpiration(token.accessToken());
		assertThat(redis.hasKey(blackListKey(cookie))).isFalse();
	}

	@Test
	@DisplayName("기존 블랙리스트의 해시가 사라져도 서명된 토큰의 만료까지 차단한다")
	void blacklist_ReadsLegacyMembershipUntilSignedExpiration() {
		// given
		String legacy = signedToken(user.getId(), "ACCESS", Instant.now().plusSeconds(60));
		String expired = signedToken(user.getId(), "ACCESS", Instant.EPOCH);
		blackListIds.addAll(List.of(legacy, expired));
		redis.opsForHash().putAll(blackListKey(legacy), Map.of("_class", BlackList.class.getName(), "id", legacy,
			"ttl", "14"));
		redis.opsForSet().add(BlackList.KEYSPACE, legacy, expired);

		// when & then
		assertThat(blackList.findById(legacy)).isPresent();
		assertThatThrownBy(() -> jwtTokenProvider.validateAccessToken(legacy))
			.isInstanceOf(BadCredentialsException.class);
		redis.expireAt(blackListKey(legacy), Instant.EPOCH);
		assertThat(redis.opsForSet().isMember(BlackList.KEYSPACE, legacy)).isTrue();
		assertThatThrownBy(() -> jwtTokenProvider.validateAccessToken(legacy))
			.isInstanceOf(BadCredentialsException.class);
		assertThat(blackList.existsById(expired)).isFalse();
	}

	@Test
	@DisplayName("만료 시각이 지난 리프레시 토큰을 저장해도 Redis 키가 생기지 않는다")
	void save_ExpiredRefreshDoesNotCreateRedisKey() {
		// given
		String expired = signedToken(user.getId(), "REFRESH", Instant.EPOCH);

		// when & then
		assertThatThrownBy(() -> refreshTokens.save(new RefreshToken(user.getId(), expired)))
			.isInstanceOf(BadCredentialsException.class);
		assertThat(expiryOf(refreshKey())).isEqualTo(-2L);
	}

	@Test
	@DisplayName("블랙리스트 저장 시 만료되거나 서명이 유효하지 않은 토큰을 제외한다")
	void blacklist_SaveRequiresValidSignedExpiration() {
		// given
		String expired = signedToken(user.getId(), "ACCESS", Instant.EPOCH);
		String valid = signedToken(user.getId(), "ACCESS", Instant.now().plusSeconds(20));
		String invalid = valid.substring(0, valid.lastIndexOf('.') + 1) + "invalid-signature";
		blackListIds.addAll(List.of(expired, valid, invalid));

		// when
		blackList.revokeIfValid(user.getId(), expired, TokenType.ACCESS);
		blackList.revokeIfValid(user.getId(), invalid, TokenType.ACCESS);
		blackList.revokeIfValid(user.getId(), valid, TokenType.ACCESS);

		// then
		assertThat(expiryOf(blackListKey(expired))).isEqualTo(-2L);
		assertThat(expiryOf(blackListKey(invalid))).isEqualTo(-2L);
		assertBlackListExpiration(valid);
	}

	@Test
	@DisplayName("OAuth 가입 쿠키와 Redis 가입 키가 모두 5분 동안 유효하다")
	void oauthSignup_UsesPendingKeyLifetime() throws Exception {
		// given
		UserEntity newUser = UserEntity.socialLoginUser("new@example.com", "신규 사용자", "google_test",
			LoginProvider.GOOGLE);
		Oauth2UserDetails details = new Oauth2UserDetails(newUser, Map.of(), PendingSignupKey.SIGNUP);
		MockHttpServletResponse response = new MockHttpServletResponse();

		// when
		oauthSuccessHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
			new UsernamePasswordAuthenticationToken(details, "", List.of()));

		// then
		HttpCookie cookie = readCookie(response, OAUTH_SIGNUP_KEY);
		String pendingKey = "$oauth_pending:" + cookie.getValue();
		try {
			assertThat(cookie.getMaxAge()).isEqualTo(300L);
			assertThat(redis.getExpire(pendingKey)).isBetween(298L, 300L);
		} finally {
			redis.delete(pendingKey);
		}
	}

	@Test
	@DisplayName("OAuth 로그인에서 발급한 리프레시 쿠키와 Redis 만료 시각이 JWT를 따른다")
	void oauthLogin_UsesSignedRefreshExpiration() throws Exception {
		// given
		Oauth2UserDetails details = new Oauth2UserDetails(user, Map.of(), PendingSignupKey.LOGIN);
		MockHttpServletResponse response = new MockHttpServletResponse();
		long started = System.currentTimeMillis();

		// when
		oauthSuccessHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
			new UsernamePasswordAuthenticationToken(details, "", List.of()));

		// then
		String query = URI.create(response.getRedirectedUrl()).getQuery();
		try {
			assertRefreshLifetime(response, started);
		} finally {
			redis.delete("$oauth_access_code:" + query.substring("code=".length()));
		}
	}

	private void assertRefreshLifetime(MockHttpServletResponse response, long started) {
		long completed = System.currentTimeMillis();
		HttpCookie cookie = readCookie(response, REFRESH_TOKEN);
		String refresh = cookie.getValue();
		long expiration = jwtClaimsReader.readExpirationMillis(refresh);
		assertThat(cookie.getMaxAge()).isBetween((expiration - completed) / 1000, (expiration - started) / 1000);
		assertThat(cookie.getMaxAge()).isBetween(115L, 125L);
		assertThat(expiryOf(refreshKey())).isEqualTo(expiration);
		assertThat(refreshTokens.findById(user.getId())).get()
			.extracting(RefreshToken::getRefreshToken).isEqualTo(refresh);
	}

	private void assertBlackListExpiration(String token) {
		assertThat(expiryOf(blackListKey(token))).isEqualTo(jwtClaimsReader.readExpirationMillis(token));
		assertThat(blackList.existsById(token)).isTrue();
		assertThat(redis.opsForSet().isMember(BlackList.KEYSPACE, token)).isTrue();
	}

	private HttpCookie readCookie(MockHttpServletResponse response, String name) {
		return response.getHeaders("Set-Cookie").stream().flatMap(header -> HttpCookie.parse(header).stream())
			.filter(cookie -> cookie.getName().equals(name)).findFirst().orElseThrow();
	}

	private String signedToken(Long userId, String type, Instant expiresAt) {
		return Jwts.builder().claim("id", userId).claim("type", type).setExpiration(Date.from(expiresAt))
			.signWith(Keys.hmacShaKeyFor(SIGNING_KEY.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
			.compact();
	}

	private String refreshKey() {
		return RefreshToken.KEYSPACE + ":" + user.getId();
	}

	private String blackListKey(String id) {
		return BlackList.KEYSPACE + ":" + id;
	}

	private Long expiryOf(String key) {
		return redis.execute(READ_EXPIRATION, List.of(key));
	}
}
