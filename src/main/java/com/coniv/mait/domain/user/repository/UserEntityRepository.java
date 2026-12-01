package com.coniv.mait.domain.user.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.coniv.mait.domain.user.entity.UserEntity;

import jakarta.persistence.LockModeType;

public interface UserEntityRepository extends JpaRepository<UserEntity, Long> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from UserEntity u where u.id = :id")
	Optional<UserEntity> findByIdForUpdate(@Param("id") Long id);

	Optional<UserEntity> findByProviderId(String loginId);

	Optional<UserEntity> findByEmail(String email);

	List<UserEntity> findAllByEmail(String email);

	List<UserEntity> findAllByNickname(String nickname);
}
