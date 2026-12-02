package com.coniv.mait.global.auth.jwt.repository;

import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import com.coniv.mait.global.auth.jwt.RefreshToken;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class RefreshTokenRepositoryCustomImpl implements RefreshTokenRepositoryCustom {

	private static final String KEY_PREFIX = RefreshToken.KEYSPACE + ":";

	private static final DefaultRedisScript<Long> ROTATE_SCRIPT = new DefaultRedisScript<>("""
		if redis.call('HGET', KEYS[1], 'refreshToken') ~= ARGV[1] then
			return 0
		end

		local time = redis.call('TIME')
		local nowMillis = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
		if tonumber(ARGV[3]) <= nowMillis then
			return redis.error_reply('Replacement refresh token has expired')
		end

		redis.call('HSET', KEYS[1], 'refreshToken', ARGV[2])
		redis.call('PEXPIREAT', KEYS[1], ARGV[3])
		return 1
		""", Long.class);

	private final StringRedisTemplate redisTemplate;

	@Override
	public boolean rotate(Long userId, String currentToken, String replacementToken, long expirationMillis) {
		return Long.valueOf(1).equals(redisTemplate.execute(ROTATE_SCRIPT, List.of(generateKey(userId)),
			currentToken, replacementToken, Long.toString(expirationMillis)));
	}

	private String generateKey(Long userId) {
		return KEY_PREFIX + userId;
	}
}
