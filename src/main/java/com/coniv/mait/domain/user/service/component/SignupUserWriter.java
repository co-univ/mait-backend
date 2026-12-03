package com.coniv.mait.domain.user.service.component;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.team.service.TeamService;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.LoginProvider;
import com.coniv.mait.domain.user.exception.SignupException;
import com.coniv.mait.domain.user.exception.SignupExceptionCode;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.service.PolicyService;
import com.coniv.mait.web.user.dto.PolicyCheckRequest;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class SignupUserWriter {

	private final UserEntityRepository userEntityRepository;
	private final UserNickNameGenerator userNickNameGenerator;
	private final TeamService teamService;
	private final PolicyService policyService;

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Long create(OauthPendingPayload payload, String nickname, List<PolicyCheckRequest> policyChecks) {
		LoginProvider provider = LoginProvider.findByProvider(payload.getProvider());
		String providerId = payload.getProviderId();
		UserEntity existingUser = userEntityRepository.findByProviderId(providerId).orElse(null);
		if (existingUser != null) {
			if (existingUser.getLoginProvider() != provider || !providerId.equals(existingUser.getProviderId())) {
				throw new SignupException(SignupExceptionCode.IDENTITY_CONFLICT);
			}
			throw new SignupException(SignupExceptionCode.ALREADY_REGISTERED);
		}

		UserEntity user = UserEntity.socialLoginUser(payload.getEmail(), payload.getName(), providerId, provider);
		String code = userNickNameGenerator.generateNicknameCode(nickname);
		user.updateNickname(nickname, code);
		UserEntity saved = userEntityRepository.save(user);

		teamService.createPersonalWorkspace(saved);
		policyService.checkPolicies(saved.getId(), policyChecks);
		return saved.getId();
	}
}
