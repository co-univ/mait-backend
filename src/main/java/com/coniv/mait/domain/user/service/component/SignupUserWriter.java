package com.coniv.mait.domain.user.service.component;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.team.service.TeamService;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.LoginProvider;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.service.PolicyService;
import com.coniv.mait.global.exception.CommonExceptionCode;
import com.coniv.mait.global.exception.custom.IdempotencyException;
import com.coniv.mait.web.user.dto.PolicyCheckRequest;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class SignupUserWriter {

	private final UserEntityRepository userEntityRepository;
	private final UserNickNameGenerator userNickNameGenerator;
	private final TeamService teamService;
	private final PolicyService policyService;

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Long createOrFind(String requestHash, OauthPendingPayload payload, String nickname,
		List<PolicyCheckRequest> policyChecks) {
		if (payload == null || !StringUtils.hasText(payload.getProvider())
			|| !StringUtils.hasText(payload.getProviderId())) {
			throw new EntityNotFoundException("Signup identity not found");
		}

		LoginProvider provider = LoginProvider.findByProvider(payload.getProvider());
		String providerId = payload.getProviderId();
		UserEntity existingUser = userEntityRepository.findByProviderId(providerId).orElse(null);
		if (existingUser != null) {
			if (existingUser.getLoginProvider() != provider || !providerId.equals(existingUser.getProviderId())) {
				throw new EntityNotFoundException("Signup identity not found");
			}
			if (!requestHash.equals(existingUser.getSignupRequestHash())) {
				throw new IdempotencyException(CommonExceptionCode.ALREADY_REGISTERED);
			}
			return existingUser.getId();
		}

		UserEntity user = UserEntity.fromSignup(payload.getEmail(), payload.getName(), providerId, provider,
			requestHash);
		String code = userNickNameGenerator.generateNicknameCode(nickname);
		user.updateNickname(nickname, code);
		UserEntity saved = userEntityRepository.save(user);

		teamService.createPersonalWorkspace(saved);
		policyService.checkPolicies(saved.getId(), policyChecks);
		return saved.getId();
	}
}
