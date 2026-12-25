package com.tradegene.api_gateway.support;

import java.util.List;

import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;

import reactor.core.scheduler.Schedulers;

/** 게이트웨이 메모리 대신 쓰는 라우트 목록. 받은 라우트와 부른 스레드를 기록하고, 교체가 오래 걸리는 경우를 만들 수 있음. */
public final class FakeRouteCacheStore implements RouteCacheStore {

    private final long replaceMillis;

    private volatile List<RouteLoadDomainServiceOutput.Row> replaced;

    private volatile List<RouteLoadDomainServiceOutput.Row> compared;

    private volatile boolean calledInNonBlockingThread;

    public FakeRouteCacheStore() {
        this(0);
    }

    /** replaceMillis: 교체 한 번에 걸리는 시간. */
    public FakeRouteCacheStore(long replaceMillis) {
        this.replaceMillis = replaceMillis;
    }

    @Override
    public void replace(List<RouteLoadDomainServiceOutput.Row> routes) {
        calledInNonBlockingThread = Schedulers.isInNonBlockingThread();
        if (replaceMillis > 0) {
            try {
                Thread.sleep(replaceMillis);
            } catch (InterruptedException e) {
                throw new IllegalStateException("교체 도중에 끊김", e);
            }
        }
        replaced = routes;
    }

    @Override
    public void compare(List<RouteLoadDomainServiceOutput.Row> routes) {
        calledInNonBlockingThread = Schedulers.isInNonBlockingThread();
        compared = routes;
    }

    @Override
    public boolean isLoaded() {
        return replaced != null;
    }

    /** 마지막으로 교체한 라우트. replace가 끝난 적이 없으면 null. */
    public List<RouteLoadDomainServiceOutput.Row> replaced() {
        return replaced;
    }

    /** 마지막으로 비교한 라우트. compare를 부른 적이 없으면 null. */
    public List<RouteLoadDomainServiceOutput.Row> compared() {
        return compared;
    }

    /** 마지막 호출이 막히면 안 되는 스레드(이벤트 루프, parallel 등)에서 왔는지. */
    public boolean calledInNonBlockingThread() {
        return calledInNonBlockingThread;
    }
}
