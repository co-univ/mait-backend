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
			// 모든 JVM은 SHA-256을 지원해야 하므로 도달하지 않는다.
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}
}
