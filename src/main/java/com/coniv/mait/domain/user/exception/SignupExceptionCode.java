package com.coniv.mait.domain.user.exception;

import org.springframework.http.HttpStatus;

import com.coniv.mait.global.exception.code.ExceptionCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum SignupExceptionCode implements ExceptionCode {

	IDENTITY_CONFLICT(HttpStatus.CONFLICT, "SU-001", "가입 정보가 기존 계정과 일치하지 않습니다."),
	AUTO_LOGIN_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "SU-002", "가입은 완료됐지만 로그인하지 못했습니다. 다시 시도해 주세요.");

	private final HttpStatus status;
	private final String code;
	private final String message;
}
