package com.coniv.mait.domain.user.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.coniv.mait.domain.user.entity.PolicyEntity;
import com.coniv.mait.domain.user.entity.UserEntity;
import com.coniv.mait.domain.user.entity.UserPolicyCheckHistory;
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
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PolicyService {

	private final PolicyEntityRepository policyRepository;
	private final UserPolicyCheckHistoryRepository userPolicyCheckHistoryRepository;
	private final UserEntityRepository userRepository;
	private final PolicyReader policyReader;

	@Transactional(readOnly = true)
	public List<PolicyDto> findLatestPolicies(PolicyTiming policyTiming) {
		return policyReader.findLatestPolicies(policyTiming);
	}

	@Transactional(readOnly = true)
	public List<PolicyDto> findUnConfirmedPolicies(Long userId, PolicyTiming policyTiming) {
		List<PolicyDto> latestPolicies = findLatestPolicies(policyTiming);

		if (latestPolicies.isEmpty()) {
			return List.of();
		}

		Map<Long, UserPolicyCheckHistory> histories = findHistoriesByPolicyId(userId);

		return latestPolicies.stream()
			.filter(policy -> {
				UserPolicyCheckHistory history = histories.get(policy.getPolicyId());
				return history == null
					|| (policy.getPolicyType() == PolicyType.ESSENTIAL && !Boolean.TRUE.equals(history.getIsChecked()));
			})
			.toList();
	}

	@Transactional
	public LocalDateTime checkPolicies(Long userId, List<PolicyCheckRequest> policyChecks) {
		Map<Long, Boolean> checkMap = mapPolicyChecks(policyChecks);
		UserEntity user = userRepository.findByIdForUpdate(userId)
			.orElseThrow(() -> new EntityNotFoundException("User not found with id: " + userId));

		List<PolicyEntity> policies = policyRepository.findAllById(checkMap.keySet());

		if (policies.size() != checkMap.size()) {
			throw new EntityNotFoundException("Some policies not found");
		}

		Map<Long, UserPolicyCheckHistory> histories = findHistoriesByPolicyId(userId);
		validateEssentialPolicies(policies, checkMap, histories);

		LocalDateTime checkTime = LocalDateTime.now();
		List<UserPolicyCheckHistory> newHistories = new ArrayList<>();
		for (PolicyEntity policy : policies) {
			Boolean isChecked = checkMap.get(policy.getId());
			UserPolicyCheckHistory history = histories.get(policy.getId());
			if (history == null) {
				newHistories.add(UserPolicyCheckHistory.of(isChecked, user, policy, checkTime));
			} else {
				history.updateCheck(isChecked, checkTime);
			}
		}
		if (!newHistories.isEmpty()) {
			userPolicyCheckHistoryRepository.saveAll(newHistories);
		}
		return checkTime;
	}

	private Map<Long, Boolean> mapPolicyChecks(List<PolicyCheckRequest> policyChecks) {
		if (policyChecks == null) {
			throw new PolicyException("정책 목록은 필수입니다.");
		}

		Map<Long, Boolean> checkMap = new HashMap<>();
		for (PolicyCheckRequest check : policyChecks) {
			if (check == null || check.policyId() == null || check.isChecked() == null) {
				throw new PolicyException("정책 ID와 동의 여부는 필수입니다.");
			}
			if (checkMap.putIfAbsent(check.policyId(), check.isChecked()) != null) {
				throw new PolicyException("중복된 정책 ID입니다: " + check.policyId());
			}
		}
		return checkMap;
	}

	private Map<Long, UserPolicyCheckHistory> findHistoriesByPolicyId(Long userId) {
		return userPolicyCheckHistoryRepository.findAllByUserId(userId).stream()
			.collect(Collectors.toMap(history -> history.getPolicy().getId(), Function.identity()));
	}

	private void validateEssentialPolicies(List<PolicyEntity> policies, Map<Long, Boolean> checkMap,
		Map<Long, UserPolicyCheckHistory> histories) {
		Set<String> rejectedPolicyTitles = policies.stream()
			.filter(policy -> policy.getPolicyType() == PolicyType.ESSENTIAL)
			.filter(policy -> Boolean.FALSE.equals(checkMap.get(policy.getId())))
			.map(PolicyEntity::getTitle)
			.collect(Collectors.toCollection(LinkedHashSet::new));

		policyReader.findLatestPolicies(PolicyTiming.SIGN_UP).stream()
			.filter(policy -> policy.getPolicyType() == PolicyType.ESSENTIAL)
			.filter(policy -> !hasAcceptedPolicy(policy.getPolicyId(), checkMap, histories))
			.map(PolicyDto::getTitle)
			.forEach(rejectedPolicyTitles::add);

		if (!rejectedPolicyTitles.isEmpty()) {
			throw new PolicyException(
				"필수 정책에 동의하지 않았습니다: " + String.join(", ", rejectedPolicyTitles)
			);
		}
	}

	private boolean hasAcceptedPolicy(Long policyId, Map<Long, Boolean> checkMap,
		Map<Long, UserPolicyCheckHistory> histories) {
		Boolean response = checkMap.get(policyId);
		if (response != null) {
			return response;
		}

		UserPolicyCheckHistory history = histories.get(policyId);
		return history != null && Boolean.TRUE.equals(history.getIsChecked());
	}
}
