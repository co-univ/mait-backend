package com.coniv.mait.global.auth.jwt.repository;

import java.util.ArrayList;
import java.util.List;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.coniv.mait.global.auth.jwt.RefreshToken;

@Repository
public interface RefreshTokenRepository extends RefreshTokenRepositoryCustom,
	CrudRepository<RefreshToken, Long> {

	@Override
	default <S extends RefreshToken> S save(S token) {
		saveUntilExpiration(token);
		return token;
	}

	@Override
	default <S extends RefreshToken> Iterable<S> saveAll(Iterable<S> tokens) {
		List<S> saved = new ArrayList<>();
		tokens.forEach(token -> saved.add(save(token)));
		return saved;
	}
}
