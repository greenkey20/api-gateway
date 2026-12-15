"""UserPromptSubmit — 이슈 작업 시작 요청이면 gateway-issue 절차를 먼저 따르라는 문맥을 넣는다.

- 걸리는 경우: 이슈 지시(이슈 URL · `#N` · `이슈 N` · `N번 이슈`) + 작업 시작 단어(작업·진행·시작·착수·구현·이어서 등)
- 이미 `/gateway-issue` 로 시작한 프롬프트 → 아무것도 하지 않음 (중복 지시 방지)
- 그 밖, 입력 해석 실패 → 아무것도 출력하지 않고 종료 (프롬프트를 막지 않음)

Hook 은 노션을 직접 부르지 못하므로 지시 주입까지만 한다. 절차의 원천 = .claude/skills/gateway-issue/SKILL.md,
규칙의 원천 = CLAUDE.local.md 2절.
"""
import json
import re
import sys

ISSUE_PATTERNS = [
    r"github\.com/greenkey20/api-gateway/issues/(\d+)",
    r"(?<![\w&])#(\d+)\b",
    r"이슈\s*#?(\d+)",
    r"(\d+)\s*번\s*이슈",
]

START_WORDS = r"(작업|진행|시작|착수|구현|이어서|처리|해결|하자|해\s*줘|해\s*주세요|work\s+on|start)"


def find_issue(prompt):
    """작업 시작 요청이면 이슈 번호(문자열), 아니면 None."""
    if re.match(r"\s*/gateway-issue\b", prompt):
        return None
    number = None
    for pattern in ISSUE_PATTERNS:
        m = re.search(pattern, prompt, re.IGNORECASE)
        if m:
            number = m.group(1)
            break
    if number is None:
        return None
    if not re.search(START_WORDS, prompt, re.IGNORECASE):
        return None
    return number


def main():
    try:
        data = json.loads(sys.stdin.read())
        prompt = data["prompt"]
        if not isinstance(prompt, str):
            return 0
    except Exception:
        return 0
    number = find_issue(prompt)
    if number is None:
        return 0
    context = (
        f"[api_gateway Hook] 이슈 #{number} 작업 시작 요청으로 보임 → 다른 일보다 먼저 "
        f"gateway-issue Skill 절차(.claude/skills/gateway-issue/SKILL.md)를 따를 것: "
        f"이슈 읽기 → 노션 팀 스페이스 tasks 행 찾기/만들기(notion-team) → 목표·배경 기록 → 그날 작업일지 연결 → 되풀이 확인에서 멈춤. "
        f"팀 노션에는 GitHub·이슈 번호·URL·라벨을 쓰지 않고 tasks ID(P?-?)로 적음. "
        f"이슈를 단순히 묻는 요청이면 무시."
    )
    print(json.dumps({
        "hookSpecificOutput": {
            "hookEventName": "UserPromptSubmit",
            "additionalContext": context,
        }
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
