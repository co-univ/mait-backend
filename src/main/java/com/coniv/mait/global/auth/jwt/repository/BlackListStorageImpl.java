package com.coniv.mait.global.auth.jwt.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import com.coniv.mait.global.auth.jwt.BlackList;
import com.coniv.mait.global.auth.jwt.JwtClaimsReader;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class BlackListStorageImpl implements BlackListStorage {

	private static final DefaultRedisScript<Long> SAVE_SCRIPT = new DefaultRedisScript<>("""
		redis.call('HSET', KEYS[1], '_class', ARGV[1], 'id', ARGV[2])
		redis.call('PEXPIREAT', KEYS[1], ARGV[3])
		return 1
		""", Long.class);

	private final StringRedisTemplate redisTemplate;
	private final JwtClaimsReader jwtClaimsReader;

	@Override
	public boolean existsById(String id) {
		if (Boolean.TRUE.equals(redisTemplate.hasKey(key(id)))) {
			return true;
		}
		// 이전 버전에서 차단한 토큰은 해시가 먼저 만료되어도 JWT가 만료될 때까지 차단한다.
		return Boolean.TRUE.equals(redisTemplate.opsForSet().isMember(BlackList.KEYSPACE, id))
			&& jwtClaimsReader.readExpirationMillisIfValid(id).isPresent();
	}

	@Override
	public <S extends BlackList> S save(S entry) {
		jwtClaimsReader.readExpirationMillisIfValid(entry.getId()).ifPresent(expirationMillis ->
			redisTemplate.execute(SAVE_SCRIPT, List.of(key(entry.getId())),
				BlackList.class.getName(), entry.getId(), Long.toString(expirationMillis)));
		return entry;
	}

	@Override
	public <S extends BlackList> Iterable<S> saveAll(Iterable<S> entries) {
		List<S> saved = new ArrayList<>();
		entries.forEach(entry -> saved.add(save(entry)));
		return saved;
	}

	private String key(String id) {
		return BlackList.KEYSPACE + ":" + id;
	}
}
