package com.coniv.mait.global.auth.jwt.repository;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.coniv.mait.global.auth.jwt.BlackList;

@Repository
public interface BlackListRepository extends BlackListStorage, CrudRepository<BlackList, String> {

	@Override
	boolean existsById(String id);

	@Override
	<S extends BlackList> S save(S entry);

	@Override
	<S extends BlackList> Iterable<S> saveAll(Iterable<S> entries);
}
