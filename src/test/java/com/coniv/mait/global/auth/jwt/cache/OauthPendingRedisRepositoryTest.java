package com.coniv.mait.global.auth.jwt.cache;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class OauthPendingRedisRepositoryTest {

	private static final String KEY = "signup-key";
	private static final String REDIS_KEY = "$oauth_pending:" + KEY;

	@Mock
	private RedisTemplate<String, String> redisTemplate;

	@Mock
	private ValueOperations<String, String> valueOperations;

	private final ObjectMapper objectMapper = new ObjectMapper();

	private OauthPendingRedisRepository repository;

	@BeforeEach
	void setUp() {
		repository = new OauthPendingRedisRepository(redisTemplate, objectMapper);
		given(redisTemplate.opsForValue()).willReturn(valueOperations);
	}

	@Test
	@DisplayName("가입 대기 정보를 JSON으로 저장하고 같은 값으로 읽는다")
	void saveAndFind_RoundTrip() throws Exception {
		// given
		OauthPendingPayload payload = OauthPendingPayload.builder()
			.provider("GOOGLE").providerId("google_123").email("new@example.com").name("신규").build();
		String json = objectMapper.writeValueAsString(payload);
		given(valueOperations.get(REDIS_KEY)).willReturn(json);

		// when
		repository.save(KEY, payload);

		// then
		then(valueOperations).should().set(REDIS_KEY, json, 5 * 60, TimeUnit.SECONDS);
		assertThat(repository.findByKey(KEY)).get()
			.usingRecursiveComparison().isEqualTo(payload);
	}

	@Test
	@DisplayName("만료되어 값이 없으면 빈 결과를 반환한다")
	void findByKey_Missing_ReturnsEmpty() {
		// given
		given(valueOperations.get(REDIS_KEY)).willReturn(null);

		// when & then
		assertThat(repository.findByKey(KEY)).isEmpty();
	}

	@Test
	@DisplayName("저장된 정보에 소셜 식별자가 없으면 서버 데이터 이상으로 예외를 던진다")
	void findByKey_MissingIdentity_ThrowsIllegalState() {
		// given
		given(valueOperations.get(REDIS_KEY)).willReturn("{\"provider\":\"GOOGLE\"}");

		// when & then
		assertThatThrownBy(() -> repository.findByKey(KEY))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("missing provider identity");
	}

	@Test
	@DisplayName("저장된 정보가 JSON 형식이 아니면 서버 데이터 이상으로 예외를 던진다")
	void findByKey_MalformedJson_ThrowsIllegalState() {
		// given
		given(valueOperations.get(REDIS_KEY)).willReturn("not-json");

		// when & then
		assertThatThrownBy(() -> repository.findByKey(KEY))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("Failed to parse");
	}
}
