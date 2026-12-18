# P2-4 개발 서버 배포 요청 (인프라 전달용)

- 용도: 인프라 담당자께 보내는 슬랙 메시지. 보내는 일은 사용자가 함
- 보내기 전: `Dockerfile`·`Jenkinsfile` SVN 커밋 (메시지가 "커밋해 두었습니다"를 전제로 함)
- 보내는 메시지 = 1절 (2026-12-17 사용자 결정: Jenkins 잡·helm 템플릿·values-dev는 담당자가 기존 모듈과 같게 처리하므로 자세히 쓰지 않음)
- 2절 = 담당자가 물어볼 때 답할 참고 내용. 근거 = 기존 rule-query 템플릿(`k8s/helm/tradegene/tradegene-woori/templates/rule-query/`)·values-dev 칸 이름 (확인됨(소스), 값은 읽지 않음)
- 서명 키 Secret은 요청하지 않음 (ADR-023: 기존 MSA처럼 설정 파일에 둠)

## 1. 보내는 메시지

```
@<담당자> 전임님,
api_gateway 서비스를 SVN 커밋해 두었습니다(소스와 Jenkinsfile, Dockerfile).
개발 서버에 배포 부탁드립니다!
경로: tradegene_woori/api_gateway
```

## 2. 참고 (담당자가 물어보면)

1. Jenkins 잡 생성
   - SVN 경로 `tradegene_woori/api_gateway`, 모듈 폴더의 `Jenkinsfile` 사용 (기존 모듈과 같은 단계이고, starter 경로를 바꾸는 단계만 뺐습니다. 이 모듈은 tradegene-starter를 쓰지 않습니다)
   - 이미지 이름: `api_gateway_woori` (기존 꼴 그대로) → 배포 때 인프라가 `api_gateway`로 바꿈 (r16625 `SITE = ""`, 게이트웨이 전용 주소로 배포)
2. helm 템플릿 추가 (rule-query 템플릿을 복사해 이름만 바꾸시면 됩니다)
   - deployment·service·httproute, 이름 `api-gateway`
   - 이미지 경로: 기존 꼴대로 `.../api_gateway{suffix}:{version}`
   - 경로: `/app/api-gateway` (PathPrefix → 앞부분 제거 + `X-Forwarded-Prefix`, 기존과 같음)
   - 포트 8000, 검사 경로 `/metrics/health/readiness`·`liveness`, Prometheus 어노테이션도 기존과 같습니다
   - 환경 변수도 기존 템플릿 그대로 두셔도 됩니다 (지금은 `SPRING_PROFILES_ACTIVE`·`LOG_LEVEL`만 읽고, DB·Redis 값은 이후 기능에서 씁니다)
3. values-dev
   - `replicas.apiGateway: 1`
   - `service.microservice.apiGateway: "8000"`
4. 설치 위치
   - 기존 MSA와 같은 namespace에 설치 부탁드립니다 (게이트웨이가 `http://<서비스명>:8000`으로 기존 서비스를 호출합니다)
   - 차트 선택은 맡기겠습니다
   - 서명 키 Secret은 필요 없음 (설정 파일에 둠)
