package com.coniv.mait.global.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class HashUtil {

	private static final String SHA_256 = "SHA-256";

	private HashUtil() {
	}

	public static String sha256Hex(final String value) {
		return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
	}

	public static String sha256Hex(final byte[] value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance(SHA_256).digest(value));
		} catch (NoSuchAlgorithmException exception) {
			// Java SE 스펙상 모든 JVM이 SHA-256을 지원해야 하므로, 보안 provider 설정이 잘못된 경우가 아니면 발생하지 않는다.
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}
}
