package com.coniv.mait.global.auth.cookie;

import static com.coniv.mait.global.auth.jwt.constant.TokenConstants.*;

import java.time.Duration;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.coniv.mait.global.auth.jwt.JwtClaimsReader;
import com.coniv.mait.global.auth.jwt.cache.OauthPendingRedisRepository;
import com.coniv.mait.global.config.property.CookieProperty;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public final class CookieFactory {

	private final CookieProperty cookieProperty;
	private final JwtClaimsReader jwtClaimsReader;

	public ResponseCookie createRefreshResponseCookie(final String refreshToken) {
		return ResponseCookie.from(REFRESH_TOKEN, refreshToken)
			.domain(cookieProperty.getDomain())
			.path(cookieProperty.getPath())
			.maxAge(Duration.ofMillis(jwtClaimsReader.getRemainingLifetimeMillis(refreshToken)))
			.httpOnly(cookieProperty.isHttpOnly())
			.secure(cookieProperty.isSecure())
			.sameSite(cookieProperty.getSameSite())
			.build();
	}

	public ResponseCookie createExpiredRefreshResponseCookie() {
		return ResponseCookie.from(REFRESH_TOKEN, "")
			.domain(cookieProperty.getDomain())
			.path(cookieProperty.getPath())
			.maxAge(0)
			.httpOnly(cookieProperty.isHttpOnly())
			.secure(cookieProperty.isSecure())
			.sameSite(cookieProperty.getSameSite())
			.build();
	}

	public ResponseCookie createOauthSignupCookie(final String signupKey) {
		return ResponseCookie.from(OAUTH_SIGNUP_KEY, signupKey)
			.domain(cookieProperty.getDomain())
			.path(cookieProperty.getPath())
			.maxAge(OauthPendingRedisRepository.PENDING_EXPIRATION_SECONDS)
			.httpOnly(cookieProperty.isHttpOnly())
			.secure(cookieProperty.isSecure())
			.sameSite(cookieProperty.getSameSite())
			.build();
	}
}
