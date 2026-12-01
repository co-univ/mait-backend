package com.coniv.mait.global.auth.jwt.cache;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class OauthAccessCodeRedisRepositoryTest {

	@InjectMocks
	private OauthAccessCodeRedisRepository repository;

	@Mock
	private RedisTemplate<String, String> redisTemplate;

	@Mock
	private ValueOperations<String, String> valueOperations;

	@Test
	@DisplayName("OAuth 코드 소비는 Redis 조회와 삭제를 한 번의 명령으로 수행한다")
	void consumeByCode_UsesSingleAtomicOperation() {
		// given
		String code = "valid-code";
		String redisKey = "$oauth_access_code:" + code;
		String accessToken = "test.access.token";
		given(redisTemplate.opsForValue()).willReturn(valueOperations);
		given(valueOperations.getAndDelete(redisKey)).willReturn(accessToken);

		// when
		String result = repository.consumeByCode(code);

		// then
		assertThat(result).isEqualTo(accessToken);
		then(redisTemplate).should().opsForValue();
		then(valueOperations).should().getAndDelete(redisKey);
		then(redisTemplate).shouldHaveNoMoreInteractions();
		then(valueOperations).shouldHaveNoMoreInteractions();
	}
}
