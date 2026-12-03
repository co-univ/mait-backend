package com.coniv.mait.domain.user.service.component;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.coniv.mait.domain.auth.dto.OauthPendingPayload;
import com.coniv.mait.domain.team.service.TeamService;
import com.coniv.mait.domain.user.component.UserNickNameGenerator;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.enums.LoginProvider;
import com.coniv.mait.domain.user.exception.SignupException;
import com.coniv.mait.domain.user.exception.SignupExceptionCode;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.service.PolicyService;

@ExtendWith(MockitoExtension.class)
class SignupUserWriterTest {

	@InjectMocks
	private SignupUserWriter signupUserWriter;

	@Mock
	private UserEntityRepository userEntityRepository;

	@Mock
	private UserNickNameGenerator userNickNameGenerator;

	@Mock
	private TeamService teamService;

	@Mock
	private PolicyService policyService;

	@Test
	@DisplayName("조회된 기존 계정의 소셜 식별자가 정확히 일치하지 않으면 가입 충돌로 거절한다")
	void createOrFind_IdentityMismatch_ThrowsConflict() {
		// given
		OauthPendingPayload payload = OauthPendingPayload.builder()
			.provider("google").providerId("google_ABC").email("new@example.com").name("신규").build();
		UserEntity existing = UserEntity.socialLoginUser("old@example.com", "기존", "google_abc", LoginProvider.GOOGLE);
		given(userEntityRepository.findByProviderId("google_ABC")).willReturn(Optional.of(existing));

		// when & then
		assertThatThrownBy(() -> signupUserWriter.createOrFind(payload, "닉네임", List.of()))
			.isInstanceOf(SignupException.class)
			.extracting(exception -> ((SignupException)exception).getExceptionCode())
			.isEqualTo(SignupExceptionCode.IDENTITY_CONFLICT);

		then(userEntityRepository).should(never()).save(any());
		then(teamService).shouldHaveNoInteractions();
		then(policyService).shouldHaveNoInteractions();
	}
}
