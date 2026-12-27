package com.tradegene.api_gateway.commandservice.application.ports.out;

import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderOutput;
import org.springframework.data.domain.Slice;
import reactor.core.publisher.Mono;

/** API 목록의 조건 조회. */
public interface ApiQueryReader {

    /** 취소하지 않은 행을 번호 오름차순으로 pageSize건까지. 맞는 행이 없으면 빈 Slice. */
    Mono<Slice<ApiScrollQueryReaderOutput>> scroll(ApiScrollQueryReaderInput queryInput);
}
