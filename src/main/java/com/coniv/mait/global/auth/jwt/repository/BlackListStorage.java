package com.coniv.mait.global.auth.jwt.repository;

import com.coniv.mait.global.auth.jwt.BlackList;

interface BlackListStorage {

	boolean existsById(String id);

	<S extends BlackList> S save(S entry);

	<S extends BlackList> Iterable<S> saveAll(Iterable<S> entries);
}
