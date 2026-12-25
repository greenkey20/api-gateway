"""check-terms.py 테스트 — 가짜 stdin 으로 Hook 을 실행하고 출력 JSON 을 확인한다 (노션과 git 은 부르지 않음).

실행: python3 -I .claude/hooks/test_check_terms.py
"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor

HOOKS = os.path.dirname(os.path.abspath(__file__))
HOOK = os.path.join(HOOKS, "check-terms.py")
TERMS = os.path.join(HOOKS, "blocked-terms.json")
SETTINGS = os.path.join(os.path.dirname(HOOKS), "settings.json")

TEAM = "mcp__notion-team__notion-"
PERSONAL = "mcp__notion-personal__notion-"


def run(stdin_text, *args, hook=HOOK, project=None):
    env = dict(os.environ, CLAUDE_PROJECT_DIR=project or os.path.dirname(os.path.dirname(HOOKS)))
    return subprocess.run([sys.executable, "-I", hook, *args], input=stdin_text,
                          capture_output=True, text=True, timeout=20, env=env)


def decision(stdin_text, hook=HOOK, project=None):
    """(결정 또는 None, 이유 글)."""
    p = run(stdin_text, hook=hook, project=project)
    assert p.returncode == 0, f"exit {p.returncode}, stderr={p.stderr!r}"
    if not p.stdout.strip():
        return None, ""
    data = json.loads(p.stdout)
    hso = data.get("hookSpecificOutput")
    if hso is None:
        return None, data.get("systemMessage", "")
    assert hso["hookEventName"] == "PreToolUse", hso
    return hso["permissionDecision"], hso["permissionDecisionReason"]


def call(tool, cwd=None, **tool_input):
    return json.dumps({"hook_event_name": "PreToolUse", "tool_name": tool, "cwd": cwd or "/",
                       "tool_input": tool_input}, ensure_ascii=False)


def update(prefix, old, new):
    return call(prefix + "update-page", command="update_content", page_id="p",
                content_updates=[{"old_str": old, "new_str": new}])


def insert(prefix, text, anchor="## 결과"):
    return call(prefix + "update-page", command="insert_content", page_id="p", content=text,
                position={"type": "after_content", "anchor": anchor})


def bash(cmd, cwd=None):
    return call("Bash", cwd=cwd, command=cmd, description="봉투")


def cases(tmp):
    """(구분, 입력, 기대 결정, 이유에 들어 있어야 하는 글)."""
    md = os.path.join(tmp, "a.md")
    old_md = os.path.join(tmp, "old.md")
    with open(old_md, "w", encoding="utf-8") as f:
        f.write("추적 ID를 남김\n")
    msg = os.path.join(tmp, "bad.txt")
    with open(msg, "w", encoding="utf-8") as f:
        f.write("feat: 사번 검사 추가\n")
    good = os.path.join(tmp, "good.txt")
    with open(good, "w", encoding="utf-8") as f:
        f.write("feat: 로그인 아이디 검사 추가 (PR 정리)\n")
    home = os.path.expanduser("~")
    out = [
        # 막음: 노션
        ("노션 본문", insert(TEAM, "응답 봉투로 감쌈"), "deny", "공통 응답 형식"),
        ("노션 새 글", update(TEAM, "가", "추적 ID를 남김"), "deny", "trace_id"),
        ("노션 전체 바꾸기", call(TEAM + "update-page", command="replace_content", page_id="p", new_str="시험 결과"), "deny", "테스트"),
        ("노션 속성", call(TEAM + "update-page", command="update_properties", page_id="p", properties={"비고": "사번 없음"}), "deny", "로그인 아이디"),
        ("노션 만들기", call(TEAM + "create-pages", pages=[{"properties": {"작업": "가"}, "content": "감사 칸 추가"}]), "deny", "등록/수정"),
        ("노션 만들기 제목", call(TEAM + "create-pages", pages=[{"properties": {"작업": "추적 ID 전파"}}]), "deny", "trace_id"),
        ("노션 댓글", call(TEAM + "create-comment", page_id="p", rich_text=[{"text": {"content": "최소판만 함"}}]), "deny", "최소판"),
        ("개인 노션 용어", insert(PERSONAL, "사번으로 로그인"), "deny", "로그인 아이디"),
        ("여러 개 한 번에", insert(TEAM, "봉투와 사번"), "deny", "로그인 아이디"),
        ("하나 더 늘어남", update(TEAM, "사번 확인", "사번 확인, 사번 저장"), "deny", "사번"),
        # 막음: 팀 노션 전용
        ("팀 GitHub", insert(TEAM, "GitHub 이슈를 닫음"), "deny", "팀 노션"),
        ("팀 GitHub 주소", insert(TEAM, "https://github.com/greenkey20/api-gateway/issues/5"), "deny", "팀 노션"),
        ("팀 PR", insert(TEAM, "PR 68을 올림"), "deny", "팀 노션"),
        ("팀 이슈 번호", insert(TEAM, "이슈 #51을 닫음"), "deny", "팀 노션"),
        ("팀 브랜치", insert(TEAM, "브랜치를 만듦"), "deny", "팀 노션"),
        ("팀 커밋 해시", insert(TEAM, "커밋(3785dcb)"), "deny", "팀 노션"),
        ("팀 따옴표도 막음", insert(TEAM, "\"GitHub\" 이슈"), "deny", "팀 노션"),
        ("팀 머리말", insert(TEAM, "- 결정됨 (12/16): 가"), "deny", "머리말"),
        ("팀 머리말", insert(TEAM, "- 확인됨(소스): 가"), "deny", "머리말"),
        ("팀 IP", insert(TEAM, "주소 http://10.1.2.3:31001"), "deny", "IP"),
        ("팀 IP 백틱", insert(TEAM, "`10.1.2.3`"), "deny", "IP"),
        ("개인 IP", insert(PERSONAL, "주소 10.1.2.3"), "deny", "IP"),
        ("다른 노션 연결", insert("mcp__claude_ai_Notion__notion-", "PR 68을 올림"), "deny", "팀 노션"),
        # 막음: 파일
        ("Write", call("Write", file_path=md, content="WebFlux판은 다름"), "deny", "WebFlux판"),
        ("Edit", call("Edit", file_path=md, old_string="가", new_string="업무 API 호출"), "deny", "업무 API"),
        ("Edit 추가", call("Edit", file_path=md, old_string="사번 확인", new_string="추적 ID, 사번 확인"), "deny", "trace_id"),
        ("Write 기존 파일에 추가", call("Write", file_path=old_md, content="추적 ID를 남김\n추적 ID를 읽음\n"), "deny", "trace_id"),
        ("계획 파일", call("Write", file_path=home + "/.claude/plans/x.md", content="전체판을 잼"), "deny", "전체판"),
        # 막음: 커밋
        ("커밋 -m", bash("git commit -m 'fix: 봉투 수정'"), "deny", "공통 응답 형식"),
        ("커밋 -am", bash("git commit -am \"fix: 사번 수정\""), "deny", "로그인 아이디"),
        ("커밋 -F", bash(f"git commit -q -F {msg}"), "deny", "로그인 아이디"),
        ("커밋 -F 변수", bash(f"SP={tmp}; git add a && git commit -q -F $SP/bad.txt && git log -1"), "deny", "로그인 아이디"),
        ("커밋 -F 변수", bash(f"SP={tmp}\ngit commit -F \"${{SP}}/bad.txt\""), "deny", "로그인 아이디"),
        ("커밋 --file=", bash(f"git commit --file={msg}"), "deny", "로그인 아이디"),
        ("커밋 -F 상대 경로", bash("git commit -F bad.txt", cwd=tmp), "deny", "로그인 아이디"),
        ("커밋 본문", bash("git commit -F - <<'EOF'\nfeat: 추적 ID 추가\nEOF"), "deny", "trace_id"),
        ("커밋 본문 파일", bash(f"cat > {tmp}/new.txt <<'EOF'\nfeat: 추적 ID 추가\nEOF\ngit commit -F {tmp}/new.txt"), "deny", "trace_id"),
        ("git.exe 커밋", bash("\"/mnt/c/Program Files/Git/cmd/git.exe\" commit -m '사번'"), "deny", "로그인 아이디"),  # 셸 따옴표는 메시지에 남지 않음
        ("git.exe 커밋", bash("\"/mnt/c/Program Files/Git/cmd/git.exe\" commit -m 'fix: 사번 수정'"), "deny", "로그인 아이디"),
        ("커밋 파일 못 찾음", bash("git commit -F $UNKNOWN/m.txt"), "ask", "검사하지 못함"),
        ("커밋 두 번째", bash(f"git commit -q -F {good} && git add b && git commit -q -F {msg}"), "deny", "로그인 아이디"),
        ("커밋 앞의 글", bash("grep -n 'git commit' CLAUDE.md; git commit -m 'fix: 봉투 수정'"), "deny", "공통 응답 형식"),
        ("커밋 -m 변수", bash("MSG=\"fix: 봉투 수정\"; git commit -m \"$MSG\""), "deny", "공통 응답 형식"),
        ("커밋 -m 모르는 변수", bash("git commit -m \"$MSG\""), "ask", "검사하지 못함"),
        ("커밋 변수 안의 변수", bash(f"A={tmp}; SP=$A; git commit -F $SP/bad.txt"), "deny", "로그인 아이디"),
        ("커밋 파이프", bash("printf 'feat: 봉투 추가' | git commit -F -"), "ask", "검사하지 못함"),
        ("커밋 <<<", bash("git commit -F - <<< \"봉투\""), "ask", "검사하지 못함"),
        ("커밋 명령 치환", bash("MSG=$(cat <<'EOF'\nfeat: 봉투 추가\nEOF\n)\ngit commit -m \"$MSG\""), "ask", "검사하지 못함"),
        ("커밋 명령 치환", bash("git commit -m \"$(cat msg.txt)\""), "ask", "검사하지 못함"),
        ("커밋 파일을 다르게 적음", bash(f"cd {tmp} && cat > good.txt <<'EOF'\nfeat: 봉투 추가\nEOF\ngit commit -F {good}"), "deny", "공통 응답 형식"),
        ("커밋 파일을 고침", bash(f"sed -i 's/사번/로그인 아이디/' {msg} && git commit -F {msg}"), "ask", "검사하지 못함"),
        ("커밋 -c 따옴표", bash("git -c user.name=\"Kim Lee\" commit -m 'fix: 봉투 수정'"), "deny", "공통 응답 형식"),
        ("커밋 -C", bash("git -C /tmp/repo --no-pager commit -m 'fix: 봉투 수정'"), "deny", "공통 응답 형식"),
        # 막음: 설명처럼 보이지만 아닌 글
        ("표 칸", insert(TEAM, "<table><tr><td>사번</td><td>가</td></tr></table>"), "deny", "로그인 아이디"),
        ("흐름 화살표", insert(TEAM, "추적 ID → JWT 검증 → 전달"), "deny", "trace_id"),
        ("링크 안의 글", insert(TEAM, "<mention url=\"https://app.notion.com/p/x\">사번</mention>"), "deny", "로그인 아이디"),
        ("IP 가림", insert(TEAM, "주소 10.1.2.3"), "deny", "<IP>"),
        # 막지 않음: 겹치는 말
        *[("겹치는 말", insert(TEAM, t), None, "") for t in (
            "판정 결과와 판단", "라우트 판별", "전광판과 표지판, 안내판", "게시판은 그대로", "첫판",
            "로그인 아이디", "Jenkins #11 성공", "커밋 r17653", "버전 3.5.16", "목 서버 127.0.0.1:8000",
            "Digital 서명", "PRIMARY KEY", "digit 3개", "결정됨", "10.1.2", "회사번호", "감시기간")],
        # 막지 않음: 설명하는 글
        ("따옴표", insert(TEAM, "\"봉투\"는 쓰지 않음"), None, ""),
        ("따옴표", insert(TEAM, "'추적 ID', `사번`, “감사 칸”을 바꿈"), None, ""),
        ("따옴표", insert(TEAM, "<code>사번</code>을 바꿈"), None, ""),
        ("화살표", insert(TEAM, "사번 → 로그인 아이디, 추적 ID -> trace_id"), None, ""),
        ("따옴표 JSON", call("Write", file_path=md, content="{\"a\": \"말 \\\"봉투\\\" 없음\"}"), None, ""),
        ("커밋 백틱", bash("git commit -m \"docs: \\`봉투\\` 삭제\""), None, ""),
        # 막지 않음: 고치기 전 글, 원래 있던 말
        ("댓글 위치", call(TEAM + "create-comment", page_id="p", selection_with_ellipsis="추적 ID를 남...기록함",
                       rich_text=[{"text": {"content": "확인함"}}]), None, ""),
        ("old_str", update(TEAM, "추적 ID를 남김", "trace_id를 남김"), None, ""),
        ("원래 있던 말", update(TEAM, "추적 ID를 남김", "추적 ID를 로그에 남김"), None, ""),
        ("원래 있던 PR", update(TEAM, "PR 68", "PR 68 끝남"), None, ""),
        ("anchor", insert(TEAM, "새 줄", anchor="## 추적 ID"), None, ""),
        ("페이지 주소", call(TEAM + "update-page", command="update_properties", page_id="https://github.com/x",
                        properties={"작업일지": ["https://app.notion.com/p/4404333dfbf58132a355dcc2ca97df83"]}), None, ""),
        ("Edit 원래 있던 말", call("Edit", file_path=md, old_string="추적 ID 가", new_string="추적 ID 나"), None, ""),
        ("Write 원래 있던 말", call("Write", file_path=old_md, content="추적 ID를 남김\n새 줄\n"), None, ""),
        # 막지 않음: 대상이 아님
        ("읽기 도구", call(TEAM + "search", query="봉투 사번 GitHub"), None, ""),
        ("읽기 도구", call(TEAM + "fetch", id="추적 ID"), None, ""),
        ("개인 PR", insert(PERSONAL, "PR 68을 올림, 이슈 #51, GitHub 브랜치, 커밋 3785dcb"), None, ""),
        ("파일 PR", call("Write", file_path=md, content="GitHub PR #68, 10.1.2.3, 확인됨(소스)"), None, ""),
        *[("옛 기록", call("Write", file_path=os.path.join(tmp, p), content="봉투"), None, "")
          for p in ("docs/reviews/a.md", "docs/proposals/a.md", "docs/verification/a.md", "docs/검증답변_1.md",
                    ".claude/hooks/blocked-terms.json", ".claude/hooks/test_check_terms.py")],
        ("메모리", call("Write", file_path=home + "/.claude/projects/x/memory/a.md", content="봉투"), None, ""),
        ("저장소 밖", call("Write", file_path="/tmp/x/a.md", content="봉투"), None, ""),
        ("커밋 아님", bash("grep -rn 봉투 docs; git log --grep 사번"), None, ""),
        ("커밋 아님", bash("cat > a.py <<'E'\nrun('git commit -m x')  # 봉투\nE\npython3 a.py"), None, ""),
        ("커밋 -m 안의 본문", bash("git commit -m \"$(cat <<'EOF'\nfeat: 추적 ID 추가\nEOF\n)\""), "deny", "trace_id"),
        ("따옴표", insert(TEAM, "\"최소판\", \"WebFlux판\"을 쓰지 않음"), None, ""),
        ("커밋과 관계없는 본문", bash("cat > docs/reviews/a.md <<'E'\n응답 봉투\nE\ngit add -A && git commit -m 'docs: 검토 기록'"), None, ""),
        ("커밋 아님", bash("git status && echo 추적 ID"), None, ""),
        ("정상 커밋", bash(f"git commit -F {good}"), None, ""),
        ("정상 커밋", bash("git commit -m 'feat: 판정 추가 (PR 정리)'"), None, ""),
        # 고장: 막지 않음
        ("빈 입력", "", None, "통과시킴"),
        ("깨진 JSON", "{not json", None, "통과시킴"),
        ("배열", "[]", None, "통과시킴"),
        ("tool_input 없음", json.dumps({"tool_name": "Write"}), None, "통과시킴"),
        ("값이 숫자", call("Write", file_path=1, content=2), None, ""),
        ("값이 없음", call(TEAM + "update-page", command="update_content", content_updates=None), None, ""),
        ("Bash 명령 없음", call("Bash"), None, ""),
    ]
    return out


def check(name, ok, detail=""):
    print(f"{'PASS' if ok else 'FAIL'} {name}{'' if ok else ' — ' + str(detail)}")
    return 0 if ok else 1


def term_examples():
    """목록의 모든 항목: 예문이 있고, bad 는 막히고 good 은 통과한다."""
    with open(TERMS, encoding="utf-8") as f:
        terms = json.load(f)["terms"]
    out = []
    for t in terms:
        prefix = PERSONAL if t["scope"] == "all" else TEAM
        assert t["bad"], t
        out += [(f"목록 {t['term']}", insert(prefix, b), "deny", t["use"]) for b in t["bad"]]
        out += [(f"목록 {t['term']} 통과", insert(prefix, g), None, "") for g in t["good"]]
    return out


def broken_list():
    fails = 0
    for name, body in (("깨진 목록", "{"), ("목록 없음", None), ("틀린 정규식", '{"terms":[{"term":"가","pattern":"(","use":"나","scope":"all","bad":[],"good":[]}]}')):
        with tempfile.TemporaryDirectory() as d:
            shutil.copy(HOOK, d)
            if body is not None:
                with open(os.path.join(d, "blocked-terms.json"), "w", encoding="utf-8") as f:
                    f.write(body)
            got, text = decision(insert(TEAM, "봉투"), hook=os.path.join(d, "check-terms.py"))
            fails += check(f"[고장] {name} → 통과, 경고", got is None and "용어 검사" in text, (got, text))
    return fails


def add_command():
    """--add: 임시 저장소에서 추가, 거절, 바로 적용을 확인한다."""
    fails = 0
    with tempfile.TemporaryDirectory() as d:
        hooks = os.path.join(d, ".claude", "hooks")
        os.makedirs(hooks)
        hook = shutil.copy(HOOK, hooks)
        terms = shutil.copy(TERMS, hooks)
        with open(os.path.join(d, "a.md"), "w", encoding="utf-8") as f:
            f.write("바구니에 담음. 장바구니는 화면 이름. 꾸러미를 만듦\n")
        subprocess.run(["git", "init", "-q", d], check=True)
        subprocess.run(["git", "-C", d, "add", "a.md"], check=True)

        def add(*args):
            return run("", "--add", *args, hook=hook, project=d)

        def content():
            with open(terms, encoding="utf-8") as f:
                return f.read()

        before = content()
        p = add("꾸러미", "묶음")
        fails += check("[추가] 정상", p.returncode == 0 and "a.md" in p.stdout, (p.returncode, p.stdout, p.stderr))
        got, text = decision(insert(PERSONAL, "꾸러미를 만듦"), hook=hook, project=d)
        fails += check("[추가] 바로 막힘", got == "deny" and "묶음" in text, (got, text))
        lines = set(content().splitlines()) - set(before.splitlines())
        fails += check("[추가] 한 줄만 바뀜", len([x for x in lines if '"term"' in x and "꾸러미" in x]) == 1 and len(lines) <= 2, lines)
        for name, args in (("이미 있음", ("봉투", "가")), ("한 글자", ("판", "가")), ("겹침", ("바구니", "상자")),
                           ("바꿀 말 없음", ("꾸밈",)), ("바꿀 말에 막는 말", ("주머니", "응답 봉투"))):
            keep = content()
            p = add(*args)
            fails += check(f"[추가] 거절: {name}", p.returncode == 1 and content() == keep, (p.returncode, p.stdout, p.stderr))
        for name, args in (("빈 글자에 맞음", ("바구니", "상자", "--pattern", "(?<!장)바구니|")),
                           ("바꿀 말도 막힘", ("응답", "공통 응답 형식", "--pattern", "응답")),
                           ("기존 바꿀 말이 막힘", ("로그인 아이디", "계정 이름", "--pattern", "로그인 아이디")),
                           ("예문이 안 걸림", ("바구니", "상자", "--pattern", "^바구니$"))):
            keep = content()
            p = add(*args)
            fails += check(f"[추가] 거절: {name}", p.returncode == 1 and content() == keep, (p.returncode, p.stdout, p.stderr))
        p = add("env", "환경")
        got = [decision(insert(PERSONAL, t), hook=hook, project=d)[0] for t in ("environment 값", "env를 읽음")]
        fails += check("[추가] 영어는 낱말 전체만", p.returncode == 0 and got == [None, "deny"], (p.stdout, got))
        with ThreadPoolExecutor(6) as pool:
            codes = list(pool.map(lambda w: add(w, "가나다").returncode, ("동시하나", "동시둘째", "동시셋째", "동시넷째", "동시다섯", "동시여섯")))
        fails += check("[추가] 동시에 추가해도 모두 남음", codes == [0] * 6 and content().count("동시") >= 6
                       and len(json.loads(content())["terms"]) == len(json.loads(before)["terms"]) + 8, codes)
        fails += check("[추가] 임시 파일이 남지 않음", sorted(os.listdir(hooks)) == ["blocked-terms.json", "check-terms.py"], os.listdir(hooks))
        p = add("바구니", "상자", "--pattern", "(?<!장)바구니")
        fails += check("[추가] 좁힌 모양", p.returncode == 0, (p.stdout, p.stderr))
        got, _ = decision(insert(PERSONAL, "장바구니 화면"), hook=hook, project=d)
        fails += check("[추가] 좁힌 모양은 겹치는 말을 통과", got is None, got)
    return fails


def slow_input():
    """큰 입력도 제한 시간(10초)보다 훨씬 빨리 끝난다."""
    fails = 0
    path = os.path.join(os.path.dirname(os.path.dirname(HOOKS)), "x.md")
    for name, raw in (("heredoc 표시", bash("git commit -m x\n" + "a << b\n" * 14000)),
                      ("닫히지 않은 따옴표", bash("git commit -m \"" + "a 'b " * 20000)),
                      ("git 옵션", bash("git " + "--aa-bb=cc " * 3000 + "x; echo commit")),
                      ("커밋 여러 개", bash("git commit -m x; " * 500)),
                      ("노션 1MB", insert(TEAM, "판정 결과 Abc digit 1234567 " * 30000)),
                      ("영문 한 덩어리", call("Write", file_path=path, content="A" * 1000000))):
        start = time.time()
        got, text = decision(raw)
        fails += check(f"[큰 입력] {name}", time.time() - start < 3 and got is None and not text, (round(time.time() - start, 1), got, text[:80]))
    return fails


def session_start():
    p = run(json.dumps({"hook_event_name": "SessionStart", "source": "startup"}))
    data = json.loads(p.stdout)["hookSpecificOutput"]
    text = data["additionalContext"]
    ok = data["hookEventName"] == "SessionStart" and "봉투" in text and "--add" in text and len(text) < 2500
    return check("[세션 시작] 목록과 추가 명령을 보여 줌", ok, len(text))


def registered():
    """settings.json 의 명령: 스크립트가 없어도 0 으로 끝나고, 있으면 막는다."""
    with open(SETTINGS, encoding="utf-8") as f:
        hooks = json.load(f)["hooks"]
    found = [(ev, h["command"]) for ev, groups in hooks.items() for g in groups for h in g["hooks"] if "check-terms.py" in h["command"]]
    fails = check("[등록] PreToolUse, SessionStart", sorted(e for e, _ in found) == ["PreToolUse", "SessionStart"], found)
    for ev, cmd in found:
        with tempfile.TemporaryDirectory() as d:
            p = subprocess.run(["sh", "-c", cmd], input="{}", capture_output=True, text=True, env=dict(os.environ, CLAUDE_PROJECT_DIR=d))
            fails += check(f"[등록] {ev}: 스크립트 없음 → 0", p.returncode == 0 and not p.stdout, (p.returncode, p.stderr))
    for g in hooks["PreToolUse"]:
        for h in g["hooks"]:
            if "check-terms.py" not in h["command"]:
                continue
            p = subprocess.run(["sh", "-c", h["command"]], input=insert(TEAM, "응답 봉투"), capture_output=True, text=True,
                               env=dict(os.environ, CLAUDE_PROJECT_DIR=os.path.dirname(os.path.dirname(HOOKS))))
            fails += check("[등록] 스크립트 있음 → 막음", '"deny"' in p.stdout, (p.returncode, p.stdout, p.stderr))
            for tool, expected in (("Write", True), ("Edit", True), ("Bash", True), ("Read", False), (TEAM + "update-page", True),
                                   (TEAM + "create-pages", True), (PERSONAL + "create-comment", True), (TEAM + "fetch", False),
                                   (TEAM + "query-data-sources", False), ("mcp__claude_ai_Notion__notion-update-page", True)):
                fails += check(f"[등록] 도구 {tool} → {expected}", bool(re.search(g["matcher"], tool)) == expected)
    return fails


def main():
    fails = 0
    with tempfile.TemporaryDirectory() as tmp:
        items = cases(tmp) + term_examples()
        with ThreadPoolExecutor(8) as pool:
            results = list(pool.map(lambda c: decision(c[1], project=tmp), items))
        for (name, raw, expected, words), (got, text) in zip(items, results):
            fails += check(f"[{name}] {raw[60:150]!r} → {got}", got == expected and (words in text if words else not text), f"기대 {expected}, {words!r} / {text!r}")
        total = len(items)
    fails += broken_list() + add_command() + slow_input() + session_start()
    if "--registered" in sys.argv:
        fails += registered()
    print(f"\n입력 {total}건과 목록·추가·세션 시작 확인, 실패 {fails}건")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
