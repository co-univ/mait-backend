package com.coniv.mait.global.auth.jwt.repository;

import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import lombok.RequiredArgsConstructor;

@Repository
@RequiredArgsConstructor
public class RefreshTokenRotation {

	public enum Result {
		MISSING,
		MISMATCH,
		ROTATED
	}

	private static final DefaultRedisScript<String> ROTATE_SCRIPT = new DefaultRedisScript<>("""
		local current = redis.call('HGET', KEYS[1], 'refreshToken')
		if not current then
			return 'MISSING'
		end
		if current ~= ARGV[1] then
			return 'MISMATCH'
		end

		local time = redis.call('TIME')
		local nowMillis = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
		if tonumber(ARGV[3]) <= nowMillis then
			return redis.error_reply('Replacement refresh token has expired')
		end

		redis.call('HSET', KEYS[1], 'refreshToken', ARGV[2])
		redis.call('PEXPIREAT', KEYS[1], ARGV[3])
		return 'ROTATED'
		""", String.class);

	private final StringRedisTemplate redisTemplate;

	public Result rotate(Long userId, String currentToken, String replacementToken, long expirationMillis) {
		String key = "jwtToken:" + userId;
		String result = redisTemplate.execute(ROTATE_SCRIPT, List.of(key), currentToken, replacementToken,
			Long.toString(expirationMillis));
		return Result.valueOf(result);
	}
}
