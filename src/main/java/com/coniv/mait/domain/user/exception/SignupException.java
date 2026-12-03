package com.coniv.mait.domain.user.exception;

import com.coniv.mait.global.exception.code.ExceptionCode;

import lombok.Getter;

@Getter
public class SignupException extends RuntimeException {

	private final ExceptionCode exceptionCode;

	public SignupException(ExceptionCode exceptionCode) {
		this(exceptionCode, null);
	}

	public SignupException(ExceptionCode exceptionCode, Throwable cause) {
		super(exceptionCode.getMessage(), cause);
		this.exceptionCode = exceptionCode;
	}
}
