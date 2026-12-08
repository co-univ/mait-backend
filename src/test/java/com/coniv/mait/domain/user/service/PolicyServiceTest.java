package com.coniv.mait.domain.user.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.coniv.mait.domain.user.entity.PolicyEntity;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.entity.UserPolicyCheckHistory;
import com.coniv.mait.domain.user.enums.PolicyCategory;
import com.coniv.mait.domain.user.enums.PolicyTiming;
import com.coniv.mait.domain.user.enums.PolicyType;
import com.coniv.mait.domain.user.repository.PolicyEntityRepository;
import com.coniv.mait.domain.user.repository.UserEntityRepository;
import com.coniv.mait.domain.user.repository.UserPolicyCheckHistoryRepository;
import com.coniv.mait.domain.user.service.component.PolicyReader;
import com.coniv.mait.domain.user.service.dto.PolicyDto;
import com.coniv.mait.global.exception.custom.PolicyException;
import com.coniv.mait.web.user.dto.PolicyCheckRequest;

import jakarta.persistence.EntityNotFoundException;

@ExtendWith(MockitoExtension.class)
class PolicyServiceTest {

	@Mock
	private PolicyEntityRepository policyRepository;

	@Mock
	private UserPolicyCheckHistoryRepository userPolicyCheckHistoryRepository;

	@Mock
	private UserEntityRepository userRepository;

	@Mock
	private PolicyReader policyReader;

	@Captor
	private ArgumentCaptor<List<UserPolicyCheckHistory>> historiesCaptor;

	@InjectMocks
	private PolicyService policyService;

	@Test
	@DisplayName("타이밍별 최신 정책 목록 조회 - 성공")
	void findLatestPolicies_Success() {
		// given
		PolicyTiming timing = PolicyTiming.SIGN_UP;

		PolicyEntity policy1V1 = PolicyEntity.builder()
			.policyType(PolicyType.ESSENTIAL)
			.category(PolicyCategory.TERMS_OF_SERVICE)
			.timing(PolicyTiming.SIGN_UP)
			.title("서비스 이용약관")
			.code("TERMS_SERVICE")
			.version(1)
			.content("서비스 이용약관 내용...")
			.build();

		PolicyEntity policy1V2 = PolicyEntity.builder()
			.policyType(PolicyType.ESSENTIAL)
			.category(PolicyCategory.TERMS_OF_SERVICE)
			.timing(PolicyTiming.SIGN_UP)
			.title("서비스 이용약관")
			.code("TERMS_SERVICE")
			.version(2)
			.content("서비스 이용약관 내용 v2...")
			.build();

		PolicyEntity policy2V1 = PolicyEntity.builder()
			.policyType(PolicyType.ESSENTIAL)
			.category(PolicyCategory.PERSONAL_INFORMATION)
			.timing(PolicyTiming.SIGN_UP)
			.title("개인정보 처리방침")
			.code("PRIVACY_POLICY")
			.version(1)
			.content("개인정보 처리방침 내용...")
			.build();

		when(policyReader.findLatestPolicies(timing))
			.thenReturn(List.of(PolicyDto.from(policy1V2), PolicyDto.from(policy2V1)));

		// when
		List<PolicyDto> result = policyService.findLatestPolicies(timing);

		// then
		assertThat(result).hasSize(2); // TERMS_SERVICE v2, PRIVACY_POLICY v1
		verify(policyReader).findLatestPolicies(timing);
	}

	@Test
	@DisplayName("타이밍별 최신 정책 목록 조회 - 정책이 없는 경우 빈 리스트 반환")
	void findLatestPolicies_EmptyList() {
		// given
		PolicyTiming timing = PolicyTiming.SIGN_UP;
		when(policyReader.findLatestPolicies(timing)).thenReturn(List.of());

		// when
		List<PolicyDto> result = policyService.findLatestPolicies(timing);

		// then
		assertThat(result).isEmpty();
		verify(policyReader).findLatestPolicies(timing);
	}

	@Test
	@DisplayName("미확인 정책 목록 조회 - 사용자가 확인하지 않은 정책만 반환")
	void findUnConfirmedPolicies_Success() {
		// given
		Long userId = 1L;
		PolicyTiming timing = PolicyTiming.SIGN_UP;

		PolicyEntity policy1 = mock(PolicyEntity.class);
		when(policy1.getId()).thenReturn(1L);

		PolicyEntity policy2 = PolicyEntity.builder()
			.policyType(PolicyType.ESSENTIAL)
			.category(PolicyCategory.PERSONAL_INFORMATION)
			.timing(PolicyTiming.SIGN_UP)
			.title("개인정보 처리방침")
			.code("PRIVACY_POLICY")
			.version(1)
			.content("개인정보 처리방침 내용...")
			.build();

		PolicyEntity policy3 = PolicyEntity.builder()
			.policyType(PolicyType.OPTIONAL)
			.category(PolicyCategory.MARKETING)
			.timing(PolicyTiming.SIGN_UP)
			.title("마케팅 수신 동의")
			.code("MARKETING_AGREE")
			.version(1)
			.content("마케팅 수신 동의 내용...")
			.build();

		when(policyReader.findLatestPolicies(timing))
			.thenReturn(List.of(
				PolicyDto.builder()
					.policyId(1L)
					.title("서비스 이용약관")
					.content("서비스 이용약관 내용...")
					.version(1)
					.policyType(PolicyType.ESSENTIAL)
					.timing(PolicyTiming.SIGN_UP)
					.category(PolicyCategory.TERMS_OF_SERVICE)
					.build(),
				PolicyDto.from(policy2),
				PolicyDto.from(policy3)
			));

		UserPolicyCheckHistory history = UserPolicyCheckHistory.of(
			true, mock(UserEntity.class), policy1, LocalDateTime.now());

		when(userPolicyCheckHistoryRepository.findAllByUserId(userId))
			.thenReturn(List.of(history));

		// when
		List<PolicyDto> result = policyService.findUnConfirmedPolicies(userId, timing);

		// then
		assertThat(result).hasSize(2); // policy2, policy3
		verify(policyReader).findLatestPolicies(timing);
		verify(userPolicyCheckHistoryRepository).findAllByUserId(userId);
	}

	@Test
	@DisplayName("미확인 정책 목록 조회 - 모든 정책을 확인한 경우 빈 리스트 반환")
	void findUnConfirmedPolicies_AllConfirmed() {
		// given
		Long userId = 1L;
		PolicyTiming timing = PolicyTiming.SIGN_UP;

		PolicyEntity policy1 = mock(PolicyEntity.class);
		when(policy1.getId()).thenReturn(1L);

		when(policyReader.findLatestPolicies(timing))
			.thenReturn(List.of(
				PolicyDto.builder()
					.policyId(1L)
					.title("서비스 이용약관")
					.content("서비스 이용약관 내용...")
					.version(1)
					.policyType(PolicyType.ESSENTIAL)
					.timing(PolicyTiming.SIGN_UP)
					.category(PolicyCategory.TERMS_OF_SERVICE)
					.build()
			));

		UserPolicyCheckHistory history = UserPolicyCheckHistory.of(
			true, mock(UserEntity.class), policy1, LocalDateTime.now());

		when(userPolicyCheckHistoryRepository.findAllByUserId(userId))
			.thenReturn(List.of(history));

		// when
		List<PolicyDto> result = policyService.findUnConfirmedPolicies(userId, timing);

		// then
		assertThat(result).isEmpty();
		verify(policyReader).findLatestPolicies(timing);
		verify(userPolicyCheckHistoryRepository).findAllByUserId(userId);
	}

	@Test
	@DisplayName("정책 체크 - 최신 필수 정책 동의와 선택 정책 미동의 저장")
	void checkPolicies_Success() {
		// given
		Long userId = 1L;
		PolicyEntity essential = essentialPolicy(1L, 2);
		PolicyEntity optional = optionalPolicy(2L);

		List<PolicyCheckRequest> policyChecks = List.of(
			new PolicyCheckRequest(essential.getId(), true),
			new PolicyCheckRequest(optional.getId(), false)
		);

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(mock(UserEntity.class)));
		when(policyRepository.findAllById(any())).thenReturn(List.of(essential, optional));
		when(policyReader.findLatestPolicies(PolicyTiming.SIGN_UP))
			.thenReturn(List.of(PolicyDto.from(essential), PolicyDto.from(optional)));

		// when
		LocalDateTime result = policyService.checkPolicies(userId, policyChecks);

		// then
		verify(userPolicyCheckHistoryRepository).saveAll(historiesCaptor.capture());
		assertThat(historiesCaptor.getValue())
			.extracting(history -> history.getPolicy().getId(), UserPolicyCheckHistory::getIsChecked,
				UserPolicyCheckHistory::getCheckTime)
			.containsExactlyInAnyOrder(tuple(essential.getId(), true, result), tuple(optional.getId(), false, result));
	}

	@Test
	@DisplayName("정책 체크 - 기존 동의 이력과 관계없이 필수 정책 미동의 거부")
	void checkPolicies_RejectEssential_ThrowsException() {
		// given
		Long userId = 1L;
		UserEntity user = mock(UserEntity.class);
		PolicyEntity essential = essentialPolicy(1L, 2);
		UserPolicyCheckHistory history = UserPolicyCheckHistory.of(true, user, essential, LocalDateTime.now());
		List<PolicyCheckRequest> policyChecks = List.of(new PolicyCheckRequest(essential.getId(), false));

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
		when(policyRepository.findAllById(any())).thenReturn(List.of(essential));
		when(policyReader.findLatestPolicies(PolicyTiming.SIGN_UP)).thenReturn(List.of(PolicyDto.from(essential)));
		when(userPolicyCheckHistoryRepository.findAllByUserId(userId)).thenReturn(List.of(history));

		// when & then
		assertThatThrownBy(() -> policyService.checkPolicies(userId, policyChecks))
			.isInstanceOf(PolicyException.class)
			.hasMessageContaining(essential.getTitle());
		assertThat(history.getIsChecked()).isTrue();
		verify(userPolicyCheckHistoryRepository, never()).saveAll(anyList());
	}

	@Test
	@DisplayName("정책 체크 - 최신 필수 정책을 누락하면 거부")
	void checkPolicies_MissingEssential_ThrowsException() {
		// given
		Long userId = 1L;
		PolicyEntity essential = essentialPolicy(1L, 2);
		PolicyEntity optional = optionalPolicy(2L);
		List<PolicyCheckRequest> policyChecks = List.of(new PolicyCheckRequest(optional.getId(), false));

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(mock(UserEntity.class)));
		when(policyRepository.findAllById(any())).thenReturn(List.of(optional));
		when(policyReader.findLatestPolicies(PolicyTiming.SIGN_UP)).thenReturn(List.of(PolicyDto.from(essential)));

		// when & then
		assertThatThrownBy(() -> policyService.checkPolicies(userId, policyChecks))
			.isInstanceOf(PolicyException.class)
			.hasMessageContaining(essential.getTitle());
		verify(userPolicyCheckHistoryRepository, never()).saveAll(anyList());
	}

	@Test
	@DisplayName("정책 체크 - 이전 버전의 요청과 동의 이력으로 최신 필수 정책을 대체할 수 없음")
	void checkPolicies_StaleEssential_ThrowsException() {
		// given
		Long userId = 1L;
		UserEntity user = mock(UserEntity.class);
		PolicyEntity stale = essentialPolicy(1L, 1);
		PolicyEntity latest = essentialPolicy(2L, 2);
		UserPolicyCheckHistory history = UserPolicyCheckHistory.of(true, user, stale, LocalDateTime.now());
		List<PolicyCheckRequest> policyChecks = List.of(new PolicyCheckRequest(stale.getId(), true));

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
		when(policyRepository.findAllById(any())).thenReturn(List.of(stale));
		when(policyReader.findLatestPolicies(PolicyTiming.SIGN_UP)).thenReturn(List.of(PolicyDto.from(latest)));
		when(userPolicyCheckHistoryRepository.findAllByUserId(userId)).thenReturn(List.of(history));

		// when & then
		assertThatThrownBy(() -> policyService.checkPolicies(userId, policyChecks))
			.isInstanceOf(PolicyException.class)
			.hasMessageContaining(latest.getTitle());
		verify(userPolicyCheckHistoryRepository, never()).saveAll(anyList());
	}

	@Test
	@DisplayName("정책 체크 - 최신 필수 정책의 저장된 미동의로는 요건을 충족할 수 없음")
	void checkPolicies_PreviouslyRejectedEssential_ThrowsException() {
		// given
		Long userId = 1L;
		UserEntity user = mock(UserEntity.class);
		PolicyEntity essential = essentialPolicy(1L, 2);
		PolicyEntity optional = optionalPolicy(2L);
		UserPolicyCheckHistory history = UserPolicyCheckHistory.of(false, user, essential, LocalDateTime.now());
		List<PolicyCheckRequest> policyChecks = List.of(new PolicyCheckRequest(optional.getId(), false));

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
		when(policyRepository.findAllById(any())).thenReturn(List.of(optional));
		when(policyReader.findLatestPolicies(PolicyTiming.SIGN_UP)).thenReturn(List.of(PolicyDto.from(essential)));
		when(userPolicyCheckHistoryRepository.findAllByUserId(userId)).thenReturn(List.of(history));

		// when & then
		assertThatThrownBy(() -> policyService.checkPolicies(userId, policyChecks))
			.isInstanceOf(PolicyException.class)
			.hasMessageContaining(essential.getTitle());
		verify(userPolicyCheckHistoryRepository, never()).saveAll(anyList());
	}

	@ParameterizedTest
	@MethodSource("malformedPolicyChecks")
	@DisplayName("정책 체크 - 누락되거나 중복된 요청 항목 거부")
	void checkPolicies_MalformedChecks_ThrowsException(List<PolicyCheckRequest> policyChecks, String message) {
		// when & then
		assertThatThrownBy(() -> policyService.checkPolicies(1L, policyChecks))
			.isInstanceOf(PolicyException.class)
			.hasMessageContaining(message);

		verifyNoInteractions(userRepository, policyRepository, userPolicyCheckHistoryRepository);
	}

	@Test
	@DisplayName("정책 체크 - 존재하지 않는 사용자")
	void checkPolicies_UserNotFound() {
		// given
		Long userId = 999L;
		List<PolicyCheckRequest> policyChecks = List.of(
			new PolicyCheckRequest(1L, true)
		);

		when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.empty());

		// when & then
		assertThatThrownBy(() -> policyService.checkPolicies(userId, policyChecks))
			.isInstanceOf(EntityNotFoundException.class)
			.hasMessageContaining("User not found");

		verifyNoInteractions(policyRepository);
	}

	private static Stream<Arguments> malformedPolicyChecks() {
		return Stream.of(
			Arguments.of(null, "정책 목록은 필수입니다"),
			Arguments.of(Collections.singletonList(null), "정책 ID와 동의 여부는 필수입니다"),
			Arguments.of(List.of(new PolicyCheckRequest(null, true)), "정책 ID와 동의 여부는 필수입니다"),
			Arguments.of(List.of(new PolicyCheckRequest(1L, null)), "정책 ID와 동의 여부는 필수입니다"),
			Arguments.of(List.of(new PolicyCheckRequest(1L, true), new PolicyCheckRequest(1L, false)), "중복된 정책 ID")
		);
	}

	private PolicyEntity essentialPolicy(Long id, int version) {
		return PolicyEntity.builder()
			.id(id)
			.code("TERMS_SERVICE")
			.version(version)
			.title("서비스 이용약관")
			.policyType(PolicyType.ESSENTIAL)
			.timing(PolicyTiming.SIGN_UP)
			.build();
	}

	private PolicyEntity optionalPolicy(Long id) {
		return PolicyEntity.builder()
			.id(id)
			.title("마케팅 수신 동의")
			.policyType(PolicyType.OPTIONAL)
			.timing(PolicyTiming.SIGN_UP)
			.build();
	}
}
