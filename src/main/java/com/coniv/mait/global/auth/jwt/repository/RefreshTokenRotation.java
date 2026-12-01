package com.coniv.mait.global.auth.jwt.repository;

public interface RefreshTokenRotation {

	Result rotate(Long userId, String currentToken, String replacementToken, long expirationMillis);

	enum Result {
		MISSING,
		MISMATCH,
		ROTATED
	}
}
