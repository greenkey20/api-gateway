package com.tradegene.api_gateway.commandservice.domain.service;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.code.RouteSourceCode;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import org.springframework.web.util.pattern.PatternParseException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * API 목록(tagw.apis의 활성 행)을 읽어 검증하고 라우트로 바꿔 메모리 목록에 반영함. 하나라도 틀리면 전체를 거절함 (ADR-036).
 * 행의 모양은 두 가지뿐이고 한 서비스에는 한 가지만 둠
 * - 서비스 단위: 메서드 ALL, 경로 /app/<서비스>/**
 * - API 단위: 표준 메서드 1개, 경로 /app/<서비스>/ 아래의 경로 1개. 칸은 글자 또는 {변수}
 * 경로가 늘 /app/<서비스>/로 시작하므로 DB 값으로 게이트웨이의 예약 경로나 클러스터 밖 주소로 가는 라우트를 만들 수 없음.
 */
@Component
public class RouteDomainService {

    private static final Set<String> STANDARD_METHODS = Arrays.stream(HttpMethod.values())
            .map(HttpMethod::name).collect(Collectors.toUnmodifiableSet());

    private static final Pattern API_IDENTIFICATION = Pattern.compile("API[0-9]{7}");

    // 주소(http://<서비스>:8000)의 호스트로 쓰는 값 → 쿠버네티스 서비스 이름 규칙
    private static final Pattern SERVICE_NAME = Pattern.compile("[a-z]([a-z0-9-]{0,61}[a-z0-9])?");

    // 게이트웨이 자신에게 가는 이름. 라우트로 두면 앞 두 칸을 뗀 경로가 자기 예약 경로로 들어옴
    private static final Set<String> OWN_NAMES = Set.of("localhost", "api-gateway");

    // 앞 두 칸 뒤의 경로. '.'만으로 된 칸은 상위 경로로 바뀔 수 있어 받지 않음
    private static final Pattern API_PATH =
            Pattern.compile("(/((?!\\.{1,2}(/|$))[A-Za-z0-9._~-]+|\\{[A-Za-z_][A-Za-z0-9_]*\\}))+");

    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{[^}]*\\}");

    // 오류 문구가 끝없이 길어지지 않게 앞의 몇 건만 적음
    private static final int MAX_REPORTED = 20;

    private final ApiReader apiReader;

    private final RouteCacheStore routeCacheStore;

    private final RouteSourceCode routeSource;

    private final Duration loadTimeout;

    public RouteDomainService(ApiReader apiReader, RouteCacheStore routeCacheStore, RouteSourceCode routeSource,
            @Value("${gateway.route.load-timeout}") Duration loadTimeout) {
        this.apiReader = apiReader;
        this.routeCacheStore = routeCacheStore;
        this.routeSource = routeSource;
        this.loadTimeout = loadTimeout;
    }

    /**
     * 메모리 목록을 바꾸거나(database) 설정 파일의 라우트와 비교하고(compare), DB에서 만든 라우트를 돌려줌.
     * - 실패하면 오류 신호로 끝나고 메모리 목록은 이전 그대로임
     * - RouteService만 부름: 겹쳐 부르는 것과 원천이 properties인 경우는 거기서 막음
     */
    public Mono<RouteLoadDomainServiceOutput> load() {
        /* =================================================================
         * 2. 선조회
         * ================================================================= */
        // 제한 시간은 조회에만 걸어 교체 도중에 끊기지 않게 함. 교체는 스레드를 막을 수 있어 이벤트 루프 밖에서 함
        return apiReader.findByCancelYn(Code.NO)
                .collectList()
                .timeout(loadTimeout)
                .publishOn(Schedulers.boundedElastic())
                .map(this::_apply);
    }

    private RouteLoadDomainServiceOutput _apply(List<Api> apis) {
        /* =================================================================
         * 3. 거래정합성 검증
         * ================================================================= */
        _validRows(apis);

        /* =================================================================
         * 4. 컴포넌트 호출
         * ================================================================= */
        List<RouteLoadDomainServiceOutput.Row> routes = _setRoutes(apis);
        if (routeSource == RouteSourceCode.COMPARE) {
            routeCacheStore.compare(routes);
        } else {
            routeCacheStore.replace(routes);
        }

        /* =================================================================
         * 5. 출력값 조립
         * ================================================================= */
        return _setLoadDomainServiceOutput(routes);
    }

    // 문구에는 행 번호만 적음: 틀린 칸의 값에는 줄바꿈 등 로그를 깨뜨리는 글자가 있을 수 있음
    private void _validRows(List<Api> apis) {
        if (apis.isEmpty()) {
            throw new DomainException(ErrorInfo.ERROR_1008, "등록된 API가 없음");
        }

        List<String> violations = new ArrayList<>();
        Map<String, Long> identifications = new HashMap<>();
        Map<String, Long> paths = new HashMap<>();
        Map<String, Api> services = new HashMap<>();
        for (Api api : apis) {
            String violation = _rowViolation(api);
            if (violation != null) {
                violations.add("id=" + api.getApiId() + " " + violation);
                continue;
            }
            Long sameIdentification = identifications.putIfAbsent(api.getApiIdentification(), api.getApiId());
            if (sameIdentification != null) {
                violations.add("id=" + api.getApiId() + " api_identification이 id=" + sameIdentification + "과 겹침");
            }
            // 변수 이름만 다른 경로는 같은 요청에 맞으므로 같은 경로로 봄
            String path = api.getHttpMethod() + " " + PATH_VARIABLE.matcher(api.getRequestPath()).replaceAll("{}");
            Long samePath = paths.putIfAbsent(path, api.getApiId());
            if (samePath != null) {
                violations.add("id=" + api.getApiId() + " 메서드와 경로가 id=" + samePath + "과 겹침");
            }
            Api sameService = services.putIfAbsent(api.getServiceName(), api);
            if (sameService != null && _isServiceUnit(sameService) != _isServiceUnit(api)) {
                violations.add("id=" + api.getApiId() + " 서비스 단위와 API 단위가 섞임 (id=" + sameService.getApiId() + ")");
            }
        }

        if (!violations.isEmpty()) {
            String reported = violations.stream().limit(MAX_REPORTED).collect(Collectors.joining(", "));
            throw new DomainException(ErrorInfo.ERROR_1008, "잘못된 행 " + violations.size() + "건: " + reported);
        }
    }

    // 한 행만 보고 알 수 있는 잘못. 없으면 null
    private String _rowViolation(Api api) {
        if (!_matches(API_IDENTIFICATION, api.getApiIdentification())) {
            return "api_identification이 API와 숫자 7자리가 아님";
        }
        if (!_matches(SERVICE_NAME, api.getServiceName()) || OWN_NAMES.contains(api.getServiceName())) {
            return "service_name에 쓸 수 없는 값";
        }
        String prefix = "/app/" + api.getServiceName();
        if (api.getRequestPath() == null || !api.getRequestPath().startsWith(prefix + "/")) {
            return "request_path가 /app/<service_name>/으로 시작하지 않음";
        }
        String path = api.getRequestPath().substring(prefix.length());
        if (_isServiceUnit(api)) {
            return path.equals("/**") ? null : "http_method가 ALL이면 request_path는 /app/<service_name>/**이어야 함";
        }
        if (api.getHttpMethod() == null || !STANDARD_METHODS.contains(api.getHttpMethod())) {
            return "http_method가 ALL이나 표준 메서드가 아님";
        }
        if (!_matches(API_PATH, path)) {
            return "request_path에 쓸 수 없는 글자나 빈 칸이 있음";
        }
        try {
            PathPatternParser.defaultInstance.parse(api.getRequestPath());
            return null;
        } catch (PatternParseException e) {
            return "request_path가 경로 문법에 맞지 않음 (같은 변수 이름을 두 번 쓴 경우 등)";
        }
    }

    private boolean _matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    private boolean _isServiceUnit(Api api) {
        return Code.HTTP_METHOD_ALL.equals(api.getHttpMethod());
    }

    // 게이트웨이는 순서대로 처음 맞는 라우트를 씀 → 구체적인 경로를 앞에 둠 (/scroll이 /{id}보다 먼저).
    // 구체적인 정도가 같으면 경로 글자, 메서드 순 → DB가 돌려준 순서와 관계없이 늘 같은 라우트가 골라짐
    private List<RouteLoadDomainServiceOutput.Row> _setRoutes(List<Api> apis) {
        Map<Api, PathPattern> patterns = new IdentityHashMap<>();
        apis.forEach(api -> patterns.put(api, PathPatternParser.defaultInstance.parse(api.getRequestPath())));
        List<Api> sorted = apis.stream()
                .sorted(Comparator.comparing((Api api) -> patterns.get(api), PathPattern.SPECIFICITY_COMPARATOR)
                        .thenComparing(Api::getRequestPath)
                        .thenComparing(Api::getHttpMethod))
                .toList();

        List<RouteLoadDomainServiceOutput.Row> grid = new ArrayList<>();
        for (Api api : sorted) {
            RouteLoadDomainServiceOutput.Row row = new RouteLoadDomainServiceOutput.Row();
            row.setRouteId(_isServiceUnit(api) ? api.getServiceName() : api.getServiceName() + "." + api.getApiIdentification());
            row.setHttpMethod(api.getHttpMethod());
            row.setRequestPath(api.getRequestPath());
            row.setServiceName(api.getServiceName());
            row.setOrder(grid.size());
            grid.add(row);
        }
        return grid;
    }

    private RouteLoadDomainServiceOutput _setLoadDomainServiceOutput(List<RouteLoadDomainServiceOutput.Row> routes) {
        RouteLoadDomainServiceOutput output = new RouteLoadDomainServiceOutput();
        output.setGrid(routes);
        return output;
    }
}
