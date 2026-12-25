-- 참고 초안: tagw 표 3개의 등록/수정 기록 칼럼 설명을 고침 (ADR-002).
--   시각: "앱에서 UTC 저장" -> "한국 시각" (저장하는 시각을 기존 서비스의 표와 맞추기로 함)
--   등록자, 최종 수정자: "사번" -> "로그인 아이디" (값은 users.user_defined_field)
-- 표의 모양과 자료는 바뀌지 않음 (COMMENT만 바꿈). 다시 실행해도 결과가 같음.
-- 작성과 실행은 사용자가 함.

BEGIN;

COMMENT ON COLUMN tagw.apis.created_by IS '등록자의 로그인 아이디';
COMMENT ON COLUMN tagw.apis.created_at IS '등록 시각 (timestamp, 한국 시각)';
COMMENT ON COLUMN tagw.apis.last_modified_by IS '최종 수정자의 로그인 아이디';
COMMENT ON COLUMN tagw.apis.last_modified_at IS '최종 수정 시각 (timestamp, 한국 시각)';
COMMENT ON COLUMN tagw.api_authorities.created_by IS '등록자의 로그인 아이디';
COMMENT ON COLUMN tagw.api_authorities.created_at IS '등록 시각 (한국 시각)';
COMMENT ON COLUMN tagw.api_authorities.last_modified_by IS '최종 수정자의 로그인 아이디';
COMMENT ON COLUMN tagw.api_authorities.last_modified_at IS '최종 수정 시각 (한국 시각)';
COMMENT ON COLUMN tagw.api_policies.created_by IS '등록자의 로그인 아이디';
COMMENT ON COLUMN tagw.api_policies.created_at IS '등록 시각 (한국 시각)';
COMMENT ON COLUMN tagw.api_policies.last_modified_by IS '최종 수정자의 로그인 아이디';
COMMENT ON COLUMN tagw.api_policies.last_modified_at IS '최종 수정 시각 (한국 시각)';

COMMIT;
