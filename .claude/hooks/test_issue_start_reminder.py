"""issue-start-reminder.py 테스트 — 가짜 stdin 으로 Hook 을 실행하고 출력 JSON 을 확인한다.

실행: python3 -I .claude/hooks/test_issue_start_reminder.py
"""
import json
import os
import subprocess
import sys

HOOK = os.path.join(os.path.dirname(os.path.abspath(__file__)), "issue-start-reminder.py")


def run_raw(stdin_text):
    p = subprocess.run([sys.executable, "-I", HOOK], input=stdin_text,
                       capture_output=True, text=True, timeout=10)
    return p.returncode, p.stdout, p.stderr


def issue_of(stdin_text):
    """주입했으면 문맥 속 이슈 번호, 아니면 None."""
    code, out, err = run_raw(stdin_text)
    assert code == 0, f"exit {code}, stderr={err!r}"
    if not out.strip():
        return None
    data = json.loads(out)
    assert set(data) == {"hookSpecificOutput"}, data
    hso = data["hookSpecificOutput"]
    assert hso["hookEventName"] == "UserPromptSubmit", hso
    ctx = hso["additionalContext"]
    assert "gateway-issue" in ctx, ctx
    start = ctx.index("#") + 1
    end = start
    while end < len(ctx) and ctx[end].isdigit():
        end += 1
    return ctx[start:end]


def prompt(text):
    return json.dumps({"hook_event_name": "UserPromptSubmit", "prompt": text}, ensure_ascii=False)


URL = "https://github.com/greenkey20/api-gateway/issues/5"

CASES = [
    # (구분, 프롬프트, 기대 이슈 번호 또는 None)
    ("URL+시작", f"{URL} 작업하자.", "5"),
    ("URL+시작", f"{URL} 진행해줘", "5"),
    ("#N+시작", "#12 이어서 하자", "12"),
    ("이슈 N", "이슈 7 시작", "7"),
    ("N번 이슈", "3번 이슈 구현해 줘", "3"),
    ("영어", "let's work on #8", "8"),
    ("단순 언급", "#5 이슈 제목이 뭐였지?", None),
    ("단순 언급", f"{URL} 내용 요약", None),
    ("이슈 없음", "Rate Limit 설계 어떻게 해?", None),
    ("이슈 없음", "작업하자", None),
    ("다른 저장소", "https://github.com/other/repo/issues/5 작업하자", None),
    ("HTML 엔티티", "&#39; 처리 작업", None),
    ("Skill 직접", "/gateway-issue 5", None),
    ("Skill 직접", "/gateway-issue #5 작업하자", None),
]

BROKEN = [
    ("JSON 아님", "not json"),
    ("prompt 없음", json.dumps({"hook_event_name": "UserPromptSubmit"})),
    ("prompt 숫자", json.dumps({"prompt": 5})),
    ("빈 입력", ""),
]


def main():
    failed = 0
    for kind, text, expected in CASES:
        got = issue_of(prompt(text))
        ok = got == expected
        failed += not ok
        print(f"{'PASS' if ok else 'FAIL'} [{kind}] {text!r} → {got} (기대 {expected})")
    for kind, raw in BROKEN:
        got = issue_of(raw)
        ok = got is None
        failed += not ok
        print(f"{'PASS' if ok else 'FAIL'} [깨진 입력: {kind}] → {got} (기대 None)")
    total = len(CASES) + len(BROKEN)
    print(f"\n{total}건 / 실패 {failed}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
