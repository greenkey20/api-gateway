package com.tradegene.api_gateway.commandservice.domain.service;

import static com.tradegene.api_gateway.support.FakeApiReader.row;
import static com.tradegene.api_gateway.support.FakeApiReader.serviceRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.domain.Slice;

import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderInput;
import com.tradegene.api_gateway.commandservice.application.dto.ApiScrollQueryReaderOutput;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiQueryReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiCancelDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiCancelDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiModifyDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiModifyDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiRegisterDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiRegisterDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiScrollDomainServiceInput;
import com.tradegene.api_gateway.commandservice.domain.dto.ApiScrollDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 등록, 수정, 취소의 검증 규칙과 순서. DB 대신 메모리의 목록을 씀 (실제 DB = ApiManagementTest). */
class ApiDomainServiceTest {

    private final FakeTable table = new FakeTable();

    private final ApiDomainService apiDomainService =
            new ApiDomainService(table, table, table, new RouteDomainService(null, null, null));

    /** 부른 순서를 적는 메모리 목록 */
    private static class FakeTable implements ApiReader, ApiQueryReader, ApiStore {

        private final List<Api> rows = new ArrayList<>();

        private final List<String> calls = new ArrayList<>();

        @Override
        public Mono<Void> lock() {
            return Mono.fromRunnable(() -> calls.add("잠금"));
        }

        @Override
        public Mono<Api> findByApiId(Long apiId) {
            return Flux.defer(() -> {
                calls.add("조회");
                return Flux.fromIterable(rows);
            }).filter(api -> api.getApiId().equals(apiId)).next();
        }

        @Override
        public Flux<Api> findByCancelYn(String cancelYn) {
            return Flux.defer(() -> {
                calls.add("조회");
                return Flux.fromIterable(rows);
            }).filter(api -> cancelYn.equals(api.getCancelYn()));
        }

        @Override
        public Mono<Slice<ApiScrollQueryReaderOutput>> scroll(ApiScrollQueryReaderInput queryInput) {
            calls.add("목록 조회");
            return Mono.error(new UnsupportedOperationException());
        }

        @Override
        public Mono<Api> save(Api api) {
            return Mono.fromCallable(() -> {
                calls.add("저장");
                if (api.getApiId() == null) {
                    api.setApiId(100L);
                    rows.add(api);
                }
                return api;
            });
        }
    }

    /* ===== 보조 ===== */

    private static ApiRegisterDomainServiceInput registerInput(Consumer<ApiRegisterDomainServiceInput> change) {
        ApiRegisterDomainServiceInput input = new ApiRegisterDomainServiceInput();
        input.setApiIdentification("API0000009");
        input.setApiName("룰 조회");
        input.setHttpMethod("GET");
        input.setRequestPath("/app/rule-query/api/rule/{id}");
        input.setServiceName("rule-query");
        change.accept(input);
        return input;
    }

    private static ApiModifyDomainServiceInput modifyInput(Long apiId, Consumer<ApiModifyDomainServiceInput> change) {
        ApiModifyDomainServiceInput input = new ApiModifyDomainServiceInput();
        input.setApiId(apiId);
        input.setApiIdentification("API0000009");
        input.setApiName("룰 조회");
        input.setHttpMethod("GET");
        input.setRequestPath("/app/rule-query/api/rule/{id}");
        input.setServiceName("rule-query");
        change.accept(input);
        return input;
    }

    private static ApiCancelDomainServiceInput cancelInput(Long apiId) {
        ApiCancelDomainServiceInput input = new ApiCancelDomainServiceInput();
        input.setApiId(apiId);
        return input;
    }

    private static Api cancelled(Api api) {
        api.setCancelYn("Y");
        return api;
    }

    private static void assertRejected(Mono<?> result, ErrorInfo errorInfo, String message) {
        assertThatThrownBy(result::block)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.getErrorInfo()).isEqualTo(errorInfo))
                .hasMessage(errorInfo.getMessage() + " - " + message);
    }

    /* ===== 입력값 검증 ===== */

    static Stream<Arguments> missingInputs() {
        return Stream.of(
                Arguments.of("라우트 식별자", registerInput(i -> i.setApiIdentification(null)), modifyInput(1L, i -> i.setApiIdentification(null))),
                Arguments.of("라우트 이름", registerInput(i -> i.setApiName(" ")), modifyInput(1L, i -> i.setApiName(" "))),
                Arguments.of("HTTP 메서드", registerInput(i -> i.setHttpMethod("")), modifyInput(1L, i -> i.setHttpMethod(""))),
                Arguments.of("요청 경로", registerInput(i -> i.setRequestPath(null)), modifyInput(1L, i -> i.setRequestPath(null))),
                Arguments.of("서비스 이름", registerInput(i -> i.setServiceName(null)), modifyInput(1L, i -> i.setServiceName(null))));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("등록과 수정: 필수 칸이 없거나 비면 0001과 칸 이름. 잠금과 조회를 하지 않음")
    @MethodSource("missingInputs")
    void 필수값_누락(String field, ApiRegisterDomainServiceInput registerInput, ApiModifyDomainServiceInput modifyInput) {
        assertRejected(apiDomainService.register(registerInput), ErrorInfo.ERROR_0001, field);
        assertRejected(apiDomainService.modify(modifyInput), ErrorInfo.ERROR_0001, field);
        assertThat(table.calls).isEmpty();
    }

    @Test
    @DisplayName("수정과 취소: 번호가 없거나 0이면 0001. 잠금과 조회를 하지 않음")
    void 번호_누락() {
        for (Long apiId : new Long[]{null, 0L}) {
            assertRejected(apiDomainService.modify(modifyInput(apiId, i -> { })), ErrorInfo.ERROR_0001, "라우트 번호");
            assertRejected(apiDomainService.cancel(cancelInput(apiId)), ErrorInfo.ERROR_0001, "라우트 번호");
        }
        assertThat(table.calls).isEmpty();
    }

    static Stream<Arguments> wrongFormats() {
        String longPath = "/app/rule-query/" + "a".repeat(240);
        return Stream.of(
                Arguments.of("식별자", registerInput(i -> i.setApiIdentification("API1")), "api_identification이 API와 숫자 7자리가 아님"),
                Arguments.of("메서드", registerInput(i -> i.setHttpMethod("FOO")), "http_method가 ALL이나 표준 메서드가 아님"),
                Arguments.of("서비스 이름", registerInput(i -> i.setServiceName("api-gateway")), "service_name에 쓸 수 없는 값"),
                Arguments.of("다른 서비스의 경로", registerInput(i -> i.setRequestPath("/app/rule/api")),
                        "request_path가 /app/<service_name>/으로 시작하지 않음"),
                Arguments.of("경로의 글자", registerInput(i -> i.setRequestPath("/app/rule-query/a b")),
                        "request_path에 쓸 수 없는 글자나 빈 칸이 있음"),
                Arguments.of("이름 201자", registerInput(i -> i.setApiName("가".repeat(201))), "api_name이 200자를 넘음"),
                Arguments.of("경로 256자", registerInput(i -> i.setRequestPath(longPath)), "request_path가 255자를 넘음"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("형식이 적재 규칙에 맞지 않거나 칸 길이를 넘으면 0003. 잠금과 조회를 하지 않음")
    @MethodSource("wrongFormats")
    void 형식_오류(String name, ApiRegisterDomainServiceInput input, String message) {
        assertRejected(apiDomainService.register(input), ErrorInfo.ERROR_0003, message);
        assertRejected(apiDomainService.modify(modifyInput(1L, modify -> {
            modify.setApiIdentification(input.getApiIdentification());
            modify.setApiName(input.getApiName());
            modify.setHttpMethod(input.getHttpMethod());
            modify.setRequestPath(input.getRequestPath());
            modify.setServiceName(input.getServiceName());
        })), ErrorInfo.ERROR_0003, message);
        assertThat(table.calls).isEmpty();
    }

    @Test
    @DisplayName("이름 200자와 경로 255자는 받음")
    void 길이_경계() {
        ApiRegisterDomainServiceInput input = registerInput(i -> {
            i.setApiName("가".repeat(200));
            i.setRequestPath("/app/rule-query/" + "a".repeat(239));
        });
        assertThat(input.getRequestPath()).hasSize(255);

        assertThat(apiDomainService.register(input).block().getApiId()).isEqualTo(100L);
    }

    /* ===== 거래정합성 검증 ===== */

    static Stream<Arguments> conflicts() {
        return Stream.of(
                Arguments.of("같은 식별자", row(9, "GET", "/app/rule/api/x", "rule"), "이미 등록된 API - API0000009"),
                Arguments.of("변수 이름만 다른 경로", row(3, "GET", "/app/rule-query/api/rule/{no}", "rule-query"),
                        "이미 등록된 API - GET /app/rule-query/api/rule/{id}"),
                Arguments.of("같은 식별자와 같은 경로", row(9, "GET", "/app/rule-query/api/rule/{id}", "rule-query"), "이미 등록된 API - API0000009"),
                Arguments.of("같은 서비스가 서비스 단위로 있음", serviceRow(3, "rule-query"), "서비스 단위와 API 단위가 섞임 - rule-query"),
                Arguments.of("같은 식별자이고 서비스 단위", row(9, "ALL", "/app/rule-query/**", "rule-query"),
                        "이미 등록된 API - API0000009"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("활성 행과 함께 둘 수 없으면 0002이고 저장하지 않음. 문구에는 입력값을 적고, 여러 개가 걸리면 식별자, 메서드와 경로, 등록 방식 순으로 하나만 알림. 그 행이 취소됐으면 저장함")
    @MethodSource("conflicts")
    void 함께_둘_수_없음(String name, Api existing, String message) {
        table.rows.add(existing);
        table.rows.add(row(5, "GET", "/app/portfolio/api/x", "portfolio"));

        assertRejected(apiDomainService.register(registerInput(i -> { })), ErrorInfo.ERROR_0002, message);
        assertRejected(apiDomainService.modify(modifyInput(5L, i -> { })), ErrorInfo.ERROR_0002, message);
        assertThat(table.calls).doesNotContain("저장");
        assertThat(table.rows.get(1).getServiceName()).isEqualTo("portfolio");

        cancelled(existing);
        assertThat(apiDomainService.modify(modifyInput(5L, i -> { })).block().getApiId()).isEqualTo(5L);
    }

    @Test
    @DisplayName("이미 있는 행의 형식이 틀려도(SQL로 직접 넣은 경우) 그 행의 값과 비교하다 멈추지 않음")
    void 틀린_행이_있음() {
        Api broken = row(3, "GET", null, null);
        broken.setHttpMethod(null);
        table.rows.add(broken);

        assertThat(apiDomainService.register(registerInput(i -> { })).block().getApiId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("형식이 틀린 활성 행과는 메서드와 경로가 글자까지 같은지만 봄: 같으면 0002, 식별자나 등록 방식만 겹치면 저장함")
    void 틀린_행과_겹침() {
        Api broken = row(9, "GET", "/app/rule-query/api/rule/{id}", "RULE");
        table.rows.add(broken);
        table.rows.add(row(5, "GET", "/app/portfolio/api/x", "portfolio"));
        String message = "이미 등록된 API - GET /app/rule-query/api/rule/{id}";

        assertRejected(apiDomainService.register(registerInput(i -> { })), ErrorInfo.ERROR_0002, message);
        assertRejected(apiDomainService.modify(modifyInput(5L, i -> { })), ErrorInfo.ERROR_0002, message);
        assertThat(table.calls).doesNotContain("저장");

        broken.setRequestPath("/app/rule-query/api/rule/{no}");
        assertThat(apiDomainService.register(registerInput(i -> { })).block().getApiId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("수정: 자신과는 겹쳐도 되고, 한 서비스의 하나뿐인 행은 등록 방식도 바꿀 수 있음")
    void 자신과는_비교하지_않음() {
        table.rows.add(row(9, "GET", "/app/rule-query/api/rule/{id}", "rule-query"));

        assertThat(apiDomainService.modify(modifyInput(9L, i -> i.setApiName("새 이름"))).block().getApiName()).isEqualTo("새 이름");
        apiDomainService.modify(modifyInput(9L, i -> {
            i.setHttpMethod("ALL");
            i.setRequestPath("/app/rule-query/**");
        })).block();

        assertThat(table.rows.get(0).getHttpMethod()).isEqualTo("ALL");
    }

    @Test
    @DisplayName("수정과 취소: 없는 번호와 이미 취소된 번호는 0002이고 저장하지 않음")
    void 없거나_취소된_번호() {
        table.rows.add(serviceRow(1, "bond-order"));
        table.rows.add(cancelled(serviceRow(2, "portfolio")));

        assertRejected(apiDomainService.modify(modifyInput(3L, i -> { })), ErrorInfo.ERROR_0002, "등록되지 않은 API");
        assertRejected(apiDomainService.cancel(cancelInput(3L)), ErrorInfo.ERROR_0002, "등록되지 않은 API");
        assertRejected(apiDomainService.modify(modifyInput(2L, i -> { })), ErrorInfo.ERROR_0002, "이미 취소된 API");
        assertRejected(apiDomainService.cancel(cancelInput(2L)), ErrorInfo.ERROR_0002, "이미 취소된 API");
        assertThat(table.calls).doesNotContain("저장");
    }

    @Test
    @DisplayName("수정과 취소: cancel_yn이 비었거나 다른 값인 행(SQL로 직접 넣은 경우)은 0002이고 저장하지 않음")
    void 활성이_아닌_행() {
        table.rows.add(serviceRow(1, "bond-order"));
        table.rows.add(serviceRow(2, "portfolio"));
        table.rows.add(serviceRow(3, "rule"));

        for (String cancelYn : new String[]{null, "", "n"}) {
            table.rows.get(2).setCancelYn(cancelYn);
            assertRejected(apiDomainService.modify(modifyInput(3L, i -> { })), ErrorInfo.ERROR_0002, "활성 상태가 아닌 API");
            assertRejected(apiDomainService.cancel(cancelInput(3L)), ErrorInfo.ERROR_0002, "활성 상태가 아닌 API");
        }
        assertThat(table.calls).doesNotContain("저장");
    }

    @Test
    @DisplayName("취소: 마지막 활성 행은 0002, 둘 중 하나는 취소됨")
    void 마지막_활성_행() {
        table.rows.add(serviceRow(1, "bond-order"));
        table.rows.add(serviceRow(2, "portfolio"));

        ApiCancelDomainServiceOutput output = apiDomainService.cancel(cancelInput(1L)).block();
        assertThat(output.getApiId()).isEqualTo(1L);
        assertThat(table.rows.get(0).getCancelYn()).isEqualTo("Y");

        assertRejected(apiDomainService.cancel(cancelInput(2L)), ErrorInfo.ERROR_0002, "마지막 API는 취소할 수 없음");
        assertThat(table.rows.get(1).getCancelYn()).isEqualTo("N");
    }

    /* ===== 순서와 출력값 ===== */

    @Test
    @DisplayName("등록, 수정, 취소 모두 잠금을 첫 조회보다 먼저 하고, 저장은 마지막에 한 번 함")
    void 잠금_조회_저장_순서() {
        table.rows.add(serviceRow(1, "bond-order"));

        ApiRegisterDomainServiceOutput registered = apiDomainService.register(registerInput(i -> { })).block();
        assertCalls();
        ApiModifyDomainServiceOutput modified = apiDomainService.modify(modifyInput(1L, i -> {
            i.setApiIdentification("API0000008");
            i.setRequestPath("/app/portfolio/api/x");
            i.setServiceName("portfolio");
        })).block();
        assertCalls();
        ApiCancelDomainServiceOutput cancelled = apiDomainService.cancel(cancelInput(1L)).block();
        assertCalls();

        assertThat(registered.getApiId()).isEqualTo(100L);
        assertThat(registered.getApiIdentification()).isEqualTo("API0000009");
        assertThat(registered.getApiName()).isEqualTo("룰 조회");
        assertThat(modified.getApiIdentification()).isEqualTo("API0000008");
        assertThat(cancelled.getApiIdentification()).isEqualTo("API0000008");
        assertThat(table.rows).extracting(Api::getCancelYn).containsExactly("Y", "N");
    }

    private void assertCalls() {
        assertThat(table.calls).startsWith("잠금").endsWith("저장");
        assertThat(table.calls.subList(1, table.calls.size() - 1)).isNotEmpty().containsOnly("조회");
        table.calls.clear();
    }

    /* ===== 목록 조회 ===== */

    @Test
    @DisplayName("건수가 없거나 0이면 0001 오류 신호이고 조회하지 않음")
    void 목록_조회_건수_없음() {
        Mono<ApiScrollDomainServiceOutput> result = apiDomainService.scroll(new ApiScrollDomainServiceInput());

        assertThatThrownBy(result::block).isInstanceOfSatisfying(DomainException.class, e -> {
            assertThat(e.getErrorInfo()).isEqualTo(ErrorInfo.ERROR_0001);
            assertThat(e.getMessage()).endsWith(" - 페이지사이즈");
        });
        assertThat(table.calls).isEmpty();
    }
}
