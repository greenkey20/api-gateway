package com.tradegene.api_gateway.commandservice.domain.dto;

import com.tradegene.api_gateway.commandservice.domain.model.Api;
import lombok.Data;

import java.util.List;

@Data
public class RouteBuildDomainServiceInput {

    private List<Api> grid;  // 활성 행 전체
}
