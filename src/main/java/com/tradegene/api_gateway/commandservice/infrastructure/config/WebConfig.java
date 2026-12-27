package com.tradegene.api_gateway.commandservice.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradegene.api_gateway.web.QueryStringArgumentResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.reactive.result.method.annotation.ArgumentResolverConfigurer;

/** 컨트롤러가 @QueryString 인자를 받을 수 있게 함. */
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebFluxConfigurer {

    private final ObjectMapper objectMapper;

    @Override
    public void configureArgumentResolvers(ArgumentResolverConfigurer configurer) {
        configurer.addCustomResolver(new QueryStringArgumentResolver(objectMapper));
    }
}
