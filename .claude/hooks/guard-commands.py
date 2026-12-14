"""PreToolUse(Bash) 위험 명령 검사.

- 배포 명령 (kubectl 상태 변경 · helm 설치/변경 · Jenkins 빌드 호출) → deny
- 커밋 · 푸시 (git commit/push · svn commit/ci) → ask (사용자 확인창)
- 입력 해석 실패 → ask (조용히 통과시키지 않음)
- 그 밖 → 아무것도 출력하지 않고 종료 (기존 권한 흐름 그대로)

명령 문자열 전체에서 찾으므로 복합 명령 · 래퍼 (bash -c · env · timeout · cmd.exe /c · 전체 경로) 도 잡힌다.
따옴표 안 글자 (예 echo "kubectl apply") 도 잡히는 오탐은 안전 쪽으로 감수한다.
규칙의 원천 = api_gateway/CLAUDE.md 2절 · 10-2절, CLAUDE.local.md 5절.
"""
import json
import re
import sys

# 명령 이름 앞에 올 수 있는 것: 줄 처음 · 공백 · 셸 구분자 · 따옴표 · 경로 구분자
_PRE = r"(?:^|[\s;&|(`'\"/\\])"
# 실행 파일 이름 뒤 확장자 (Windows) 와 닫는 따옴표 허용
_EXE = r"(?:\.exe)?['\"]?"
# 명령과 하위 명령 사이에 올 수 있는 옵션 (예: git -C dir commit, kubectl -n ns apply)
_OPTS = r"(?:\s+-{1,2}[\w.-]+(?:[= ](?!-)[^\s;&|]+)?)*"

DENY_RULES = [
    ("kubectl 상태 변경",
     _PRE + r"kubectl" + _EXE + _OPTS
     + r"\s+(?:apply|delete|edit|patch|replace|create|scale|rollout|set|annotate|label|taint|drain|cordon|uncordon)\b"),
    ("helm 설치 · 변경",
     _PRE + r"helm" + _EXE + _OPTS
     + r"\s+(?:install|upgrade|uninstall|delete|rollback)\b"),
    ("Jenkins 빌드 호출",
     r"https?://\S*/job/\S*/(?:build|buildWithParameters)\b"),
    ("Jenkins CLI 빌드",
     r"jenkins-cli(?:\.jar)?\b[^;&|]*\s(?:build|delete-builds?)\b"),
]

ASK_RULES = [
    ("git commit", _PRE + r"git" + _EXE + _OPTS + r"\s+commit\b"),
    ("git push", _PRE + r"git" + _EXE + _OPTS + r"\s+push\b"),
    ("svn commit", _PRE + r"svn" + _EXE + _OPTS + r"\s+(?:commit|ci)\b"),
]


def _output(decision, reason):
    print(json.dumps({
        "hookSpecificOutput": {
            "hookEventName": "PreToolUse",
            "permissionDecision": decision,
            "permissionDecisionReason": reason,
        }
    }, ensure_ascii=False))


def decide(command):
    """(decision, reason) 또는 None (판정 없음)."""
    for name, pattern in DENY_RULES:
        if re.search(pattern, command, re.IGNORECASE):
            return ("deny", f"[api_gateway Hook] 배포 명령 차단 ({name}) — 배포는 하지 않음 (CLAUDE.md 2절)")
    for name, pattern in ASK_RULES:
        if re.search(pattern, command, re.IGNORECASE):
            return ("ask", f"[api_gateway Hook] {name} — 사용자 지시가 있을 때만 실행 (CLAUDE.md 10-2절)")
    return None


def main():
    try:
        data = json.loads(sys.stdin.read())
        command = data["tool_input"]["command"]
        if not isinstance(command, str):
            raise TypeError("command가 문자열이 아님")
    except Exception as e:  # 입력을 해석하지 못하면 조용히 통과시키지 않음
        _output("ask", f"[api_gateway Hook] Hook 입력 해석 실패 ({type(e).__name__}) — 명령을 확인하고 허용")
        return 0
    result = decide(command)
    if result:
        _output(*result)
    return 0


if __name__ == "__main__":
    sys.exit(main())
