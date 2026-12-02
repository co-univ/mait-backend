package com.coniv.mait.global.auth.jwt.cache;

import static org.assertj.core.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class OauthAccessCodeRedisRepositoryIntegrationTest {

	private static final String ACCESS_TOKEN = "test.access.token";

	@Autowired
	private OauthAccessCodeRedisRepository repository;

	@Autowired
	private StringRedisTemplate redis;

	private String code;
	private String redisKey;

	@BeforeEach
	void setUp() {
		code = UUID.randomUUID().toString();
		redisKey = "$oauth_access_code:" + code;
	}

	@AfterEach
	void tearDown() {
		redis.delete(redisKey);
	}

	@Test
	@DisplayName("저장된 OAuth 코드를 한 번만 소비한다")
	void consumeByCode_ReturnsTokenOnce() {
		// given
		repository.save(code, ACCESS_TOKEN);
		assertThat(redis.opsForValue().get(redisKey)).isEqualTo(ACCESS_TOKEN);
		assertThat(redis.getExpire(redisKey)).isBetween(25L, 30L);

		// when
		String accessToken = repository.consumeByCode(code);

		// then
		assertThat(accessToken).isEqualTo(ACCESS_TOKEN);
		assertThat(redis.hasKey(redisKey)).isFalse();
		assertThat(repository.consumeByCode(code)).isNull();
	}

	@Test
	@DisplayName("만료된 OAuth 코드에서 액세스 토큰을 반환하지 않는다")
	void consumeByCode_ExpiredCode_ReturnsNull() {
		// given
		repository.save(code, ACCESS_TOKEN);
		assertThat(redis.expireAt(redisKey, Instant.EPOCH)).isTrue();

		// when
		String accessToken = repository.consumeByCode(code);

		// then
		assertThat(accessToken).isNull();
	}
}
