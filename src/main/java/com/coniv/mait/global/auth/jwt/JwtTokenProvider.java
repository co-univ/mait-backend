package com.coniv.mait.global.auth.jwt;

import static java.util.UUID.*;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

import com.coniv.mait.global.auth.jwt.constant.TokenType;
import com.coniv.mait.global.auth.jwt.repository.BlackListRepository;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

	private static final String USER_ID_CLAIM = "id";
	private static final String TOKEN_TYPE_CLAIM = "type";

	@Value("${jwt.secretKey}")
	String secretKey;

	@Value("${jwt.access.expiration}")
	Long accessExpiration;

	@Value("${jwt.refresh.expiration}")
	Long refreshExpiration;

	private final BlackListRepository blackListRepository;

	public long getExpirationMillis(String token) {
		return parseClaims(token).getExpiration().getTime();
	}

	public Token createToken(final Long userId) {
		return Token.builder()
			.accessToken(generateToken(userId, TokenType.ACCESS, accessExpiration))
			.refreshToken(generateToken(userId, TokenType.REFRESH, refreshExpiration))
			.build();
	}

	private String generateToken(final Long userId, final TokenType tokenType, final long expireTime) {
		Claims claims = Jwts.claims();
		claims.put(USER_ID_CLAIM, userId);
		claims.put(TOKEN_TYPE_CLAIM, tokenType.name());

		SecretKey key = Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8));

		return Jwts.builder()
			.setClaims(claims)
			.setId(randomUUID().toString())
			.setIssuedAt(new Date())
			.setExpiration(new Date(System.currentTimeMillis() + expireTime))
			.signWith(key, SignatureAlgorithm.HS256)
			.compact();
	}

	public Long validateAccessToken(final String accessToken) {
		if (accessToken == null) {
			throw new BadCredentialsException("Access token is null");
		}

		Claims claims;
		try {
			claims = parseClaims(accessToken);
		} catch (ExpiredJwtException exception) {
			// Signature verification has already succeeded. Check the remaining access token requirements.
			validateAccessTokenClaims(accessToken, exception.getClaims());
			throw exception;
		}
		return validateAccessTokenClaims(accessToken, claims);
	}

	private Long validateAccessTokenClaims(String token, Claims claims) {
		if (!TokenType.ACCESS.name().equals(claims.get(TOKEN_TYPE_CLAIM))) {
			throw new BadCredentialsException("Type is not access token");
		}
		Long userId = requireUserId(claims);
		if (blackListRepository.existsById(token)) {
			throw new BadCredentialsException("Token is blacklisted");
		}
		return userId;
	}

	public void validateRefreshToken(final String refreshToken) {
		if (refreshToken == null) {
			throw new BadCredentialsException("Refresh token is null");
		}
		Claims claims;
		try {
			claims = parseClaims(refreshToken);
		} catch (ExpiredJwtException exception) {
			throw new BadCredentialsException("Refresh token is expired", exception);
		}
		if (!TokenType.REFRESH.name().equals(claims.get(TOKEN_TYPE_CLAIM))) {
			throw new BadCredentialsException("Type is not refresh token");
		}
		if (blackListRepository.existsById(refreshToken)) {
			throw new BadCredentialsException("Refresh token is blacklisted");
		}
	}

	public Long getUserId(String token) {
		return requireUserId(parseClaims(token));
	}

	private Long requireUserId(Claims claims) {
		Long userId = claims.get(USER_ID_CLAIM, Long.class);
		if (userId == null) {
			throw new BadCredentialsException("Token does not contain a user ID");
		}
		return userId;
	}

	private Claims parseClaims(final String token) {
		return SignedJwtClaims.parse(token, secretKey);
	}
}
