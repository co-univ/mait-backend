package com.coniv.mait.global.auth.jwt.repository;

import java.util.Optional;

import org.springframework.data.repository.Repository;

import com.coniv.mait.global.auth.jwt.BlackList;

public interface BlackListRepository extends BlackListRepositoryCustom,
	Repository<BlackList, String> {

	Optional<BlackList> findById(String id);

	void deleteById(String id);
}
