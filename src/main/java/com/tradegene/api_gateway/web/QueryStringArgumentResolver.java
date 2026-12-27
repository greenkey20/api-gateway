package com.tradegene.api_gateway.web;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import org.springframework.core.MethodParameter;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.result.method.HandlerMethodArgumentResolver;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 질의 문자열(?a=1&b=2)을 @QueryString 인자 객체로 바꿈 (starter QueryStringArgumentResolver와 같은 규칙과 문구, starter 의존 없음).
 * - 질의가 없으면 빈 객체. 필수 칸 검사는 도메인 서비스가 함
 * - '&'와 '='로 먼저 나누고 키와 값을 따로 디코드함 ('+'는 공백). 같은 키는 마지막 값, 빈 조각은 건너뜀
 * - '=' 없는 조각, 잘못된 % 표기, 칸 형식 오류(숫자 칸의 글자 등)는 입력 오류 (0003).
 *   실제 요청의 잘못된 % 표기는 서버(Netty)가 주소를 읽다가 먼저 400으로 거절해 여기까지 오지 않음
 */
public class QueryStringArgumentResolver implements HandlerMethodArgumentResolver {

    private final ObjectMapper mapper;

    public QueryStringArgumentResolver(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean supportsParameter(MethodParameter methodParameter) {
        return methodParameter.getParameterAnnotation(QueryString.class) != null;
    }

    /** fromCallable: 던진 예외가 오류 신호가 되게 함 */
    @Override
    public Mono<Object> resolveArgument(MethodParameter methodParameter, BindingContext bindingContext, ServerWebExchange exchange) {
        return Mono.fromCallable(() -> {
            Map<String, String> params = _parse(exchange.getRequest().getURI().getRawQuery());

            // Map에서 만든 JSON 문자열을 읽음 → 값 안의 따옴표와 역슬래시가 깨지지 않음
            String json = mapper.writeValueAsString(params);
            try {
                return mapper.readValue(json, methodParameter.getParameterType());
            } catch (MismatchedInputException e) {
                throw new DomainException(ErrorInfo.ERROR_0003, "칸 형식 오류 - " + _fieldName(e));
            }
        });
    }

    /** 질의 문자열 → 디코드한 키와 값. null이나 빈 문자열이면 빈 Map */
    private Map<String, String> _parse(String queryString) {
        Map<String, String> params = new LinkedHashMap<>();
        if (queryString == null || queryString.isEmpty()) {
            return params;
        }
        for (String part : queryString.split("&", -1)) {
            if (part.isEmpty()) {
                continue;
            }
            int eq = part.indexOf('=');
            if (eq < 0) {
                throw new DomainException(ErrorInfo.ERROR_0003, "질의 형식 오류 - " + _decode(part) + " ('=' 없음)");
            }
            params.put(_decode(part.substring(0, eq)), _decode(part.substring(eq + 1)));
        }
        return params;
    }

    private String _decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new DomainException(ErrorInfo.ERROR_0003, "질의 형식 오류 - 잘못된 % 표기");
        }
    }

    /** 형식 오류가 난 칸 이름 (보낸 이름 그대로). 모르면 원래 예외 문구의 첫 줄 */
    private String _fieldName(MismatchedInputException e) {
        List<JsonMappingException.Reference> path = e.getPath();
        if (path != null && !path.isEmpty() && path.get(path.size() - 1).getFieldName() != null) {
            return path.get(path.size() - 1).getFieldName();
        }
        String message = e.getOriginalMessage();
        return message == null ? e.getClass().getSimpleName() : message.split("\n", 2)[0];
    }
}
