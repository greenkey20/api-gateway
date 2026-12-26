"""check-references.py 테스트 (SVN 접속 없음). 실행: python3 -m unittest discover -s .claude/scripts"""
import collections
import importlib.util
import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

spec = importlib.util.spec_from_file_location('check_references', Path(__file__).with_name('check-references.py'))
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

EXCLUDED = {'excluded'}
FOO = 'common/src/main/java/com/tradegene/common/FooService.java'


def index(**repositories):
    result = {name: collections.defaultdict(list) for name in (check.WOORI, *check.REPOSITORIES)}
    for name, files in repositories.items():
        result[name].update(files)
    return result


def reference(ranges=(), name='FooService', path=f'tradegene_woori/{FOO}'):
    return check.Reference('a.md', 1, name, path, tuple(ranges))


class LineRangesTest(unittest.TestCase):
    def test_이름_뒤의_줄_번호(self):
        self.assertEqual([(28, 29), (41, 41)], check.line_ranges('`FooService.java` 28~29·41행', 'FooService'))
        self.assertEqual([(302, 325)], check.line_ranges('FooService.java:302-325 (설명)', 'FooService'))

    def test_다른_말_뒤의_숫자는_줄_번호가_아님(self):
        self.assertEqual([], check.line_ranges('`FooService`는 40개 중 38개', 'FooService'))


class FindReferencesTest(unittest.TestCase):
    def find(self, text, found, own=(), source='a.md'):
        return [(r.name, r.path) for r in check.find_references(source, text, found, set(own))]

    def test_저장소를_적지_않으면_woori에서_찾음(self):
        found = index(tradegene_woori={'FooService': [FOO]}, tradegene={'FooService': [FOO]})
        self.assertEqual([('FooService', f'tradegene_woori/{FOO}')], self.find('`FooService`를 봄', found))

    def test_은행을_적으면_그_저장소에서_찾음(self):
        found = index(tradegene_woori={'FooService': [FOO]}, tradegene={'FooService': [FOO]}, tradegene_kdb={'FooService': [FOO]})
        self.assertEqual([('FooService', f'tradegene/{FOO}')], self.find('하나은행의 `FooService`', found))
        self.assertEqual([('FooService', f'tradegene_kdb/{FOO}')], self.find('kdb `FooService`', found))

    def test_게이트웨이에도_있는_이름은_모듈을_적었을_때만_봄(self):
        found = index(tradegene_woori={'FooService': [FOO]})
        self.assertEqual([], self.find('`FooService`를 고침', found, own=['FooService']))
        self.assertEqual(1, len(self.find('common의 `FooService`', found, own=['FooService'])))

    def test_소스는_주석만_봄(self):
        found = index(tradegene_woori={'FooService': [FOO]})
        self.assertEqual([], self.find('new FooService();', found, source='A.java'))
        self.assertEqual(1, len(self.find('// FooService와 같음', found, source='A.java')))


class DefaultTargetsTest(unittest.TestCase):
    def test_보는_글(self):
        for name in ['CLAUDE.md', 'docs/adr/ADR-018-java-code-conventions.md', 'guide/api.md', 'src/main/java/com/A.java']:
            self.assertTrue(check.DEFAULT_TARGETS.fullmatch(name), name)
        for name in ['docs/reviews/C-10-review.md', 'docs/verification/a.md', 'CLAUDE.local.md', 'src/main/resources/application.properties']:
            self.assertFalse(check.DEFAULT_TARGETS.fullmatch(name), name)


class JudgeTest(unittest.TestCase):
    def judge(self, authors, ranges=(), contracts=None):
        return check.judge(reference(ranges), authors, EXCLUDED, contracts or {})

    def test_적힌_줄만_봄(self):
        authors = ['a', 'excluded', 'a', 'a']
        self.assertEqual(check.OK, self.judge(authors, [(3, 4)]))
        self.assertEqual(check.BAD, self.judge(authors, [(1, 2)]))

    def test_줄_번호가_없으면_파일_전체를_봄(self):
        self.assertEqual(check.OK, self.judge(['a', None]))
        self.assertEqual(check.MIXED, self.judge(['a', 'a', 'excluded']))
        self.assertEqual(check.BAD, self.judge(['a', 'excluded']))

    def test_지금_동작하는_약속(self):
        contracts = {'common': {'FooService': '이유'}}
        self.assertEqual(check.CONTRACT, self.judge(['excluded'], contracts=contracts))
        self.assertEqual(check.OUTSIDE, self.judge(['excluded'], [(9, 9)], contracts))

    def test_줄이_파일_밖(self):
        self.assertEqual(check.OUTSIDE, self.judge(['a'], [(1, 2)]))

    def test_조회하지_못한_것은_통과가_아님(self):
        self.assertEqual(check.UNKNOWN, self.judge(None))
        self.assertIn(check.UNKNOWN, check.FAILURES)


class SameNameTest(unittest.TestCase):
    A, B = 'tradegene_woori/common/FooService.java', 'tradegene_woori/auth/FooService.java'

    def split(self, *ranges):
        references = [reference(ranges, path=self.A), reference(ranges, path=self.B)]
        return [(r.path, r.ranges) for r in check.split_same_names(references, {self.A: ['a'] * 100, self.B: ['a'] * 50})]

    def test_줄이_들어가는_파일만_봄(self):
        self.assertEqual([(self.A, ((80, 80),))], self.split((80, 80)))
        self.assertEqual([(self.A, ((80, 80), (10, 10))), (self.B, ((10, 10),))], self.split((80, 80), (10, 10)))

    def test_어느_파일에도_없는_줄은_그대로_남김(self):
        self.assertEqual([(self.A, ((200, 200),)), (self.B, ((200, 200),))], self.split((200, 200)))

    def test_조회하지_못한_파일은_빼지_않음(self):
        kept = check.split_same_names([reference([(80, 80)], path=self.A), reference([(80, 80)], path=self.B)], {self.A: ['a'] * 100, self.B: None})
        self.assertEqual([self.A, self.B], [r.path for r in kept])


class ExcludedTest(unittest.TestCase):
    def test_파일이_없거나_비면_멈춤(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'excluded-authors.local'
            with self.assertRaises(SystemExit):
                check.read_excluded(path)
            path.write_text('\n', encoding='utf-8')
            with self.assertRaises(SystemExit):
                check.read_excluded(path)
            path.write_text('one\ntwo\n', encoding='utf-8')
            self.assertEqual({'one', 'two'}, check.read_excluded(path))


class MainTest(unittest.TestCase):
    def run_main(self, authors):
        with tempfile.TemporaryDirectory() as folder:
            document = Path(folder) / 'a.md'
            document.write_text('common `FooService.java` 1행\n', encoding='utf-8')
            output = io.StringIO()
            with mock.patch.object(check, 'read_excluded', return_value=EXCLUDED), \
                    mock.patch.object(check, 'gateway_files', return_value=[]), \
                    mock.patch.object(check, 'build_index', return_value=index(tradegene_woori={'FooService': [FOO]})), \
                    mock.patch.object(check, 'blame', return_value=authors), \
                    mock.patch.object(check, 'SVN', str(document)), redirect_stdout(output):
                return check.main([str(document)]), output.getvalue()

    def test_끝나는_값(self):
        self.assertEqual(0, self.run_main(['a'])[0])
        self.assertEqual(1, self.run_main(['excluded'])[0])
        self.assertEqual(1, self.run_main(None)[0])

    def test_계정_이름을_찍지_않음(self):
        self.assertNotIn('excluded', self.run_main(['excluded'])[1])


if __name__ == '__main__':
    unittest.main()
