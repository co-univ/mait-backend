package com.coniv.mait.global.auth.jwt.repository;

import com.coniv.mait.global.auth.jwt.constant.TokenType;

public interface BlackListRepositoryCustom {

	boolean existsById(String id);

	void revokeIfValid(Long userId, String token, TokenType type);
}
