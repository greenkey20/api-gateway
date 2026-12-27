package com.tradegene.api_gateway.web;

import java.lang.annotation.*;

/** 질의 문자열을 객체로 받는 컨트롤러 인자 (starter QueryString과 같은 이름과 모양, starter 의존 없음). */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface QueryString {

}
