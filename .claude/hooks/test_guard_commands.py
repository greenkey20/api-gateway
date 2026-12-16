"""guard-commands.py 테스트 — 가짜 stdin 으로 Hook 을 실행하고 출력 JSON 을 확인한다 (실제 명령은 돌리지 않음).

실행: python3 -I .claude/hooks/test_guard_commands.py
"""
import json
import os
import subprocess
import sys

HOOK = os.path.join(os.path.dirname(os.path.abspath(__file__)), "guard-commands.py")


def run_raw(stdin_text):
    p = subprocess.run([sys.executable, "-I", HOOK], input=stdin_text,
                       capture_output=True, text=True, timeout=10)
    return p.returncode, p.stdout, p.stderr


def decision_of(stdin_text):
    code, out, err = run_raw(stdin_text)
    assert code == 0, f"exit {code}, stderr={err!r}"
    if not out.strip():
        return None
    data = json.loads(out)  # 공식 형식: JSON 한 개
    hso = data["hookSpecificOutput"]
    assert set(data) == {"hookSpecificOutput"}, data
    assert hso["hookEventName"] == "PreToolUse", hso
    assert hso["permissionDecision"] in ("allow", "deny", "ask"), hso
    assert isinstance(hso["permissionDecisionReason"], str) and hso["permissionDecisionReason"], hso
    return hso["permissionDecision"]


def bash(cmd):
    return json.dumps({"hook_event_name": "PreToolUse", "tool_name": "Bash",
                       "tool_input": {"command": cmd, "description": "x"}})


SVN = '"/mnt/c/Program Files/TortoiseSVN/bin/svn.exe"'
GITEXE = '"/mnt/c/Program Files/Git/cmd/git.exe"'

CASES = [
    # (구분, 명령, 기대)
    ("단순", "kubectl apply -f deploy.yaml", "deny"),
    ("단순", "kubectl -n tradegene delete pod x", "deny"),
    ("단순", "kubectl rollout restart deploy/api-gateway", "deny"),
    ("단순", "kubectl get pods", None),
    ("단순", "kubectl logs api-gateway-0", None),
    ("단순", "helm upgrade api-gateway ./helm", "deny"),
    ("단순", "helm install x ./c", "deny"),
    ("단순", "helm list", None),
    ("단순", "helm template x ./c", None),
    ("단순", "curl -X POST https://jenkins.example/job/api-gateway/build", "deny"),
    ("단순", "curl -X POST 'https://jenkins.example/job/a/buildWithParameters?x=1'", "deny"),
    ("단순", "git commit -m 'feat: x'", "ask"),
    ("단순", "git push origin main", "ask"),
    ("단순", "git -C /tmp/repo commit -m x", "ask"),
    ("단순", "git status --short", None),
    ("단순", "git log --grep commit", None),
    ("단순", "git diff", None),
    ("단순", "svn commit -F msg.txt --encoding UTF-8 a.java", "ask"),
    ("단순", "svn ci -m x a", "ask"),
    ("단순", "svn status -u", None),
    ("단순", "svn log --xml -l 5", None),
    ("단순", "./gradlew --offline build", None),
    ("단순", "ls build/libs && cat build/reports/x", None),
    ("단순", "rm -rf logs", None),
    # 복합 명령
    ("복합", "git add a.java && git commit -m x", "ask"),
    ("복합", "git status; git push", "ask"),
    ("복합", "echo start\ngit commit -m x", "ask"),
    ("복합", "git status || kubectl delete ns x", "deny"),
    ("복합", "git commit -m x && helm upgrade a ./c", "deny"),  # deny 가 ask 보다 먼저
    ("복합", "ls | xargs kubectl apply -f", "deny"),
    # 래퍼 · 전체 경로
    ("래퍼", 'bash -c "kubectl delete pod x"', "deny"),
    ("래퍼", "sh -c 'git push'", "ask"),
    ("래퍼", "timeout 30 helm install x ./c", "deny"),
    ("래퍼", "env KUBECONFIG=/x kubectl apply -f a", "deny"),
    ("래퍼", "nohup kubectl scale deploy x --replicas=0 &", "deny"),
    ("래퍼", 'cmd.exe /c "kubectl apply -f a"', "deny"),
    ("래퍼", 'powershell.exe -Command "helm.exe upgrade a ./c"', "deny"),
    ("래퍼", f"{GITEXE} push origin main", "ask"),
    ("래퍼", f"{SVN} commit -F m.txt a", "ask"),
    ("래퍼", f"{SVN} status -v", None),
    ("래퍼", "/usr/local/bin/kubectl apply -f a", "deny"),
    ("래퍼", "eval 'git commit -m x'", "ask"),
]

BAD_INPUTS = [
    ("빈 입력", ""),
    ("깨진 JSON", "{not json"),
    ("tool_input 없음", json.dumps({"tool_name": "Bash"})),
    ("command 없음", json.dumps({"tool_name": "Bash", "tool_input": {}})),
    ("command 숫자", json.dumps({"tool_name": "Bash", "tool_input": {"command": 1}})),
    ("JSON 배열", "[]"),
]


def main():
    fails = 0
    total = 0
    for kind, cmd, expected in CASES:
        total += 1
        got = decision_of(bash(cmd))
        ok = got == expected
        fails += not ok
        print(f"{'PASS' if ok else 'FAIL'} [{kind}] {cmd!r} → {got} (기대 {expected})")
    for name, raw in BAD_INPUTS:
        total += 1
        got = decision_of(raw)
        ok = got == "ask"
        fails += not ok
        print(f"{'PASS' if ok else 'FAIL'} [입력 이상] {name} → {got} (기대 ask)")
    print(f"\n합계 {total}건, 실패 {fails}건")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
