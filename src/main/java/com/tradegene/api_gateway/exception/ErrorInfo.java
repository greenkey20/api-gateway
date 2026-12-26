package com.tradegene.api_gateway.exception;

import com.tradegene.api_gateway.utils.CommonUtil;
import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 게이트웨이가 직접 돌려주는 오류 코드 (starter ErrorInfo와 같은 이름·모양, starter 의존 없이 직접 정의함).
 * 범용 오류(0001·0002·0003·9999)는 기존 MSA 공통 코드와 같은 값·같은 문구를 씀.
 * 게이트웨이 고유 상황은 1xxx. 1007은 쓰다가 없앤 코드라 다시 쓰지 않음 (ADR-014).
 * ERROR_1009의 httpStatus는 대표값일 뿐이고, 전역 예외 처리가 원인 예외의 원래 4xx 상태로 응답함.
 */
@Getter
public enum ErrorInfo {

    ERROR_0001("0001", "필수 입력 파라미터가 누락되었습니다.", HttpStatus.BAD_REQUEST),
    ERROR_0002("0002", "유효하지 않은 거래입니다.", HttpStatus.BAD_REQUEST),
    ERROR_0003("0003", "입력값이 유효하지 않습니다.", HttpStatus.BAD_REQUEST),
    ERROR_1001("1001", "인증에 실패했습니다.", HttpStatus.UNAUTHORIZED),
    ERROR_1002("1002", "접근 권한이 없습니다.", HttpStatus.FORBIDDEN),
    ERROR_1003("1003", "API를 찾을 수 없습니다.", HttpStatus.NOT_FOUND),
    ERROR_1004("1004", "사용량 제한을 초과했습니다.", HttpStatus.TOO_MANY_REQUESTS),
    ERROR_1005("1005", "대상 서비스를 이용할 수 없습니다.", HttpStatus.SERVICE_UNAVAILABLE),
    ERROR_1006("1006", "대상 서비스 응답 시간이 초과되었습니다.", HttpStatus.GATEWAY_TIMEOUT),
    ERROR_1008("1008", "게이트웨이 정책을 적재하지 못했습니다.", HttpStatus.SERVICE_UNAVAILABLE),
    // 프레임워크가 거절한 그 밖 4xx 요청(405·406·415·400 등). 응답 상태는 원래 4xx를 그대로 씀
    ERROR_1009("1009", "요청을 처리할 수 없습니다.", HttpStatus.BAD_REQUEST),
    ERROR_9999("9999", "시스템 에러가 발생하였습니다.", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ErrorInfo(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    private static final Map<String, ErrorInfo> BY_CODE =
            Collections.unmodifiableMap(Stream.of(values())
                    .collect(Collectors.toMap(ErrorInfo::getCode, Function.identity()))
            );

    /** 코드 문자열로 찾음. null·공백이거나 없는 코드면 null. */
    public static ErrorInfo valueOfCode(String code) {

        if (CommonUtil.isNullOrBlank(code)) {
            return null;
        }

        return BY_CODE.get(code);
    }
}
