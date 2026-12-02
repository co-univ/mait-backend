package com.coniv.mait.global.auth.jwt.repository;

public interface RefreshTokenRepositoryCustom {

	boolean rotate(Long userId, String currentToken, String replacementToken, long expirationMillis);
}
