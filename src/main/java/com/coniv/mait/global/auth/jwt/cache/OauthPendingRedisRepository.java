package com.coniv.mait.global.auth.jwt.cache;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;

@Repository
@RequiredArgsConstructor
public class OauthPendingRedisRepository {

	private static final String KEY_PREFIX = "$oauth_pending:";
	private static final long PENDING_EXPIRATION = 5 * 60;

	private final RedisTemplate<String, String> redisTemplate;
	private final ObjectMapper objectMapper;

	public void save(String key, OauthPendingPayload payload) {
		String json;
		try {
			json = objectMapper.writeValueAsString(payload);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Failed to serialize pending signup payload", e);
		}
		redisTemplate.opsForValue().set(generateKey(key), json, PENDING_EXPIRATION, TimeUnit.SECONDS);
	}

	public Optional<OauthPendingPayload> findByKey(String key) {
		String json = redisTemplate.opsForValue().get(generateKey(key));
		if (json == null) {
			return Optional.empty();
		}
		return Optional.of(parse(json));
	}

	public void deleteByKey(String key) {
		redisTemplate.delete(generateKey(key));
	}

	private OauthPendingPayload parse(String json) {
		OauthPendingPayload payload;
		try {
			payload = objectMapper.readValue(json, OauthPendingPayload.class);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Failed to parse pending signup payload", e);
		}

		// payload는 OAuth 성공 시 서버가 저장한 값이므로 비어 있으면 클라이언트가 아닌 서버 데이터 이상이다.
		if (payload == null || !StringUtils.hasText(payload.getProvider())
			|| !StringUtils.hasText(payload.getProviderId())) {
			throw new IllegalStateException("Pending signup payload is missing provider identity");
		}
		return payload;
	}

	private String generateKey(String key) {
		return KEY_PREFIX + key;
	}
}
