package com.tradegene.api_gateway.support;

import java.util.List;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteReader;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;

import reactor.core.scheduler.Schedulers;

/** 설정 파일 대신 쓰는 라우트. 읽었는지와 읽은 스레드를 기록함. */
public final class FakeRouteReader implements RouteReader {

    private final List<RouteLoadDomainServiceOutput.Row> routes;

    private volatile boolean called;

    private volatile boolean calledInNonBlockingThread;

    public FakeRouteReader(List<RouteLoadDomainServiceOutput.Row> routes) {
        this.routes = routes;
    }

    @Override
    public List<RouteLoadDomainServiceOutput.Row> findAll() {
        called = true;
        calledInNonBlockingThread = Schedulers.isInNonBlockingThread();
        return routes;
    }

    public boolean called() {
        return called;
    }

    /** 마지막 호출이 막히면 안 되는 스레드(이벤트 루프, parallel 등)에서 왔는지. */
    public boolean calledInNonBlockingThread() {
        return calledInNonBlockingThread;
    }
}
