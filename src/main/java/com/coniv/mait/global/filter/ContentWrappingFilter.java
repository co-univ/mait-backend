package com.coniv.mait.global.filter;

import java.io.IOException;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.coniv.mait.global.idempotency.IdempotencyAspect;
import com.coniv.mait.global.idempotency.IdempotencyRequestWrapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class ContentWrappingFilter extends OncePerRequestFilter {

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
		FilterChain filterChain) throws ServletException, IOException {

		final ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);
		String key = request.getHeader(IdempotencyAspect.IDEMPOTENCY_HEADER);
		HttpServletRequest wrappedRequest = request;
		if (key != null && !key.isBlank()) {
			// 어떤 핸들러가 @Idempotent인지는 디스패치 이후에 정해지므로, 키가 있는 요청은 본문 해시를 위해 미리 보관한다.
			wrappedRequest = new IdempotencyRequestWrapper(request);
		}
		filterChain.doFilter(wrappedRequest, responseWrapper);
		responseWrapper.copyBodyToResponse();
	}
}
