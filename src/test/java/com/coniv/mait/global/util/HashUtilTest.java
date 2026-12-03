package com.coniv.mait.global.util;

import static org.assertj.core.api.Assertions.*;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HashUtilTest {

	@Test
	@DisplayName("SHA-256 해시를 소문자 16진수 문자열로 반환한다")
	void sha256Hex_ReturnsLowerHex() {
		assertThat(HashUtil.sha256Hex("abc"))
			.isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
	}

	@Test
	@DisplayName("문자열은 UTF-8 바이트와 같은 해시를 반환한다")
	void sha256Hex_StringMatchesUtf8Bytes() {
		String value = "가입토큰";

		assertThat(HashUtil.sha256Hex(value))
			.isEqualTo(HashUtil.sha256Hex(value.getBytes(StandardCharsets.UTF_8)));
	}
}
