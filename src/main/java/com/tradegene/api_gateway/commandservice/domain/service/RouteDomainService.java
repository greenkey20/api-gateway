package com.tradegene.api_gateway.commandservice.domain.service;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiReader;
import com.tradegene.api_gateway.commandservice.application.ports.out.RouteCacheStore;
import com.tradegene.api_gateway.commandservice.application.ports.out.RouteReader;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.dto.RouteLoadDomainServiceOutput;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import org.springframework.web.util.pattern.PatternParseException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * API 목록(tagw.apis의 활성 행)을 읽어 검증하고 라우트로 바꿔 메모리 목록에 반영함. 하나라도 틀리면 전체를 거절함 (ADR-036).
 * 행의 모양은 두 가지뿐이고 한 서비스에는 한 가지만 둠
 * - 서비스 단위: 메서드 ALL, 경로 /app/<서비스>/**
 * - API 단위: 표준 메서드 1개, 경로 /app/<서비스>/ 아래의 경로 1개. 칸은 글자 또는 {변수}
 * 경로가 늘 /app/<서비스>/로 시작하므로 DB 값으로 게이트웨이의 예약 경로나 클러스터 밖 주소로 가는 라우트를 만들 수 없음.
 */
@Slf4j
@Component
@RequiredArgsConstructor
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

    // 앞 두 칸(/app/<서비스>)을 떼는 필터 하나뿐 → 라우트 필터가 인증 뒤에 신원 헤더를 다시 넣을 수 없음
    private static final String STRIP_SERVICE_PREFIX = "StripPrefix=2";

    private static final String SERVICE_PORT = ":8000";

    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{[^}]*\\}");

    // 오류 문구가 끝없이 길어지지 않게 앞의 몇 건만 적음
    private static final int MAX_REPORTED = 20;

    private final ApiReader apiReader;
    private final RouteReader routeReader;
    private final RouteCacheStore routeCacheStore;

    @Value("${gateway.route.source}")
    private String routeSource;

    @Value("${gateway.route.load-timeout}")
    private Duration loadTimeout;

    /**
     * 메모리 목록을 바꾸거나(database) 설정 파일의 라우트와 비교하고(compare), DB에서 만든 라우트를 돌려줌.
     * - 실패하면 오류 신호로 끝나고 메모리 목록은 이전 그대로임. RouteService의 전체 제한 시간이 교체 도중에 끝나면 새 목록일 수 있고 다음 주기가 바로잡음 (ADR-040)
     * - RouteService만 부름: 겹쳐 부르는 것과 원천이 properties인 경우는 거기서 막음
     */
    public Mono<RouteLoadDomainServiceOutput> load() {
        /* =================================================================
         * 2. 선조회
         * ================================================================= */
        // 여기의 제한 시간은 조회에만 걸림. 교체는 스레드를 막을 수 있어 이벤트 루프 밖에서 함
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
        if (Code.ROUTE_SOURCE_COMPARE.equals(routeSource)) {
            _validSameAsProperties(routes);
        } else {
            routeCacheStore.replace(routes);
        }

        /* =================================================================
         * 5. 출력값 조립
         * ================================================================= */
        return _setLoadDomainServiceOutput(routes);
    }

    /** 문구에는 행 번호만 적음: 틀린 칸의 값에는 줄바꿈 등 로그를 깨뜨리는 글자가 있을 수 있음 */
    private void _validRows(List<Api> apis) {
        if (apis.isEmpty()) {
            throw new DomainException(ErrorInfo.ERROR_1008, "등록된 API가 없음");
        }

        List<String> violations = new ArrayList<>();
        Map<String, Api> seen = new HashMap<>();
        for (Api api : apis) {
            String violation = findFormatViolation(api);
            if (violation != null) {
                violations.add("id=" + api.getApiId() + " " + violation);
                continue;
            }
            for (String conflict : _conflicts(api, seen)) {
                violations.add("id=" + api.getApiId() + " " + conflict);
            }
        }

        if (!violations.isEmpty()) {
            String reported = violations.stream().limit(MAX_REPORTED).collect(Collectors.joining(", "));
            throw new DomainException(ErrorInfo.ERROR_1008, "잘못된 행 " + violations.size() + "건: " + reported);
        }
    }

    /** 앞에서 본 행(seen)과 함께 둘 수 없는 이유를 모두 찾고, 이 행도 본 행에 더함 */
    private List<String> _conflicts(Api api, Map<String, Api> seen) {
        List<String> conflicts = new ArrayList<>();
        Api sameIdentification = _findSameIdentification(api, seen);
        if (sameIdentification != null) {
            conflicts.add("api_identification이 id=" + sameIdentification.getApiId() + "과 겹침");
        }
        Api samePath = _findSamePath(api, seen);
        if (samePath != null) {
            conflicts.add("메서드와 경로가 id=" + samePath.getApiId() + "과 겹침");
        }
        Api mixedUnit = _findMixedUnit(api, seen);
        if (mixedUnit != null) {
            conflicts.add("서비스 단위와 API 단위가 섞임 (id=" + mixedUnit.getApiId() + ")");
        }
        return conflicts;
    }

    /** 앞에서 본 행 가운데 식별자가 같은 행. 없으면 null이고 이 행을 본 행에 더함 (아래 두 메서드도 같음) */
    private Api _findSameIdentification(Api api, Map<String, Api> seen) {
        return seen.putIfAbsent("api_identification " + api.getApiIdentification(), api);
    }

    /** 메서드와 경로가 같은 행. 변수 이름만 다른 경로는 같은 요청에 맞으므로 같은 경로로 봄 */
    private Api _findSamePath(Api api, Map<String, Api> seen) {
        String path = PATH_VARIABLE.matcher(api.getRequestPath()).replaceAll("{}");
        return seen.putIfAbsent("request_path " + api.getHttpMethod() + " " + path, api);
    }

    /** 같은 서비스인데 등록 방식(서비스 단위, API 단위)이 다른 행 */
    private Api _findMixedUnit(Api api, Map<String, Api> seen) {
        Api sameService = seen.putIfAbsent("service_name " + api.getServiceName(), api);
        return sameService != null && _isServiceUnit(sameService) != _isServiceUnit(api) ? sameService : null;
    }

    /** 한 행만 보고 알 수 있는 잘못. 없으면 null. 저장할 때(ApiDomainService)도 같은 규칙을 씀 */
    public String findFormatViolation(Api api) {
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

    /**
     * 저장할 행이 이미 있는 활성 행(others, 자신은 뺌)과 함께 둘 수 없는 이유 하나와 입력값. 없으면 null.
     * 형식이 틀린 행(SQL로 직접 넣은 경우)은 메서드와 경로가 글자까지 같은지만 봄: 그대로 저장하면 유니크 인덱스(apis_ux01)가 거절함
     */
    public String findConflictViolation(Api api, List<Api> others) {
        Map<String, Api> seen = new HashMap<>();
        boolean sameAsBroken = false;
        for (Api other : others) {
            if (findFormatViolation(other) == null) {
                _conflicts(other, seen);
            } else if (api.getHttpMethod().equals(other.getHttpMethod()) && api.getRequestPath().equals(other.getRequestPath())) {
                sameAsBroken = true;
            }
        }
        if (_findSameIdentification(api, seen) != null) {
            return "이미 등록된 API - " + api.getApiIdentification();
        }
        if (_findSamePath(api, seen) != null || sameAsBroken) {
            return "이미 등록된 API - " + api.getHttpMethod() + " " + api.getRequestPath();
        }
        if (_findMixedUnit(api, seen) != null) {
            return "서비스 단위와 API 단위가 섞임 - " + api.getServiceName();
        }
        return null;
    }

    private boolean _matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    private boolean _isServiceUnit(Api api) {
        return Code.HTTP_METHOD_ALL.equals(api.getHttpMethod());
    }

    /**
     * 게이트웨이는 순서대로 처음 맞는 라우트를 씀 → 구체적인 경로를 앞에 둠 (/scroll이 /{id}보다 먼저).
     * 구체적인 정도가 같으면 경로 글자, 메서드 순 → DB가 돌려준 순서와 관계없이 늘 같은 라우트가 골라짐
     */
    private List<RouteLoadDomainServiceOutput.Row> _setRoutes(List<Api> apis) {
        Map<Api, PathPattern> patterns = new IdentityHashMap<>();
        apis.forEach(api -> patterns.put(api, PathPatternParser.defaultInstance.parse(api.getRequestPath())));
        List<Api> sorted = apis.stream()
                .sorted(Comparator.comparing((Api api) -> patterns.get(api), PathPattern.SPECIFICITY_COMPARATOR)
                        .thenComparing(Api::getRequestPath)
                        .thenComparing(Api::getHttpMethod))
                .toList();

        /* =================================================================
         * DTO 생성
         * ================================================================= */
        List<RouteLoadDomainServiceOutput.Row> grid = new ArrayList<>();

        /* =================================================================
         * DTO Setting
         * ================================================================= */
        for (Api api : sorted) {
            RouteLoadDomainServiceOutput.Row row = new RouteLoadDomainServiceOutput.Row();
            row.setRouteId(_isServiceUnit(api) ? api.getServiceName() : api.getServiceName() + "." + api.getApiIdentification());
            row.setPredicates(_setPredicates(api));
            row.setFilters(List.of(STRIP_SERVICE_PREFIX));
            row.setUri(URI.create("http://" + api.getServiceName() + SERVICE_PORT));
            row.setOrder(grid.size());
            grid.add(row);
        }

        /* =================================================================
         * DTO return
         * ================================================================= */
        return grid;
    }

    private List<String> _setPredicates(Api api) {
        String path = "Path=" + api.getRequestPath();
        return _isServiceUnit(api) ? List.of(path) : List.of(path, "Method=" + api.getHttpMethod());
    }

    /** 설정 파일의 라우트와 다르면 다른 점을 모두 적어 거절함 */
    private void _validSameAsProperties(List<RouteLoadDomainServiceOutput.Row> routes) {
        Map<String, RouteLoadDomainServiceOutput.Row> database = _byId(routes);
        Map<String, RouteLoadDomainServiceOutput.Row> properties = _byId(routeReader.findAll());

        List<String> differences = new ArrayList<>();
        TreeSet<String> ids = new TreeSet<>(database.keySet());
        ids.addAll(properties.keySet());
        for (String id : ids) {
            if (!properties.containsKey(id)) {
                differences.add(id + "(DB에만 있음)");
            } else if (!database.containsKey(id)) {
                differences.add(id + "(설정 파일에만 있음)");
            } else {
                String fields = _differentFields(database.get(id), properties.get(id));
                if (!fields.isEmpty()) {
                    differences.add(id + "(" + fields + " 다름)");
                }
            }
        }
        if (!differences.isEmpty()) {
            throw new DomainException(ErrorInfo.ERROR_1008,
                    "설정 파일의 라우트와 다름 " + differences.size() + "건: " + String.join(", ", differences));
        }
    }

    private Map<String, RouteLoadDomainServiceOutput.Row> _byId(List<RouteLoadDomainServiceOutput.Row> routes) {
        Map<String, RouteLoadDomainServiceOutput.Row> byId = new HashMap<>();
        for (RouteLoadDomainServiceOutput.Row route : routes) {
            if (byId.putIfAbsent(route.getRouteId(), route) != null) {
                throw new DomainException(ErrorInfo.ERROR_1008, "라우트 id가 겹침: " + route.getRouteId());
            }
        }
        return byId;
    }

    /** 순서값은 보지 않음: 설정 파일에는 순서값이 없고, 서비스 단위 라우트는 경로가 서로 겹치지 않음 */
    private String _differentFields(RouteLoadDomainServiceOutput.Row database, RouteLoadDomainServiceOutput.Row properties) {
        List<String> fields = new ArrayList<>();
        if (!Objects.equals(database.getPredicates(), properties.getPredicates())) {
            fields.add("predicates");
        }
        if (!Objects.equals(database.getFilters(), properties.getFilters())) {
            fields.add("filters");
        }
        if (!Objects.equals(database.getUri(), properties.getUri())) {
            fields.add("uri");
        }
        return String.join(" ", fields);
    }

    private RouteLoadDomainServiceOutput _setLoadDomainServiceOutput(List<RouteLoadDomainServiceOutput.Row> routes) {
        RouteLoadDomainServiceOutput output = new RouteLoadDomainServiceOutput();
        output.setGrid(routes);
        return output;
    }
}
