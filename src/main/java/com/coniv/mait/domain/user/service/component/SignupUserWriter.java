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
	public Long createOrFind(OauthPendingPayload payload, String nickname, List<PolicyCheckRequest> policyChecks) {
		LoginProvider provider = LoginProvider.findByProvider(payload.getProvider());
		String providerId = payload.getProviderId();
		UserEntity existingUser = userEntityRepository.findByProviderId(providerId).orElse(null);
		if (existingUser != null) {
			if (existingUser.getLoginProvider() != provider || !providerId.equals(existingUser.getProviderId())) {
				throw new SignupException(SignupExceptionCode.IDENTITY_CONFLICT);
			}
			// 같은 가입 토큰으로 온 재시도(커밋 후 토큰 발급 실패 등)는 이미 만든 회원으로 이어서 로그인시킨다.
			// 가입 토큰은 OAuth 인증을 통과해야만 발급되므로 소셜 로그인을 다시 하는 것과 결과가 같다.
			// 재시도 요청의 닉네임·약관 동의는 반영하지 않고 처음 커밋된 값을 유지한다.
			return existingUser.getId();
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
