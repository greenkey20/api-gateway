package com.tradegene.api_gateway.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderOutput;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiQueryReader;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.utils.CommonUtil;
import com.tradegene.api_gateway.utils.MapperUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ApiQueryReaderImpl implements ApiQueryReader {

    private final R2dbcEntityTemplate r2dbcEntityTemplate;

    @Override
    public Mono<Slice<ApiScrollQueryReaderOutput>> scroll(ApiScrollQueryReaderInput input) {

        Pageable pageable = Pageable.ofSize(input.getPageSize());

        return r2dbcEntityTemplate
                .select(Api.class)
                .matching(Query.query(Criteria.from(
                                Criteria.where("cancelYn").is(Code.NO),
                                _likeApiIdentification(input.getApiIdentification()),
                                _likeApiName(input.getApiName()),
                                _eqHttpMethod(input.getHttpMethod()),
                                _likeServiceName(input.getServiceName()),
                                _nextKey(input.getLastApiId())
                        ))
                        .sort(Sort.by("apiId").ascending())
                        .limit(pageable.getPageSize() + 1))
                .all()
                // .as(ApiScrollQueryReaderOutput.class)는 첫 조회 때 이벤트 루프에서 클래스 파일을 읽어(블로킹) 쓰지 않음
                .map(api -> MapperUtil.copyProperties(api, ApiScrollQueryReaderOutput.class))
                .collectList()
                .map(outputs -> {
                    // 페이징 처리
                    boolean hasNext = outputs.size() > pageable.getPageSize();

                    List<ApiScrollQueryReaderOutput> content = hasNext ? outputs.subList(0, pageable.getPageSize()) : outputs;
                    return new SliceImpl<>(content, pageable, hasNext);
                });
    }

    private Criteria _nextKey(Long lastApiId) {
        return CommonUtil.isNullOrZero(lastApiId) ? Criteria.empty() : Criteria.where("apiId").greaterThan(lastApiId);
    }

    private Criteria _likeApiIdentification(String apiIdentification) {
        return CommonUtil.isNullOrBlank(apiIdentification) ? Criteria.empty() : _containsIgnoreCase("apiIdentification", apiIdentification);
    }

    private Criteria _likeApiName(String apiName) {
        return CommonUtil.isNullOrBlank(apiName) ? Criteria.empty() : _containsIgnoreCase("apiName", apiName);
    }

    private Criteria _eqHttpMethod(String httpMethod) {
        return CommonUtil.isNullOrBlank(httpMethod) ? Criteria.empty() : Criteria.where("httpMethod").is(httpMethod);
    }

    private Criteria _likeServiceName(String serviceName) {
        return CommonUtil.isNullOrBlank(serviceName) ? Criteria.empty() : _containsIgnoreCase("serviceName", serviceName);
    }

    /** 대소문자를 가리지 않고 값이 들어 있는 행. LIKE에서 뜻이 있는 글자(역슬래시, %, _)는 글자 그대로 찾음 (PostgreSQL의 기본 이스케이프 문자는 역슬래시) */
    private Criteria _containsIgnoreCase(String property, String value) {
        String escaped = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return Criteria.where(property).like("%" + escaped + "%").ignoreCase(true);
    }
}
