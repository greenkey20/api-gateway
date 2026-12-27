package com.tradegene.api_gateway.commandservice.application.dto;

import com.tradegene.api_gateway.base.ScrollRequestDto;
import lombok.Data;

@Data
public class ApiScrollQueryReaderInput extends ScrollRequestDto {

    private Long lastApiId;              // 앞에서 받은 마지막 라우트 번호 (없거나 0이면 처음부터)

    private String apiIdentification;    // 라우트 식별자 (포함)
    private String apiName;              // 라우트 이름 (포함)
    private String httpMethod;           // HTTP 메서드 (일치)
    private String serviceName;          // 하위 서비스 이름 (포함)
}
