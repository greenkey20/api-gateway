"""쓰지 않기로 한 말 검사 (목록 = 같은 폴더의 blocked-terms.json).

- PreToolUse: 노션 쓰기 · Edit · Write · git commit 메시지에 목록의 말이 새로 들어가면 deny 하고 바꿀 말을 알려 줌
  - 고치기 전 글과 개수를 비교해 늘어난 것만 막음 (원래 있던 말은 통과)
  - 노션의 속성과 전체 바꾸기는 고치기 전 글이 입력에 없어 원래 있던 말도 막음
  - 말만 따옴표나 백틱으로 감싸거나 "말 → 바꿀 말" 이면 용어를 설명하는 글로 보고 통과 (scope 가 all 인 항목만)
  - 커밋 메시지를 읽지 못하면 확인창에 알림
- SessionStart: 목록과 추가 방법을 세션에 보여 줌
- --add "말" "바꿀 말" [--pattern 정규식]: 목록에 추가
- 입력이나 목록을 읽지 못하면 통과시키고 경고만 보임 (다른 세션의 작업을 멈추지 않기 위함)

scope: all = 모든 곳, notion = 팀 · 개인 노션, team = 개인 노션이 아닌 노션.
"""
import fcntl
import json
import os
import re
import shlex
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
TERMS_FILE = os.path.join(HERE, "blocked-terms.json")
PROJECT = os.path.realpath(os.environ.get("CLAUDE_PROJECT_DIR") or os.path.dirname(os.path.dirname(HERE)))
PLANS = os.path.realpath(os.path.expanduser("~/.claude/plans"))

# 옛 기록과 이 Hook 의 파일
SKIP_FILES = re.compile(r"docs/(?:reviews|proposals|verification)/|docs/검증답변|\.claude/hooks/(?:blocked-terms\.json|check-terms\.py|test_check_terms\.py)$")
# 노션 입력에서 새로 쓰는 글이 아닌 칸
NOTION_SKIP_KEYS = {"old_str", "anchor", "page_id", "id", "url", "parent", "new_parent", "command", "type", "icon", "cover",
                    "workspace", "template_id", "database_id", "data_source_id", "discussion_id", "comment_id", "reply_to_comment_id",
                    "old_text", "selection_with_ellipsis", "view_id", "property_name", "configure"}
NOTION_LINK = re.compile(r"https?://(?:[\w-]+\.)*notion\.(?:so|com|site)/[^\s\"'<>)]*|collection://[^\s\"'<>)]+")

QUOTES = {'"': '"', "'": "'", "`": "`", "“": "”", "‘": "’", "「": "」"}
ARROW = re.compile(r"\s*(?:→|->)")

GIT_COMMIT = re.compile(r"(?:^|[\s;&|(`'\"/\\])git(?:\.exe)?['\"]?(?:\s+-(?:\"[^\"]*\"|'[^']*'|[^\s;&|\"'])+(?:\s+(?!-)(?:\"[^\"]*\"|'[^']*'|[^\s;&|\"'])+)?)*?\s+commit(?![\w-])", re.IGNORECASE)
TOKEN = re.compile(r"""(?:"(?:\\.|[^"\\])*"|'[^']*'|\\.|[^\s;&|"'\\])+|[;&|\n]""", re.S)
ASSIGN = re.compile(r"""(?:^|[\s;&(])([A-Za-z_]\w*)=("[^"]*"|'[^']*'|[^\s;&|]*)""")
CD = re.compile(r"""(?:^|[\s;&(])cd\s+("[^"]*"|'[^']*'|[^\s;&|]+)""")
HEREDOC_START = re.compile(r"(?<!<)<<(?!<)-?\s*['\"]?([A-Za-z_]\w*)['\"]?")
MESSAGE_OPTION = re.compile(r"-[a-zA-Z]*?([mF])(.*)$|--(message|file)(?:=(.*))?$", re.S)
# 말 바로 뒤에 붙는 조사 (--add 에서 다른 말과 겹치는지 볼 때 씀)
JOSA = re.compile(r"(?:은|는|이|가|을|를|과|와|의|에|도|만|로|으로|에서|에는|에도|부터|까지|처럼|이나|나|이라|라|임|함|별|용)(?![가-힣])")


def load_terms():
    with open(TERMS_FILE, encoding="utf-8") as f:
        terms = json.load(f)["terms"]
    for t in terms:
        t["regex"] = re.compile(t["pattern"])
    return terms


def explained(text, m, use):
    """용어를 설명하는 글인가: 말만 따옴표로 감쌌거나 "말 → 바꿀 말"."""
    a, b = m.span()
    after = text[b:b + 60].lstrip("\\")  # 셸이나 JSON 에서 따옴표 앞에 붙은 역슬래시
    if a > 0 and after and QUOTES.get(text[a - 1]) == after[0]:
        return True
    if text[max(0, a - 6):a] == "<code>" and after.startswith("</code>"):
        return True
    arrow = ARROW.match(after)
    return bool(arrow) and re.split(r"[ (]", use)[0] in after[arrow.end():arrow.end() + 30]


def find(term, text):
    hits = list(term["regex"].finditer(text))
    return [m for m in hits if not explained(text, m, term["use"])] if term["scope"] == "all" else hits


def violations(terms, scopes, old, new):
    """새로 늘어난 말: [(항목, 앞뒤 글)]."""
    out = []
    for t in terms:
        if t["scope"] not in scopes:
            continue
        hits = find(t, new)
        if len(hits) <= len(find(t, old)):
            continue
        around = [new[max(0, m.start() - 15):m.end() + 15].replace("\n", " ") for m in hits]
        out.append((t, next((x for x in around if x not in old), around[-1])))
    return out


def strings(value, skip=()):
    """값 안의 모든 문자열 (skip 칸은 뺌)."""
    if isinstance(value, str):
        yield value
    elif isinstance(value, list):
        for v in value:
            yield from strings(v, skip)
    elif isinstance(value, dict):
        for k, v in value.items():
            if k not in skip:
                yield from strings(v, skip)


def notion_texts(tool_input):
    old = [u["old_str"] for u in tool_input.get("content_updates") or []
           if isinstance(u, dict) and isinstance(u.get("old_str"), str)]
    if isinstance(tool_input.get("old_text"), str) and tool_input.get("mode") in (None, "replace"):
        old.append(tool_input["old_text"])
    new = strings(tool_input, NOTION_SKIP_KEYS)
    return tuple(NOTION_LINK.sub("", "\n".join(x)) for x in (old, new))


def is_checked_file(path):
    real = os.path.realpath(path)
    if real.startswith(PLANS + os.sep):
        return True
    return real.startswith(PROJECT + os.sep) and not SKIP_FILES.search(os.path.relpath(real, PROJECT).replace(os.sep, "/"))


def file_texts(tool, tool_input):
    path = tool_input.get("file_path")
    if not isinstance(path, str) or not is_checked_file(path):
        return None
    if tool == "Edit":
        old, new = tool_input.get("old_string"), tool_input.get("new_string")
    else:
        new = tool_input.get("content")
        old = read_file(path) or ""
    return (old, new) if isinstance(old, str) and isinstance(new, str) else None


def read_file(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return None


def unquote(token):
    try:
        return " ".join(shlex.split(token))
    except ValueError:
        return token.strip("\"'")


def split_heredocs(command):
    """(본문을 뺀 명령, [(뺀 명령에서의 위치, 본문)]). 본문에 적힌 커밋 명령을 커밋으로 보지 않기 위함."""
    lines, out, bodies, position, i = command.split("\n"), [], [], 0, 0
    ends = {}
    for n, line in enumerate(lines):
        ends.setdefault(line.strip(), []).append(n)
    while i < len(lines):
        line, i = lines[i], i + 1
        for m in HEREDOC_START.finditer(line):
            candidates = ends.get(m.group(1), [])
            while candidates and candidates[0] < i:
                candidates.pop(0)
            if candidates:
                bodies.append((position + m.start(), "\n".join(lines[i:candidates[0]])))
                i = candidates[0] + 1
        out.append(line)
        position += len(line) + 1
    return "\n".join(out), bodies


def commit_text(command, cwd):
    """(커밋 메시지 글, 읽지 못한 메시지) — 커밋 명령이 아니면 None. 커밋이 여러 개면 모두 봄."""
    if "commit" not in command:
        return None
    command, bodies = split_heredocs(command)
    commits = list(GIT_COMMIT.finditer(command))
    if not commits:
        return None
    names = {"HOME": os.path.expanduser("~")}
    expand = lambda s: re.sub(r"\$\{?([A-Za-z_]\w*)\}?", lambda v: names.get(v.group(1), v.group(0)), s)
    # 변수와 cd 는 나온 순서대로 반영함
    steps = sorted([(m.start(), "name", m) for m in ASSIGN.finditer(command)] + [(m.start(), "cd", m) for m in CD.finditer(command)]
                   + [(m.start(), "commit", m) for m in commits], key=lambda x: x[0])
    texts, missing = [], None
    for _, kind, m in steps:
        if kind == "name":
            names[m.group(1)] = expand(unquote(m.group(2)))
        elif kind == "cd":
            cwd = os.path.join(cwd, os.path.expanduser(expand(unquote(m.group(1)))))
        else:
            found, unread = one_commit(command, m, bodies, expand, cwd)
            texts += found
            missing = missing or unread
    return "\n".join(texts), missing


def one_commit(command, m, bodies, expand, cwd):
    """커밋 하나의 ([메시지 글], 읽지 못한 메시지)."""
    args, end = [], m.end()
    for token in TOKEN.finditer(command, m.end()):
        if token.group() in (";", "&", "|", "\n"):
            break
        args.append(token.group())
        end = token.end()
    inline = [body for position, body in bodies if m.end() <= position < end]  # -F - <<, -m "$(cat <<"
    texts, missing = list(inline), None
    args = [unquote(a) for a in args]
    for i, arg in enumerate(args):
        opt = MESSAGE_OPTION.match(arg)
        if not opt:
            continue
        value = expand(opt.group(2) or opt.group(4) or (args[i + 1] if i + 1 < len(args) else ""))
        if (opt.group(1) or opt.group(3)) in ("m", "message"):
            texts.append(value)
            if re.fullmatch(r"\$\{?\w+\}?", value) or ("$(" in value and not inline):
                missing = value
        elif value == "-":
            missing = missing if inline else "표준 입력"
        else:
            written, writes = written_in_command(command, m.start(), bodies, expand, value)
            body = None if writes else read_file(os.path.join(cwd, os.path.expanduser(value)))
            if written:
                texts += written
            elif body is None:
                missing = value
            else:
                texts.append(body)
    return texts, missing


def written_in_command(command, commit_at, bodies, expand, path):
    """같은 명령에서 만드는 메시지 파일: ([본문], 이 명령이 그 파일을 쓰는가). 디스크의 내용은 옛것이라 보지 않음."""
    written, writes, position = [], False, 0
    name = re.escape(os.path.basename(path)) + r"(?![\w./-])"
    for line in command[:commit_at].split("\n"):
        text = expand(line)
        if re.search(r">\s*[\"']?(?:[^\s\"']*/)?" + name, text):
            writes = True
            written += [body for at, body in bodies if position <= at < position + len(line)]
        elif re.search(r"\b(?:tee|cp|mv|sed\s+-i)\b.*" + name, text):
            writes = True
        position += len(line) + 1
    return written, writes


def output(decision, reason):
    print(json.dumps({"hookSpecificOutput": {
        "hookEventName": "PreToolUse", "permissionDecision": decision, "permissionDecisionReason": reason}}, ensure_ascii=False))


def check(data):
    tool, tool_input = data["tool_name"], data["tool_input"]
    missing = None
    if "otion" in tool:
        if not re.search(r"__notion-(?:create|update)-", tool):
            return
        scopes = {"all", "notion"} if "notion-personal" in tool else {"all", "notion", "team"}
        texts = notion_texts(tool_input)
    elif tool in ("Edit", "Write"):
        scopes, texts = {"all"}, file_texts(tool, tool_input)
    elif tool == "Bash":
        command = tool_input.get("command")
        found = commit_text(command, data.get("cwd") or PROJECT) if isinstance(command, str) else None
        if found is None:
            return
        scopes, texts, missing = {"all"}, ("", found[0]), found[1]
    else:
        return
    hits = violations(load_terms(), scopes, *texts) if texts else []
    if hits:
        mask = lambda x: re.sub(r"(?:\d{1,3}\.){3}\d{1,3}", "<IP>", x)
        lines = [f"- {t['term']} → {t['use']}\n  쓴 글: …{mask(around)}…" for t, around in hits]
        note = "\n용어 자체를 설명하는 글이면 그 말만 따옴표로 감싸면 통과함." if any(t["scope"] == "all" for t, _ in hits) else ""
        output("deny", "[api_gateway Hook] 쓰지 않기로 한 말이 있음. 아래를 모두 바꿔 다시 실행:\n" + "\n".join(lines) + note)
    elif missing:
        output("ask", f"[api_gateway Hook] 커밋 메시지({missing})를 읽지 못해 용어를 검사하지 못함")


def session_start():
    groups = {"all": "모든 글 (답변 포함)", "team": "팀 노션", "notion": "모든 노션"}
    terms = load_terms()
    lines = ["[api_gateway Hook] 쓰지 않는 말과 바꿀 말. 노션, 파일, 커밋 메시지에 쓰면 막힘."]
    for scope, title in groups.items():
        lines.append(f"{title}: " + "; ".join(f"{t['term']} → {t['use']}" for t in terms if t["scope"] == scope))
    lines.append("사용자가 용어를 지적하면 그 자리에서 목록에 추가함: "
                 "python3 -I .claude/hooks/check-terms.py --add \"말\" \"바꿀 말\" (바뀐 blocked-terms.json 은 다음 커밋 목록에 넣음)")
    print(json.dumps({"hookSpecificOutput": {"hookEventName": "SessionStart", "additionalContext": "\n".join(lines)}}, ensure_ascii=False))


def repo_lines(regex):
    """git 이 관리하는 파일에서 말이 나오는 줄: [(파일, 줄, match)]. 옛 기록은 뺌."""
    names = subprocess.run(["git", "-C", PROJECT, "ls-files", "-z"], capture_output=True, check=True).stdout.decode().split("\0")
    out = []
    for name in names:
        if name and not SKIP_FILES.search(name):
            for line in (read_file(os.path.join(PROJECT, name)) or "").splitlines():
                out += [(name, line, m) for m in regex.finditer(line)]
    return out


def add(args):
    pattern = None
    if "--pattern" in args:
        i = args.index("--pattern")
        pattern = args[i + 1] if i + 1 < len(args) else ""
        args = args[:i] + args[i + 2:]
    if len(args) != 2 or not all(a.strip() for a in args) or pattern == "":
        return "사용법: --add \"말\" \"바꿀 말\" [--pattern 정규식]"
    word, use = args
    if len(word) < 2 and pattern is None:
        return "한 글자는 다른 말과 겹침 → --pattern 으로 좁힌 모양을 적음"
    given, pattern = pattern, pattern or default_pattern(word)
    try:
        regex = re.compile(pattern)
    except re.error as e:
        return f"--pattern 이 틀림: {e}"
    entry = {"term": word, "pattern": pattern, "use": use, "scope": "all", "bad": [word + " 사용"], "good": []}
    error = conflict(entry, regex, load_terms())
    if error:
        return error
    found = repo_lines(regex)
    for name, line, m in found[:10]:
        print(f"  {name}: …{line[max(0, m.start() - 15):m.end() + 15]}…")
    print(f"지금 저장소에 {len(found)}곳 있음 (원래 있던 글은 막지 않음)")
    overlap = {line[max(0, m.start() - 3):m.end() + 3] for _, line, m in found
               if re.match(r"[가-힣]", line[max(0, m.start() - 1):m.start()])
               or (re.match(r"[가-힣]", line[m.end():]) and not JOSA.match(line, m.end()))}
    if overlap:
        shown = ", ".join(sorted(overlap)[:10])
        if given is None:
            return "다른 말과 겹칠 수 있음 → 겹치지 않는 모양을 --pattern 으로 적음: " + shown
        print("주의: 앞뒤에 다른 글자가 붙은 곳이 있음. 다른 말이면 --pattern 을 더 좁힘: " + shown)
    return save(entry, regex)


def default_pattern(word):
    """영어나 숫자로 시작하거나 끝나면 낱말 전체만 찾음 (env 가 environment 에 걸리지 않게)."""
    ascii_word = r"[A-Za-z0-9_]"
    return ((rf"(?<!{ascii_word})" if re.match(ascii_word, word) else "") + re.escape(word)
            + (rf"(?!{ascii_word})" if re.search(ascii_word + "$", word) else ""))


def conflict(entry, regex, terms):
    """추가하면 안 되는 이유 또는 None."""
    word, use = entry["term"], entry["use"]
    if regex.search(""):
        return "--pattern 이 빈 글자에도 맞아 모든 글이 막힘"
    if not all(regex.search(b) for b in entry["bad"]):
        return "--pattern 이 그 말을 찾지 못함"
    if regex.search(use):
        return "바꿀 말도 새 모양에 막힘 → --pattern 을 좁힘"
    for t in terms:
        if t["scope"] == "all" and t["regex"].search(word):
            return f"이미 막는 말임: {t['term']} → {t['use']}"
        if t["scope"] == "all" and find(t, use):
            return f"바꿀 말에 막는 말이 들어 있음: {t['term']} → {t['use']}"
        if any(regex.search(x) for x in [t["use"], *t["good"]]):
            return f"다른 항목의 바꿀 말이나 통과 예문이 막힘: {t['term']} → {t['use']}"
    return None


def save(entry, regex):
    """잠근 뒤 목록을 다시 읽어 붙이고 한 번에 바꿔치기함 (여러 세션이 함께 추가해도 잃지 않음)."""
    folder = os.open(HERE, os.O_RDONLY)
    try:
        fcntl.flock(folder, fcntl.LOCK_EX)
        error = conflict(entry, regex, load_terms())
        if error:
            return error
        with open(TERMS_FILE, encoding="utf-8") as f:
            terms = json.load(f)["terms"] + [entry]
        body = '{"terms": [\n' + ",\n".join("  " + json.dumps(t, ensure_ascii=False) for t in terms) + "\n]}\n"
        json.loads(body)
        fd, name = tempfile.mkstemp(dir=HERE)
        try:
            with open(fd, "w", encoding="utf-8") as f:
                f.write(body)
            os.chmod(name, os.stat(TERMS_FILE).st_mode & 0o777)
            os.replace(name, TERMS_FILE)
        except OSError:
            os.unlink(name)
            raise
    finally:
        os.close(folder)
    print(f"추가함: {entry['term']} → {entry['use']}")
    return None


def main():
    if "--add" in sys.argv:
        error = add(sys.argv[sys.argv.index("--add") + 1:])
        if error:
            print(error)
        return 1 if error else 0
    try:
        data = json.loads(sys.stdin.read())
        if data.get("hook_event_name") == "SessionStart":
            session_start()
        else:
            check(data)
    except Exception as e:  # 용어 때문에 작업이 멈추지 않게 통과시킴
        print(json.dumps({"systemMessage": f"[api_gateway Hook] 용어 검사를 하지 못하고 통과시킴 ({type(e).__name__}: {e})"}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
