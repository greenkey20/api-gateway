-- 참고 초안: 개발 서버 설정 파일의 라우트 30개를 tagw.apis에 서비스 단위 행으로 입력 (ADR-036, ADR-039).
-- 작성과 실행은 사용자가 함. 실행 전에 <로그인 아이디>를 실행하는 사람의 로그인 아이디로 바꿈.
-- 활성 행이 이미 있으면 유일 인덱스(apis_ux01)에 걸려 전체가 취소됨 → 두 번 실행해도 행이 늘지 않음.
-- COMMIT은 주석으로 둠 → 파일 전체를 실행해도 저장되지 않음.
-- api_name은 관리 화면에 표시할 이름임. 지금은 서비스 이름과 같게 둠.

BEGIN;

INSERT INTO tagw.apis (api_identification, api_name, http_method, request_path, service_name,
                       cancel_yn, created_by, created_at, last_modified_by, last_modified_at)
SELECT v.api_identification, v.api_name, v.http_method, v.request_path, v.service_name,
       'N', '<로그인 아이디>', now() AT TIME ZONE 'Asia/Seoul', '<로그인 아이디>', now() AT TIME ZONE 'Asia/Seoul'
FROM (VALUES
    ('API0000001', 'bond-order', 'ALL', '/app/bond-order/**', 'bond-order'),
    ('API0000002', 'bond-market-making-order', 'ALL', '/app/bond-market-making-order/**', 'bond-market-making-order'),
    ('API0000003', 'bond-execution-result-query', 'ALL', '/app/bond-execution-result-query/**', 'bond-execution-result-query'),
    ('API0000004', 'bond-algorithm', 'ALL', '/app/bond-algorithm/**', 'bond-algorithm'),
    ('API0000005', 'bond-algorithm-query', 'ALL', '/app/bond-algorithm-query/**', 'bond-algorithm-query'),
    ('API0000006', 'batch-scheduler', 'ALL', '/app/batch-scheduler/**', 'batch-scheduler'),
    ('API0000007', 'algorithm-simulator', 'ALL', '/app/algorithm-simulator/**', 'algorithm-simulator'),
    ('API0000008', 'common', 'ALL', '/app/common/**', 'common'),
    ('API0000009', 'common-query', 'ALL', '/app/common-query/**', 'common-query'),
    ('API0000010', 'data-management', 'ALL', '/app/data-management/**', 'data-management'),
    ('API0000011', 'data-management-query', 'ALL', '/app/data-management-query/**', 'data-management-query'),
    ('API0000012', 'market-indicator-management', 'ALL', '/app/market-indicator-management/**', 'market-indicator-management'),
    ('API0000013', 'market-indicator-management-query', 'ALL', '/app/market-indicator-management-query/**', 'market-indicator-management-query'),
    ('API0000014', 'risk-management', 'ALL', '/app/risk-management/**', 'risk-management'),
    ('API0000015', 'risk-management-query', 'ALL', '/app/risk-management-query/**', 'risk-management-query'),
    ('API0000016', 'portfolio', 'ALL', '/app/portfolio/**', 'portfolio'),
    ('API0000017', 'portfolio-query', 'ALL', '/app/portfolio-query/**', 'portfolio-query'),
    ('API0000018', 'rule', 'ALL', '/app/rule/**', 'rule'),
    ('API0000019', 'rule-query', 'ALL', '/app/rule-query/**', 'rule-query'),
    ('API0000020', 'kill-switch-order', 'ALL', '/app/kill-switch-order/**', 'kill-switch-order'),
    ('API0000021', 'kill-switch-order-query', 'ALL', '/app/kill-switch-order-query/**', 'kill-switch-order-query'),
    ('API0000022', 'krx-bond-interface', 'ALL', '/app/krx-bond-interface/**', 'krx-bond-interface'),
    ('API0000023', 'krx-bond-interface-query', 'ALL', '/app/krx-bond-interface-query/**', 'krx-bond-interface-query'),
    ('API0000024', 'fix-engine-interface', 'ALL', '/app/fix-engine-interface/**', 'fix-engine-interface'),
    ('API0000025', 'fix-engine-interface-query', 'ALL', '/app/fix-engine-interface-query/**', 'fix-engine-interface-query'),
    ('API0000026', 'legacy-interface', 'ALL', '/app/legacy-interface/**', 'legacy-interface'),
    ('API0000027', 'derivative-order', 'ALL', '/app/derivative-order/**', 'derivative-order'),
    ('API0000028', 'derivative-execution-result-query', 'ALL', '/app/derivative-execution-result-query/**', 'derivative-execution-result-query'),
    ('API0000029', 'websocket', 'ALL', '/app/websocket/**', 'websocket'),
    ('API0000030', 'krx-bond-market-data-socket', 'ALL', '/app/krx-bond-market-data-socket/**', 'krx-bond-market-data-socket')
) AS v (api_identification, api_name, http_method, request_path, service_name);

-- 여기까지 실행하고 건수를 봄. 30이면 COMMIT, 다르면 ROLLBACK을 따로 실행함
SELECT count(*) FROM tagw.apis WHERE cancel_yn = 'N';

-- COMMIT;

-- 되돌리기: UPDATE tagw.apis SET cancel_yn = 'Y', last_modified_by = '<로그인 아이디>', last_modified_at = now() AT TIME ZONE 'Asia/Seoul'
--           WHERE cancel_yn = 'N' AND http_method = 'ALL';
