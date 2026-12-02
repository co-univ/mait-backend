package com.coniv.mait.global.auth.jwt.repository;

import com.coniv.mait.global.auth.jwt.RefreshToken;

interface RefreshTokenWrite {

	<S extends RefreshToken> S save(S token);

	<S extends RefreshToken> Iterable<S> saveAll(Iterable<S> tokens);
}
