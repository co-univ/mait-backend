package com.coniv.mait.global.auth.jwt;

import org.springframework.data.annotation.Id;
import org.springframework.data.redis.core.RedisHash;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@RedisHash(BlackList.KEYSPACE)
public class BlackList {

	public static final String KEYSPACE = "blackList";

	@Id
	private String id;
}

