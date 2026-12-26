package com.tradegene.api_gateway.commandservice.infrastructure.adapter.gateway;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteReader;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.support.NameUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 설정 파일(spring.cloud.gateway.server.webflux.routes)의 라우트를 읽음. */
@Component
@RequiredArgsConstructor
public class RouteReaderImpl implements RouteReader {

    private final GatewayProperties gatewayProperties;

    @Override
    public List<RouteLoadDomainServiceOutput.Row> findAll() {
        return gatewayProperties.getRoutes().stream().map(this::_setRow).toList();
    }

    private RouteLoadDomainServiceOutput.Row _setRow(RouteDefinition route) {
        List<String> predicates = new ArrayList<>();
        for (PredicateDefinition predicate : route.getPredicates()) {
            predicates.add(_text(predicate.getName(), predicate.getArgs()));
        }
        List<String> filters = new ArrayList<>();
        for (FilterDefinition filter : route.getFilters()) {
            filters.add(_text(filter.getName(), filter.getArgs()));
        }

        /* =================================================================
         * DTO 생성
         * ================================================================= */
        RouteLoadDomainServiceOutput.Row row = new RouteLoadDomainServiceOutput.Row();

        /* =================================================================
         * DTO Setting
         * ================================================================= */
        row.setRouteId(route.getId());
        row.setPredicates(predicates);
        row.setFilters(filters);
        row.setUri(route.getUri());

        /* =================================================================
         * DTO return
         * ================================================================= */
        return row;
    }

    /** 설정 파일에 적는 한 줄 모양(이름=값,값). 값에 이름을 붙여 쓴 것은 이름={이름=값}으로 적어 한 줄 모양과 다르게 봄 */
    private String _text(String name, Map<String, String> args) {
        if (args.isEmpty()) {
            return name;
        }
        List<String> values = new ArrayList<>();
        for (int i = 0; i < args.size(); i++) {
            String value = args.get(NameUtils.generateName(i));
            if (value == null) {
                return name + "=" + new TreeMap<>(args);
            }
            values.add(value);
        }
        return name + "=" + String.join(",", values);
    }
}
