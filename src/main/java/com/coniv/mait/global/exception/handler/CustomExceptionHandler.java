package com.coniv.mait.global.exception.handler;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.coniv.mait.domain.question.exception.QuestionException;
import com.coniv.mait.domain.question.exception.QuestionSetCategoryException;
import com.coniv.mait.domain.question.exception.QuestionSetStatusException;
import com.coniv.mait.domain.solve.exception.QuestionSolvingException;
import com.coniv.mait.domain.team.exception.TeamInvitationFailException;
import com.coniv.mait.domain.team.exception.TeamManagerException;
import com.coniv.mait.domain.user.exception.SignupException;
import com.coniv.mait.domain.user.exception.UserRoleException;
import com.coniv.mait.global.exception.CommonExceptionCode;
import com.coniv.mait.global.exception.custom.DistributedLockException;
import com.coniv.mait.global.exception.custom.EmailSendException;
import com.coniv.mait.global.exception.custom.IdempotencyException;
import com.coniv.mait.global.exception.custom.LoginFailException;
import com.coniv.mait.global.exception.custom.PolicyException;
import com.coniv.mait.global.exception.custom.QuestionSetLiveException;
import com.coniv.mait.global.exception.custom.ResourceNotBelongException;
import com.coniv.mait.global.exception.custom.S3FileException;
import com.coniv.mait.global.exception.custom.UserParameterException;
import com.coniv.mait.global.response.ErrorResponse;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
public class CustomExceptionHandler {

	@ExceptionHandler(LoginFailException.class)
	public ResponseEntity<ErrorResponse> handleLoginFailException(LoginFailException exception,
		HttpServletRequest request) {
		log.info("LoginFailException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.badRequest().body(ErrorResponse.from(CommonExceptionCode.LOGIN_FAIL_EXCEPTION));
	}

	@ExceptionHandler(UserParameterException.class)
	public ResponseEntity<ErrorResponse> handleUserParameterException(UserParameterException exception,
		HttpServletRequest request) {
		log.info("UserParameterException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of(CommonExceptionCode.USER_PARAMETER_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(ResourceNotBelongException.class)
	public ResponseEntity<ErrorResponse> handleResourceNotBelongException(ResourceNotBelongException exception,
		HttpServletRequest request) {
		log.info("ResourceNotBelongException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of(CommonExceptionCode.RESOURCE_NOT_BELONG_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(QuestionSetLiveException.class)
	public ResponseEntity<ErrorResponse> handleQuestionSetLiveException(QuestionSetLiveException exception,
		HttpServletRequest request) {
		log.info("QuestionSetLiveException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of(CommonExceptionCode.Question_SET_LIVE_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(TeamInvitationFailException.class)
	public ResponseEntity<ErrorResponse> handleTeamInviteFailException(TeamInvitationFailException exception,
		HttpServletRequest request) {
		log.info("TeamInviteFailException 발생: {}, {}", exception.getErrorCode().name(),
			request.getRequestURI());
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of(CommonExceptionCode.TEAM_INVITE_FAIL_EXCEPTION,
				List.of(exception.getErrorCode().name())));
	}

	@ExceptionHandler(PolicyException.class)
	public ResponseEntity<ErrorResponse> handlePolicyException(PolicyException exception,
		HttpServletRequest request) {
		log.info("PolicyException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of(CommonExceptionCode.POLICY_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(ExpiredJwtException.class)
	public ResponseEntity<ErrorResponse> handleExpiredJwtException(ExpiredJwtException exception,
		HttpServletRequest request) {
		log.info("ExpiredJwtException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.JWT_EXPIRED.getStatus())
			.body(ErrorResponse.of(CommonExceptionCode.JWT_EXPIRED, List.of(exception.getMessage())));
	}

	@ExceptionHandler({JwtException.class, BadCredentialsException.class})
	public ResponseEntity<ErrorResponse> handleJwtException(RuntimeException exception,
		HttpServletRequest request) {
		log.info("JwtException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.JWT_AUTH_EXCEPTION.getStatus())
			.body(ErrorResponse.of(CommonExceptionCode.JWT_AUTH_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(S3FileException.class)
	public ResponseEntity<ErrorResponse> handleS3FileException(S3FileException exception,
		HttpServletRequest request) {
		log.error("S3FileException 발생: {}, bucket: {}, key: {}, URI: {}",
			exception.getMessage(), exception.getBucket(), exception.getKey(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.S3_FILE_EXCEPTION.getStatus())
			.body(ErrorResponse.of(CommonExceptionCode.S3_FILE_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(EmailSendException.class)
	public ResponseEntity<ErrorResponse> handleEmailSendException(EmailSendException exception,
		HttpServletRequest request) {
		log.error("EmailSendException 발생: {}, provider: {}, URI: {}",
			exception.getMessage(), exception.getProvider(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.EMAIL_SEND_EXCEPTION.getStatus())
			.body(ErrorResponse.of(CommonExceptionCode.EMAIL_SEND_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(UserRoleException.class)
	public ResponseEntity<ErrorResponse> handleUserRoleException(UserRoleException exception,
		HttpServletRequest request) {
		log.info("UserRoleException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.USER_ROLE_EXCEPTION.getStatus())
			.body(ErrorResponse.of(CommonExceptionCode.USER_ROLE_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(TeamManagerException.class)
	public ResponseEntity<ErrorResponse> handleTeamManagerException(TeamManagerException exception,
		HttpServletRequest request) {
		log.info("teamManagerException 발생: {}, {}", exception.getMessage(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.TEAM_MANAGER_EXCEPTION.getStatus())
			.body(ErrorResponse.of(CommonExceptionCode.TEAM_MANAGER_EXCEPTION, List.of(exception.getMessage())));
	}

	@ExceptionHandler(SignupException.class)
	public ResponseEntity<ErrorResponse> handleSignupException(SignupException exception,
		HttpServletRequest request) {
		log.info("SignupException 발생: {}, {}", exception.getExceptionCode().getCode(), request.getRequestURI());
		return ResponseEntity.status(exception.getExceptionCode().getStatus())
			.body(ErrorResponse.from(exception.getExceptionCode()));
	}

	@ExceptionHandler(QuestionSolvingException.class)
	public ResponseEntity<ErrorResponse> handleQuestionSolveException(QuestionSolvingException exception,
		HttpServletRequest request) {
		log.info("[QuestionSolveException code: {}]", exception.getExceptionCode());
		return ResponseEntity.status(exception.getExceptionCode().getStatus())
			.body(ErrorResponse.from(exception.getExceptionCode()));
	}

	@ExceptionHandler(QuestionSetStatusException.class)
	public ResponseEntity<ErrorResponse> handleQuestionSetStatusException(QuestionSetStatusException exception,
		HttpServletRequest request) {
		return ResponseEntity.status(exception.getExceptionCode().getStatus())
			.body(ErrorResponse.from(exception.getExceptionCode()));
	}

	@ExceptionHandler(QuestionException.class)
	public ResponseEntity<ErrorResponse> handleQuestionException(QuestionException exception,
		HttpServletRequest request) {
		return ResponseEntity.status(exception.getExceptionCode().getStatus())
			.body(ErrorResponse.from(exception.getExceptionCode()));
	}

	@ExceptionHandler(QuestionSetCategoryException.class)
	public ResponseEntity<ErrorResponse> handleQuestionSetCategoryException(QuestionSetCategoryException exception,
		HttpServletRequest request) {
		return ResponseEntity.status(exception.getExceptionCode().getStatus())
			.body(ErrorResponse.from(exception.getExceptionCode()));
	}

	@ExceptionHandler(DistributedLockException.class)
	public ResponseEntity<ErrorResponse> handleDistributedLockException(DistributedLockException exception,
		HttpServletRequest request) {
		log.info("DistributedLockException 발생: {}, {}", exception.getLockKey(), request.getRequestURI());
		return ResponseEntity.status(CommonExceptionCode.LOCK_ACQUISITION_FAILED.getStatus())
			.body(ErrorResponse.from(CommonExceptionCode.LOCK_ACQUISITION_FAILED));
	}

	@ExceptionHandler(IdempotencyException.class)
	public ResponseEntity<ErrorResponse> handleIdempotencyException(IdempotencyException exception,
		HttpServletRequest request) {
		log.info("IdempotencyException 발생: {}, {}", exception.getExceptionCode(), request.getRequestURI());
		return ResponseEntity.status(exception.getExceptionCode().getStatus())
			.body(ErrorResponse.from(exception.getExceptionCode()));
	}
}
