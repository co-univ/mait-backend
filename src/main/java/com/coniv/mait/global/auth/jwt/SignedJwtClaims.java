package com.coniv.mait.global.auth.jwt;

import java.nio.charset.StandardCharsets;

import org.springframework.security.authentication.BadCredentialsException;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.io.DeserializationException;
import io.jsonwebtoken.security.Keys;

final class SignedJwtClaims {

	private SignedJwtClaims() {
	}

	static Claims parse(String token, String secretKey) {
		JwtParser parser = Jwts.parserBuilder()
			.setSigningKey(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)))
			.build();

		// JJWT 0.11 checks expiration before enforcing the signed format in parseClaimsJws.
		if (!parser.isSigned(token)) {
			throw new BadCredentialsException("Token must be signed");
		}
		try {
			return parser.parseClaimsJws(token).getBody();
		} catch (DecodingException | DeserializationException | IllegalArgumentException exception) {
			throw new BadCredentialsException("Invalid JWT format", exception);
		}
	}
}
