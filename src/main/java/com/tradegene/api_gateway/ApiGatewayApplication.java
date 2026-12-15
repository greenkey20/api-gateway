package com.tradegene.api_gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API Gateway 진입점.
 * 화면·외부 호출과 기존 MSA 사이에서 인증·신원 전파·권한·사용량 제한·추적을 한 입구에서 처리함.
 */
@SpringBootApplication
public class ApiGatewayApplication {

	public static void main(String[] args) {
		SpringApplication.run(ApiGatewayApplication.class, args);
	}
}
