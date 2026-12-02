package com.coniv.mait.global.auth.jwt.repository;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.coniv.mait.global.auth.jwt.RefreshToken;

@Repository
public interface RefreshTokenRepository extends RefreshTokenWrite, RefreshTokenRepositoryCustom,
	CrudRepository<RefreshToken, Long> {

	@Override
	<S extends RefreshToken> S save(S token);

	@Override
	<S extends RefreshToken> Iterable<S> saveAll(Iterable<S> tokens);
}
