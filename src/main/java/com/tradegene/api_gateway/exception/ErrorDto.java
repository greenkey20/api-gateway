package com.tradegene.api_gateway.exception;

import lombok.Getter;
import lombok.Setter;

/**
 * 오류 응답 content 칸 (starter ErrorDto와 같은 모양). 칸 이름은 camelCase (기존 MSA 오류 칸과 같음, snake_case 변환을 붙이지 않음).
 */
@Setter
@Getter
public class ErrorDto {

    private String errorCode;
    private String errorMessage;
    private String extraMessage;
}
