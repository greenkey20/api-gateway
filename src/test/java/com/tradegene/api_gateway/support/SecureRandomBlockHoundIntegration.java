package com.tradegene.api_gateway.support;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/**
 * BlockHound 검출에서 빼는 유일한 예외: sun.security.provider.NativePRNG$RandomIO 의 readFully (테스트에만 있음).
 * - 이유: 리눅스의 기본 SecureRandom은 난수를 /dev/urandom 파일에서 읽음. 기다리지 않고 바로 값을 주는 장치인데도
 *   BlockHound는 파일 읽기로 보고 검출함. trace_id(UUID.randomUUID)와 DB 드라이버의 로그인 처리가 이벤트 루프에서 이 메서드를 부름
 * - 범위: SecureRandom.nextBytes나 파일 읽기 전체는 허용하지 않음. 다른 블로킹이 검출되면 여기에 더하지 않고 먼저 검토함 (ADR-002)
 * - 없앨 조건: 이벤트 루프에서 난수를 읽지 않게 되거나, BlockHound가 이 읽기를 검출하지 않거나,
 *   JDK가 바뀌어 이 메서드를 거치지 않게 되면 지움
 * 등록: META-INF/services/reactor.blockhound.integration.BlockHoundIntegration
 */
public class SecureRandomBlockHoundIntegration implements BlockHoundIntegration {

    @Override
    public void applyTo(BlockHound.Builder builder) {
        builder.allowBlockingCallsInside("sun.security.provider.NativePRNG$RandomIO", "readFully");
    }
}
