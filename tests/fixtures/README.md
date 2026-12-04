# Regression fixtures

Frozen baselines for shared data and core behaviour. Update a fixture only with an
intentional, reviewed change to the behaviour it protects, in the same change.

| Fixture | Freezes | Checked by |
| --- | --- | --- |
| `method-parameters.json` | The 19 adhan-js 4.4.6 method parameter sets, including factory identity and method corrections | `site/tests/methods.ts` |
| `text-output-keys.json`, `text-output-hashes.json` | Compiled Java output of the 174 plain text methods for Arabic/English × Western/Eastern digits, including digit/punctuation and null parameters | `tests/test_text.py` |
| `text-format-hashes.json`, `site-text-format-hashes.json` | Native and preview formatter output: both languages and digit modes, empty values, minute thresholds and plurals, signed offsets, radio states, method angles and compass sectors | `tests/test_text.py`, `site/tests/text-format.ts` |
| `sacred-text-hashes.json` | Exact UTF-8 code points of the An-Nisa 4:103 verse, including its three lines, and the adhan call | `tools/catalogs.test.mjs` |
| `reminder-events.json` | Count and SHA-256 of 5,190 LG next-event cases (adhan-js 4.4.6, fixed UTC+2 preference): reminders, adhan and announcement combinations, bell masks and exact boundaries | `platforms/webos/test-reminders.cjs` |

A sacred-text change needs an explicit religious-text review; a visually similar
character is not acceptable. Native reminder policy is checked separately by
`tests/RemindersCheck.java`.
