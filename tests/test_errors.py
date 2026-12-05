"""Shipped code reports every caught error instead of dropping it."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ['companion/android/src/main', 'companion/android-shared/src/main', 'platforms/android-tv/src/main',
        'installer/src/main']
JS = ['platforms/webos/app', 'platforms/webos/service']
JS_VENDOR = 'platforms/webos/service/vendor'
OUTCOMES = {'NumberFormatException', 'PackageManager.NameNotFoundException', 'NameNotFoundException', 'ReaderException',
            'java.net.ConnectException', 'java.net.SocketTimeoutException', 'java.net.NoRouteToHostException'}
CATCH = re.compile(r'\bcatch\s*\(([^)]*)\)\s*\{')
JAVA_REPORT = re.compile(r'\bthrow\b|\bLog\.[ewi]\(')
JS_REPORT = re.compile(r'\bthrow\b|\bconsole\.(error|warn)\(')


def body(text, start):
    depth, i, quote, code = 1, start, None, []
    while depth:
        c = text[i]
        if quote:
            if c == '\\':
                i += 1
            elif c == quote:
                quote = None
                code.append(c)
        elif text.startswith('//', i):
            i = text.index('\n', i)
            code.append('\n')
        elif text.startswith('/*', i):
            i = text.index('*/', i) + 1
            code.append(' ')
        else:
            if c in '"\'':
                quote = c
            elif c == '{':
                depth += 1
            elif c == '}':
                depth -= 1
            code.append(c)
        i += 1
    return ''.join(code[:-1])


def offenders(text, report, outcome):
    return [text.count('\n', 0, match.start()) + 1 for match in CATCH.finditer(text)
            if not outcome(match.group(1)) and not report.search(body(text, match.end()))]


def silent(paths, suffix, report, outcome):
    found = []
    for base in paths:
        for file in sorted((ROOT / base).rglob('*' + suffix)):
            if JS_VENDOR in file.as_posix():
                continue
            name = file.relative_to(ROOT).as_posix()
            found += [f'{name}:{line}' for line in offenders(file.read_text(encoding='utf-8'), report, outcome)]
    return found


def java_outcome(declaration):
    declaration = re.sub(r'^\s*final\s+', '', declaration)
    types = declaration.rsplit(' ', 1)[0].replace('android.content.pm.', '').split('|')
    return all(kind.strip() in OUTCOMES for kind in types)


class ErrorReporting(unittest.TestCase):
    maxDiff = None

    def test_guard_finds_dropped_errors(self):
        java = '\n'.join([
            'try { a(); } catch (Exception e) { return false; }',
            'try { a(); } catch (IOException e) {',
            "  // don't {care}",
            '  b("}");',
            '}',
            'try { a(); } catch (Exception e) { Log.w(TAG, "a failed", e); }',
            'try { a(); } catch (IllegalStateException e) { throw new IOException(e); }',
            'try { a(); } catch (NumberFormatException e) { return 0; }',
            'try { a(); } catch (NumberFormatException | IOException e) { return 0; }',
            'try { a(); } catch (Exception e) { /* Log.w( */ return 0; }',
            'try { a(); } catch (Exception e) { String s = "throw Log.w("; }',
            'try { a(); } catch (final NumberFormatException e) { return 0; }',
            'try { a(); } catch (java.net.ConnectException | java.net.SocketTimeoutException e) { return false; }'])
        self.assertEqual([1, 2, 9, 10, 11], offenders(java, JAVA_REPORT, java_outcome))
        js = '\n'.join([
            'try { a(); } catch (error) {}',
            'try { a(); } catch (error) { console.error("a failed", error); }',
            'p.catch(function (error) { done(); });',
            "try { a(); } catch (error) { b('console.warn('); }"])
        self.assertEqual([1, 3, 4], offenders(js, JS_REPORT, lambda declaration: False))

    def test_java_catches_rethrow_or_log(self):
        self.assertEqual([], silent(JAVA, '.java', JAVA_REPORT, java_outcome))

    def test_lg_catches_rethrow_or_log(self):
        self.assertEqual([], silent(JS, '.js', JS_REPORT, lambda declaration: False))


if __name__ == '__main__':
    unittest.main()
