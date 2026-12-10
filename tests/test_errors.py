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
    found = []
    for match in CATCH.finditer(text):
        declaration = match.group(1)
        if outcome(declaration):
            continue
        expected = report(declaration) if callable(report) else report
        reports = expected if callable(expected) else expected.search
        if not reports(body(text, match.end())):
            found.append(text.count('\n', 0, match.start()) + 1)
    return found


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


def java_throwable_report(declaration, redact=False):
    error = re.escape(declaration.split()[-1])
    safe = rf'PhoneFailure\.redact\(\s*{error}\s*\)'
    cause = safe if redact else rf'(?:{error}|{safe})'
    rethrow = '' if redact else rf'\bthrow\s+{error}\s*;|'
    return re.compile(rethrow + rf'\bthrow\s+new\s+[\w.]+\s*\(\s*(?:[^;]+,\s*)?{cause}\s*\)\s*;'
                      rf'|\bLog\.[ewi]\([^;]*,\s*{cause}\s*\)\s*;')


def java_private_report(declaration):
    error = re.escape(declaration.split()[-1])
    report = java_throwable_report(declaration, redact=True)
    allowed_use = re.compile(rf'\bPhoneFailure\.(?:redact|dnsSuffix)\(\s*{error}\s*\)'
                             rf'|\b{error}\.getClass\(\)\.getSimpleName\(\)')
    raw_use = re.compile(rf'\b{error}\b')

    def is_safe(code):
        return bool(report.search(code)) and not raw_use.search(allowed_use.sub('', code))

    return is_safe


def private_offenders(text):
    return offenders(text, java_private_report, lambda _: False)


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

    def test_phone_comparison_and_palette_errors_report_details(self):
        for statement, expected in [
            ('Log.w(TAG, "Read failed: " + error.getClass().getSimpleName());', [1]),
            ('Log.w(TAG, error.getMessage());', [1]),
            ('Log.w(TAG, String.format("%s", error));', [1]),
            ('throw new IOException("Read failed: " + error.getClass().getSimpleName());', [1]),
            ('throw new IOException(String.format("%s", error));', [1]),
            ('throw new IOException("Read failed", other);', [1]),
            ('throw other;', [1]),
            ('throw error;', []),
            ('throw new IllegalStateException(error);', []),
            ('throw new IOException("Read failed", PhoneFailure.redact(error));', []),
            ('Log.w(TAG, "Read failed", error);', []),
            ('Log.w(TAG, "Read failed", PhoneFailure.redact(error));', []),
        ]:
            with self.subTest(statement=statement):
                java = 'try { open(); } catch (IOException error) { ' + statement + ' }'
                self.assertEqual(expected, offenders(java, java_throwable_report, java_outcome))
        package = ROOT / 'companion/android/src/main/java/tv/miqat/companion'
        for name in ['PhoneOnlinePrayerUi.java', 'PhoneStore.java', 'PhoneAppearance.java']:
            with self.subTest(file=name):
                self.assertEqual([], offenders((package / name).read_text(encoding='utf-8'),
                                              java_throwable_report, java_outcome))

    def test_phone_input_failures_redact_the_report(self):
        for statement, expected in [
            ('Log.w(TAG, "Read failed", error);', [1]),
            ('throw new IOException("Read failed", error);', [1]),
            ('throw error;', [1]),
            ('Log.w(TAG, error.getMessage(), PhoneFailure.redact(error));', [1]),
            ('Log.w(TAG, "Read failed", PhoneFailure.redact(error)); Log.w(TAG, "Raw failure", error);', [1]),
            ('Log.w(TAG, "Read failed" + PhoneFailure.dnsSuffix(error), PhoneFailure.redact(error));', []),
        ]:
            with self.subTest(statement=statement):
                java = 'try { open(); } catch (IOException error) { ' + statement + ' }'
                self.assertEqual(expected, private_offenders(java))
        separate = '\n'.join([
            'try { read(); } catch (IOException error) { Log.w(TAG, "Read failed", PhoneFailure.redact(error)); }',
            'catch (SecurityException error) { Log.w(TAG, "Read denied", error); }',
            'catch (NumberFormatException error) { Log.w(TAG, "Invalid number", error); }',
        ])
        self.assertEqual([2, 3], private_offenders(separate))
        redacted_numeric = ('try { read(); } catch (NumberFormatException error) {'
                            ' Log.w(TAG, "Invalid number", PhoneFailure.redact(error)); }')
        self.assertEqual([], private_offenders(redacted_numeric))
        package = ROOT / 'companion/android/src/main/java/tv/miqat/companion'
        for name in ['PhoneOnlinePrayerUi.java', 'PhoneStore.java']:
            with self.subTest(file=name):
                text = (package / name).read_text(encoding='utf-8')
                self.assertEqual([], private_offenders(text))

        store = (package / 'PhoneStore.java').read_text(encoding='utf-8')
        read = re.search(r'\bPhoneStore\s+read\([^)]*\)[^{]*\{', store)
        self.assertIsNotNone(read)
        self.assertIsNotNone(CATCH.search(body(store, read.end())))

        appearance = (package / 'PhoneAppearance.java').read_text(encoding='utf-8')
        for name in ['editPalette', 'importPalette']:
            with self.subTest(method=name):
                method = re.search(r'\bvoid\s+' + name + r'\([^)]*\)\s*\{', appearance)
                self.assertIsNotNone(method)
                source = body(appearance, method.end())
                if name == 'editPalette':
                    before_view = re.split(r'\bnew\s+ScrollView\b', source, maxsplit=1)
                    self.assertEqual(2, len(before_view))
                    source = before_view[0]
                self.assertIsNotNone(CATCH.search(source))
                self.assertEqual([], private_offenders(source))

    def test_lg_catches_rethrow_or_log(self):
        self.assertEqual([], silent(JS, '.js', JS_REPORT, lambda declaration: False))


if __name__ == '__main__':
    unittest.main()
