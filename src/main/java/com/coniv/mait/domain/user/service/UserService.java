package com.coniv.mait.domain.user.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.exception.SignupException;
import com.coniv.mait.domain.user.exception.SignupExceptionCode;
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

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UserService {

	private final UserEntityRepository userEntityRepository;
	private final UserNickNameGenerator userNickNameGenerator;
	private final SignupUserWriter signupUserWriter;
	private final OauthPendingRedisRepository oauthPendingRedisRepository;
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

	@DistributedLock(key = "'oauth-signup:' + T(com.coniv.mait.global.util.HashUtil).sha256Hex(#signupToken)")
	public Token signup(String signupToken, String nickname, List<PolicyCheckRequest> policyChecks) {
		OauthPendingPayload payload = oauthPendingRedisRepository.findByKey(signupToken)
			.orElseThrow(() -> new EntityNotFoundException("Signup token not found or expired"));
		Long userId = signupUserWriter.createOrFind(payload, nickname, policyChecks);
		try {
			Token token = issueSignupToken(userId);
			oauthPendingRedisRepository.deleteByKey(signupToken);
			return token;
		} catch (RuntimeException exception) {
			throw new SignupException(SignupExceptionCode.AUTO_LOGIN_FAILED, exception);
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
