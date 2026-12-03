package com.coniv.mait.global.auth.jwt.repository;

import com.coniv.mait.global.auth.jwt.RefreshToken;

public interface RefreshTokenRepositoryCustom {

	void saveUntilExpiration(RefreshToken token);

	boolean rotate(Long userId, String currentToken, String replacementToken, long expirationMillis);
}
