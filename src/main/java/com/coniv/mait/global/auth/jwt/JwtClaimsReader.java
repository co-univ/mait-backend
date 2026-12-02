package com.coniv.mait.global.auth.jwt;

import static com.coniv.mait.global.auth.jwt.JwtTokenProvider.*;

import java.util.Date;
import java.util.OptionalLong;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

import com.coniv.mait.global.auth.jwt.constant.TokenType;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;

@Component
public class JwtClaimsReader {

	private final String secretKey;

	public JwtClaimsReader(@Value("${jwt.secretKey}") String secretKey) {
		this.secretKey = secretKey;
	}

	public long readExpirationMillis(String token) {
		return expirationMillis(SignedJwtClaims.parse(token, secretKey));
	}

	public OptionalLong readExpirationMillisIfValid(String token) {
		try {
			return OptionalLong.of(readExpirationMillis(token));
		} catch (JwtException | BadCredentialsException e) {
			return OptionalLong.empty();
		}
	}

	public long getRemainingLifetimeMillis(String token) {
		try {
			return Math.max(0L, readExpirationMillis(token) - System.currentTimeMillis());
		} catch (ExpiredJwtException e) {
			return 0L;
		}
	}

	static OptionalLong readOwnedExpirationMillis(String token, String secretKey, Long userId, TokenType tokenType) {
		try {
			Claims claims = SignedJwtClaims.parse(token, secretKey);
			if (tokenType.name().equals(claims.get(TOKEN_TYPE_CLAIM, String.class))
				&& userId.equals(claims.get(USER_ID_CLAIM, Long.class))) {
				return OptionalLong.of(expirationMillis(claims));
			}
		} catch (JwtException | BadCredentialsException e) {
			return OptionalLong.empty();
		}
		return OptionalLong.empty();
	}

	private static long expirationMillis(Claims claims) {
		Date expiration = claims.getExpiration();
		if (expiration == null) {
			throw new JwtException("Token expiration is missing");
		}
		return expiration.getTime();
	}
}
