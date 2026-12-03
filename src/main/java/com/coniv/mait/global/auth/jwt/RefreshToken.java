package com.coniv.mait.global.auth.jwt;

import org.springframework.data.annotation.Id;
import org.springframework.data.redis.core.RedisHash;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@RedisHash(RefreshToken.KEYSPACE)
public class RefreshToken {

	public static final String KEYSPACE = "jwtToken";

	@Id
	private Long id;

	private String refreshToken;
}
