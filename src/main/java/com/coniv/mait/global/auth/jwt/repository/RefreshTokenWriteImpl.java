package com.coniv.mait.global.auth.jwt.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.security.authentication.BadCredentialsException;

import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.constant.TokenType;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RefreshTokenWriteImpl implements RefreshTokenWrite {

	private static final DefaultRedisScript<Long> SAVE_SCRIPT = new DefaultRedisScript<>("""
		local time = redis.call('TIME')
		local nowMillis = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
		if tonumber(ARGV[4]) <= nowMillis then
			return 0
		end

		redis.call('HSET', KEYS[1], '_class', ARGV[1], 'id', ARGV[2], 'refreshToken', ARGV[3])
		redis.call('PEXPIREAT', KEYS[1], ARGV[4])
		redis.call('SADD', KEYS[2], ARGV[2])
		return 1
		""", Long.class);

	private final StringRedisTemplate redisTemplate;
	private final JwtTokenProvider jwtTokenProvider;

	@Override
	public <S extends RefreshToken> S save(S token) {
		long expirationMillis = jwtTokenProvider
			.getExpirationMillisIfValid(token.getRefreshToken(), token.getId(), TokenType.REFRESH)
			.orElseThrow(() -> new BadCredentialsException("Refresh token is invalid or expired"));
		String id = token.getId().toString();
		List<String> keys = List.of(RefreshToken.KEYSPACE + ":" + id, RefreshToken.KEYSPACE);
		Long saved = redisTemplate.execute(SAVE_SCRIPT, keys,
			RefreshToken.class.getName(), id, token.getRefreshToken(), Long.toString(expirationMillis));
		if (!Long.valueOf(1).equals(saved)) {
			throw new BadCredentialsException("Refresh token is expired");
		}
		return token;
	}

	@Override
	public <S extends RefreshToken> Iterable<S> saveAll(Iterable<S> tokens) {
		List<S> saved = new ArrayList<>();
		tokens.forEach(token -> saved.add(save(token)));
		return saved;
	}
}
