package com.coniv.mait.web.user.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.coniv.mait.domain.user.enums.PolicyCategory;
import com.coniv.mait.domain.user.enums.PolicyTiming;
import com.coniv.mait.domain.user.enums.PolicyType;
import com.coniv.mait.domain.user.service.PolicyService;
import com.coniv.mait.domain.user.service.dto.PolicyDto;
import com.coniv.mait.global.auth.model.MaitUser;
import com.coniv.mait.global.filter.JwtAuthorizationFilter;
import com.coniv.mait.global.interceptor.idempotency.IdempotencyInterceptor;
import com.coniv.mait.web.user.dto.PolicyCheckRequest;
import com.fasterxml.jackson.databind.ObjectMapper;

@WebMvcTest(controllers = PolicyController.class)
@AutoConfigureMockMvc(addFilters = false)
class PolicyControllerTest {

	private static final Long USER_ID = 1L;

	@MockitoBean
	private PolicyService policyService;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@MockitoBean
	private IdempotencyInterceptor idempotencyInterceptor;

	@MockitoBean
	private JwtAuthorizationFilter jwtAuthorizationFilter;

	@BeforeEach
	void setUp() throws Exception {
		when(idempotencyInterceptor.preHandle(any(), any(), any())).thenReturn(true);

		MaitUser user = MaitUser.builder().id(USER_ID).build();
		var authentication = new UsernamePasswordAuthenticationToken(user, null, List.of());
		var context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
	}

	@AfterEach
	void tearDown() {
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("타이밍별 최신 정책 목록 조회 API 테스트")
	void findLatestPolicies() throws Exception {
		// given
		PolicyTiming timing = PolicyTiming.SIGN_UP;

		List<PolicyDto> mockPolicies = List.of(
			PolicyDto.builder()
				.policyId(1L)
				.title("서비스 이용약관")
				.content("서비스 이용약관 내용...")
				.version(1)
				.policyType(PolicyType.ESSENTIAL)
				.timing(PolicyTiming.SIGN_UP)
				.category(PolicyCategory.TERMS_OF_SERVICE)
				.build(),
			PolicyDto.builder()
				.policyId(2L)
				.title("개인정보 처리방침")
				.content("개인정보 처리방침 내용...")
				.version(1)
				.policyType(PolicyType.ESSENTIAL)
				.timing(PolicyTiming.SIGN_UP)
				.category(PolicyCategory.PERSONAL_INFORMATION)
				.build()
		);

		when(policyService.findLatestPolicies(timing)).thenReturn(mockPolicies);

		// when & then
		mockMvc.perform(get("/api/v1/policies")
				.param("timing", timing.name())
				.contentType(MediaType.APPLICATION_JSON))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data").isArray())
			.andExpect(jsonPath("$.data.length()").value(2))
			.andExpect(jsonPath("$.data[0].title").value("서비스 이용약관"))
			.andExpect(jsonPath("$.data[0].policyType").value("ESSENTIAL"))
			.andExpect(jsonPath("$.data[1].title").value("개인정보 처리방침"));

		verify(policyService, times(1)).findLatestPolicies(timing);
	}

	@Test
	@DisplayName("미확인 정책 목록 조회 API 테스트")
	void findUnConfirmedPolicies() throws Exception {
		// given
		Long userId = USER_ID;
		PolicyTiming timing = PolicyTiming.SIGN_UP;

		List<PolicyDto> mockPolicies = List.of(
			PolicyDto.builder()
				.policyId(2L)
				.title("개인정보 처리방침")
				.content("개인정보 처리방침 내용...")
				.version(1)
				.policyType(PolicyType.ESSENTIAL)
				.timing(PolicyTiming.SIGN_UP)
				.category(PolicyCategory.PERSONAL_INFORMATION)
				.build(),
			PolicyDto.builder()
				.policyId(3L)
				.title("마케팅 수신 동의")
				.content("마케팅 수신 동의 내용...")
				.version(1)
				.policyType(PolicyType.OPTIONAL)
				.timing(PolicyTiming.SIGN_UP)
				.category(PolicyCategory.MARKETING)
				.build()
		);

		when(policyService.findUnConfirmedPolicies(userId, timing)).thenReturn(mockPolicies);

		// when & then
		mockMvc.perform(get("/api/v1/policies/unchecked")
				.param("timing", timing.name())
				.contentType(MediaType.APPLICATION_JSON))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data").isArray())
			.andExpect(jsonPath("$.data.length()").value(2))
			.andExpect(jsonPath("$.data[0].title").value("개인정보 처리방침"))
			.andExpect(jsonPath("$.data[1].title").value("마케팅 수신 동의"));

		verify(policyService, times(1)).findUnConfirmedPolicies(userId, timing);
	}

	@Test
	@DisplayName("정책 동의 API - 명시적인 미동의 여부 전달")
	void checkPolicies_Success() throws Exception {
		// given
		List<PolicyCheckRequest> checks = List.of(new PolicyCheckRequest(1L, false));
		when(policyService.checkPolicies(USER_ID, checks)).thenReturn(LocalDateTime.of(2026, 12, 1, 11, 30));

		// when & then
		mockMvc.perform(post("/api/v1/policies/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"policyChecks":[{"policyId":1,"isChecked":false}]}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.message").exists());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"null | 정책 확인 항목은 필수입니다.",
		"{\"policyId\":1} | 동의 여부는 필수입니다.",
		"{\"isChecked\":true} | 정책 ID는 필수입니다."
	})
	@DisplayName("정책 동의 API - 목록 항목 및 필수 필드 검증")
	void checkPolicies_MalformedCheck_BadRequest(String malformedCheck, String reason) throws Exception {
		// given
		String request = """
			{"policyChecks":[%s]}
			""".formatted(malformedCheck);

		// when & then
		mockMvc.perform(post("/api/v1/policies/check").contentType(MediaType.APPLICATION_JSON).content(request))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.reasons[0]").value(reason));

		verifyNoInteractions(policyService);
	}
}

