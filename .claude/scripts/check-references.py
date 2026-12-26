#!/usr/bin/env python3
"""문서와 소스 주석이 근거로 든 기존 코드가 참고 기준에 맞는지 svn blame으로 확인함 (CLAUDE.md 5절, ADR-018).

사용법 (api_gateway 폴더에서)
  python3 .claude/scripts/check-references.py                 문서와 소스 주석 전체
  python3 .claude/scripts/check-references.py <파일> ...       고른 파일만
  python3 .claude/scripts/check-references.py --all <파일>     맞는 것도 모두 출력

실행 시점: 계획에서 근거를 들 때, 문서를 커밋하기 전. SVN 접속이 필요함.

결과
  맞음        근거로 든 줄이 모두 참고 기준에 맞음
  섞임        줄 번호 없이 클래스만 적었고, 그 파일의 일부 줄이 기준에 맞지 않음 → 줄 번호를 적으면 정확히 봄
  맞지 않음    근거로 든 줄(줄 번호가 없으면 파일의 절반 이상)이 참고 기준에 맞지 않음
  약속        기준에 맞지 않지만 지금 동작하는 약속이라 그대로 맞추는 것 (reference-contracts.json)
  줄이 파일 밖  적힌 줄 번호가 파일보다 큼
  확인 못 함   SVN 조회 실패나 시간 초과. 통과로 세지 않음

끝나는 값: 0 = 문제 없음, 1 = 맞지 않음, 줄이 파일 밖, 확인 못 함이 있음, 2 = 실행할 수 없음
뺄 계정은 Git에 올리지 않는 .claude/excluded-authors.local에서 읽고(한 줄에 하나) 출력에 찍지 않음.
"""
import collections
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ElementTree
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

MODULE = Path(__file__).resolve().parents[2]
WORKSPACE = MODULE.parent.parent
WOORI = 'tradegene_woori'
# 줄에 이 말이 있으면 그 저장소에서 찾음. 없으면 tradegene_woori
REPOSITORIES = {'tradegene': re.compile(r'하나은행'), 'tradegene_kdb': re.compile(r'산업은행|(?<![A-Za-z_])kdb(?![A-Za-z_])')}
SKIPPED_MODULES = re.compile(r'^(api_gateway|branches|algorithm_simulator.*|_algo.*|k8s|0\.etc|tradegene-web|tradegene-desktop|\..*)$')
SHORT_NAMES = {'BM': 'bond_market_making_order', 'RM': 'risk_management', 'ST': 'tradegene-starter', 'starter': 'tradegene-starter'}
DEFAULT_TARGETS = re.compile(r'(?:CLAUDE|README|docs/glossary|docs/ai-context/[^/]+|docs/adr/[^/]+|docs/learning/[^/]+|guide/[^/]+)\.md'
                             r'|src/(?:main|test)/.+\.java')
SVN = '/mnt/c/Program Files/TortoiseSVN/bin/svn.exe'
BLAME_SECONDS = 25
BLAME_WORKERS = 8

CLASS_NAME = re.compile(r'(?<![A-Za-z0-9_])[A-Z][a-z0-9]+(?:[A-Z][A-Za-z0-9]*)+(?![A-Za-z0-9_])')
CONFIG_NAME = re.compile(r'(?<![A-Za-z0-9_-])application(?:-[a-z]+)*\.(?:properties|yml)')
LINES_AFTER_NAME = r'(?:\.java)?`?((?:[ :·~,\-()행]|\d)*)'

OK, MIXED, BAD, CONTRACT, OUTSIDE, UNKNOWN = '맞음', '섞임', '맞지 않음', '약속', '줄이 파일 밖', '확인 못 함'
FAILURES = (BAD, OUTSIDE, UNKNOWN)

Reference = collections.namedtuple('Reference', 'source line name path ranges')


def read_excluded(path):
    if not path.is_file():
        raise SystemExit(f'{path.name} 파일이 없음: 참고 기준에서 뺄 SVN 계정을 한 줄에 하나씩 적어 {path.parent}에 둠')
    names = {line.strip() for line in path.read_text(encoding='utf-8').splitlines()} - {''}
    if not names:
        raise SystemExit(f'{path.name} 파일이 비어 있음')
    return names


def line_ranges(text, name):
    """이름 바로 뒤에 적힌 줄 번호. 예: `Foo.java` 28~29·41 → [(28, 29), (41, 41)]"""
    ranges = []
    for match in re.finditer(re.escape(name) + LINES_AFTER_NAME, text):
        for start, end in re.findall(r'(\d+)(?:[~\-](\d+))?', match.group(1)):
            ranges.append((int(start), int(end or start)))
    return ranges


def gateway_files():
    """이 모듈에서 Git이 관리하거나 새로 만든 파일. 폴더를 훑는 것보다 빠름."""
    result = subprocess.run(['git', '-c', 'core.quotePath=false', 'ls-files', '-co', '--exclude-standard'], cwd=MODULE,
                            capture_output=True, text=True, check=True)
    return [name for name in dict.fromkeys(result.stdout.splitlines()) if (MODULE / name).is_file()]


def modules_of(root):
    return sorted(p.name for p in root.iterdir() if p.is_dir() and not SKIPPED_MODULES.match(p.name) and (p / 'src/main').is_dir())


def index_module(root, module):
    """src/main 아래 파일 이름 → 저장소 기준 경로"""
    found = []
    for folder, _, files in os.walk(root / module / 'src/main'):
        for name in files:
            if name.endswith('.java') or CONFIG_NAME.fullmatch(name):
                found.append((name.removesuffix('.java'), os.path.relpath(os.path.join(folder, name), root).replace(os.sep, '/')))
    return found


def build_index(roots):
    jobs = [(name, root, module) for name, root in roots.items() for module in modules_of(root)]
    index = {name: collections.defaultdict(list) for name in roots}
    with ThreadPoolExecutor(16) as pool:
        for (name, _, _), files in zip(jobs, pool.map(lambda job: index_module(job[1], job[2]), jobs)):
            for key, path in files:
                index[name][key].append(path)
    return index


def named_modules(text, modules):
    found = {m for m in modules if re.search(r'(?<![A-Za-z_-])' + re.escape(m) + r'(?![A-Za-z_-])', text)}
    return found | {full for short, full in SHORT_NAMES.items() if re.search(r'(?<![A-Za-z_-])' + short + r'(?![A-Za-z_-])', text)}


def find_references(source, text, index, own_classes):
    """글에서 기존 코드를 가리키는 곳을 모음. 게이트웨이에도 있는 이름은 모듈 이름이 같은 줄에 있을 때만 봄."""
    modules = {path.split('/')[0] for files in index.values() for paths in files.values() for path in paths}
    references = []
    for number, line in enumerate(text.split('\n'), 1):
        if source.endswith('.java') and not re.search(r'//|\*', line):
            continue
        repositories = [name for name, pattern in REPOSITORIES.items() if name in index and pattern.search(line)]
        named = None
        for name in sorted(set(CLASS_NAME.findall(line)) | set(CONFIG_NAME.findall(line))):
            if named is None:
                named = named_modules(line, modules)
            for repository in repositories + [WOORI]:
                paths = index[repository].get(name, [])
                in_named = [p for p in paths if p.split('/')[0] in named]
                if not in_named and (name in own_classes or CONFIG_NAME.fullmatch(name)):
                    continue
                paths = in_named or paths
                if paths:
                    references += [Reference(source, number, name, f'{repository}/{p}', tuple(line_ranges(line, name))) for p in paths]
                    break
    return references


def blame(path):
    """줄마다 뺄 계정인지 볼 수 있게 작성자 목록을 돌려줌. 실패하면 None."""
    repository, relative = path.split('/', 1)
    try:
        result = subprocess.run([SVN, 'blame', '--xml', '--non-interactive', relative], cwd=WORKSPACE / repository,
                                capture_output=True, timeout=BLAME_SECONDS)
        if result.returncode != 0:
            return None
        entries = ElementTree.fromstring(result.stdout).iter('entry')
        return [entry.findtext('commit/author') for entry in entries]
    except (subprocess.TimeoutExpired, ElementTree.ParseError, OSError):
        return None


def judge(reference, authors, excluded, contracts):
    if not authors:
        return UNKNOWN
    if any(end > len(authors) for _, end in reference.ranges):
        return OUTSIDE
    if reference.ranges:
        lines = [author for start, end in reference.ranges for author in authors[start - 1:end]]
        bad = any(author in excluded for author in lines)
        result = BAD if bad else OK
    else:
        count = sum(author in excluded for author in authors)
        result = OK if count == 0 else BAD if count * 2 >= len(authors) else MIXED
    is_contract = reference.name in contracts.get(reference.path.split('/')[1], {})
    return CONTRACT if result in (BAD, MIXED) and is_contract else result


def split_same_names(references, authors):
    """같은 이름의 클래스가 여러 모듈에 있으면, 줄 번호가 들어가는 파일만 가리킨 것으로 봄. 들어가는 파일이 없으면 그대로 둠."""
    groups = collections.defaultdict(list)
    for reference in references:
        groups[reference.source, reference.line, reference.name].append(reference)
    result = []
    for group in groups.values():
        def fits(reference, line_range):
            return authors[reference.path] is None or line_range[1] <= len(authors[reference.path])
        kept = []
        for reference in group:
            lost = tuple(r for r in reference.ranges if not fits(reference, r) and any(fits(other, r) for other in group))
            ranges = tuple(r for r in reference.ranges if r not in lost)
            if ranges or not lost:
                kept.append(reference._replace(ranges=ranges))
        result += kept
    return result


def main(arguments):
    show_all = '--all' in arguments
    targets = [a for a in arguments if a != '--all']
    excluded = read_excluded(MODULE / '.claude/excluded-authors.local')
    contracts = json.loads((Path(__file__).parent / 'reference-contracts.json').read_text(encoding='utf-8'))
    if not Path(SVN).is_file():
        raise SystemExit('svn.exe가 없음')
    roots = {name: WORKSPACE / name for name in (WOORI, *REPOSITORIES)}
    missing = [name for name, root in roots.items() if not root.is_dir()]
    if missing:
        raise SystemExit(f'저장소 폴더가 없음: {missing}')

    gateway = gateway_files()
    files = [Path(t).resolve() for t in targets] or [MODULE / name for name in gateway if DEFAULT_TARGETS.fullmatch(name)]
    own = {Path(name).stem for name in gateway if name.endswith('.java')}
    index = build_index(roots)
    references = []
    for file in files:
        references += find_references(os.path.relpath(file, MODULE), file.read_text(encoding='utf-8'), index, own)

    paths = sorted({r.path for r in references})
    with ThreadPoolExecutor(BLAME_WORKERS) as pool:
        authors = dict(zip(paths, pool.map(blame, paths)))
        # 여러 개를 함께 부르다 시간을 넘긴 것은 한 번 더 봄
        failed = [p for p in paths if authors[p] is None]
        authors.update(zip(failed, pool.map(blame, failed)))

    references = split_same_names(references, authors)
    counts = collections.Counter()
    for reference in references:
        result = judge(reference, authors[reference.path], excluded, contracts)
        counts[result] += 1
        if show_all or result in FAILURES or result == MIXED:
            lines = ', '.join(f'{a}~{b}' if a != b else str(a) for a, b in reference.ranges) or '줄 번호 없음'
            print(f'[{result}] {reference.source}:{reference.line} → {reference.path} ({lines})')
    print(f'글 {len(files)}개, 근거 {len(references)}개, 기존 파일 {len(paths)}개: '
          + ', '.join(f'{name} {counts[name]}' for name in (OK, CONTRACT, MIXED, BAD, OUTSIDE, UNKNOWN)))
    return 1 if any(counts[name] for name in FAILURES) else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
