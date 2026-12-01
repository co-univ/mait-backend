package com.coniv.mait.domain.user.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.service.component.SignupUserWriter;
import com.coniv.mait.domain.user.service.dto.UserDto;
import com.coniv.mait.domain.user.util.RandomNicknameUtil;
import com.coniv.mait.global.auth.jwt.JwtTokenProvider;
import com.coniv.mait.global.auth.jwt.RefreshToken;
import com.coniv.mait.global.auth.jwt.Token;
import com.coniv.mait.global.auth.jwt.cache.OauthPendingRedisRepository;
import com.coniv.mait.global.auth.jwt.repository.RefreshTokenRepository;
import com.coniv.mait.global.lock.DistributedLock;
import com.coniv.mait.web.user.dto.PolicyCheckRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UserService {

	private final UserEntityRepository userEntityRepository;
	private final UserNickNameGenerator userNickNameGenerator;
	private final SignupUserWriter signupUserWriter;
	private final OauthPendingRedisRepository oauthPendingRedisRepository;
	private final ObjectMapper objectMapper;
	private final JwtTokenProvider jwtTokenProvider;
	private final RefreshTokenRepository refreshTokenRepository;

	public UserDto getUserInfo(final Long userId) {
		UserEntity user = userEntityRepository.findById(userId)
			.orElseThrow(() -> new EntityNotFoundException("User not found with id: " + userId));
		return UserDto.from(user);
	}

	@Transactional
	public UserDto updateUserNickname(final Long userId, final String newNickname) {
		UserEntity user = userEntityRepository.findById(userId)
			.orElseThrow(() -> new EntityNotFoundException("User not found with id: " + userId));

		String code = userNickNameGenerator.generateNicknameCode(newNickname);
		user.updateNickname(newNickname, code);

		return UserDto.from(user);
	}

	public String getRandomNickname() {
		return RandomNicknameUtil.generateRandomNickname();
	}

	@DistributedLock(key = "T(com.coniv.mait.domain.user.service.UserService).signupLockKey(#signupToken)")
	public Token signup(String signupToken, String nickname, List<PolicyCheckRequest> policyChecks) {
		OauthPendingPayload payload = readPendingSignup(signupToken);
		Long userId = signupUserWriter.createOrFind(payload, nickname, policyChecks);
		Token token = issueSignupToken(userId);
		oauthPendingRedisRepository.deleteByKey(signupToken);
		return token;
	}

	public static String signupLockKey(String signupToken) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(signupToken.getBytes(StandardCharsets.UTF_8));
			return "oauth-signup:" + HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is unavailable", e);
		}
	}

	private OauthPendingPayload readPendingSignup(String signupToken) {
		String value = oauthPendingRedisRepository.findByKey(signupToken);
		if (value == null) {
			throw new EntityNotFoundException("Signup token not found or expired");
		}

		try {
			return objectMapper.readValue(value, OauthPendingPayload.class);
		} catch (JsonProcessingException e) {
			throw new RuntimeException("Failed to parse pending signup payload", e);
		}
	}

	private Token issueSignupToken(Long userId) {
		Token token = jwtTokenProvider.createToken(userId);
		RefreshToken refreshToken = new RefreshToken(userId, token.refreshToken());
		refreshTokenRepository.save(refreshToken);
		return token;
	}

	@Transactional(readOnly = true)
	public List<UserDto> findUserByEmail(String email) {
		return userEntityRepository.findAllByEmail(email).stream()
			.map(UserDto::from)
			.toList();
	}
}
