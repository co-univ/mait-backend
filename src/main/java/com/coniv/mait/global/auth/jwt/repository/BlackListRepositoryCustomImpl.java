package com.coniv.mait.global.auth.jwt.repository;

import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import com.coniv.mait.global.auth.jwt.BlackList;
import com.coniv.mait.global.auth.jwt.JwtClaimsReader;
import com.coniv.mait.global.auth.jwt.constant.TokenType;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class BlackListRepositoryCustomImpl implements BlackListRepositoryCustom {

	private static final DefaultRedisScript<Long> SAVE_SCRIPT = new DefaultRedisScript<>("""
		redis.call('HSET', KEYS[1], '_class', ARGV[1], 'id', ARGV[2])
		redis.call('PEXPIREAT', KEYS[1], ARGV[3])
		redis.call('SADD', KEYS[2], ARGV[2])
		return 1
		""", Long.class);

	private final StringRedisTemplate redisTemplate;
	private final JwtClaimsReader jwtClaimsReader;

	@Override
	public boolean existsById(String id) {
		return Boolean.TRUE.equals(redisTemplate.opsForSet().isMember(BlackList.KEYSPACE, id))
			&& jwtClaimsReader.readExpirationMillisIfValid(id).isPresent();
	}

	@Override
	public void revokeIfValid(Long userId, String token, TokenType type) {
		jwtClaimsReader.readOwnedExpirationMillis(token, userId, type).ifPresent(expirationMillis ->
			redisTemplate.execute(SAVE_SCRIPT, List.of(BlackList.KEYSPACE + ":" + token, BlackList.KEYSPACE),
				BlackList.class.getName(), token, Long.toString(expirationMillis)));
	}
}
