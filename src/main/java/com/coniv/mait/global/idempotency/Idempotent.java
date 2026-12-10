package com.coniv.mait.global.idempotency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 컨트롤러의 POST 메서드에 붙이면 Idempotency-Key 헤더가 있는 요청을 한 번의 시도로 처리한다.
 * 메서드는 JSON 본문을 담은 ResponseEntity를 반환해야 하며, 메서드 실행 전체가 하나의 트랜잭션으로 묶인다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {
}
