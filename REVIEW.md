<!-- agent-governance:review-rules:start -->
## Code Review Rules
These rules apply to every reviewer of this repository, people and bots alike. The agent governance kit keeps
this block; project-specific review guidance goes in `REVIEW.md` outside it.

### Severity
- Important (Codex P0/P1, blocks the merge): a concrete failure on this head within the pull request's intent,
  naming the input or state and the wrong result, or a broken repository rule. Any change outside the intent is
  one Important finding: drop it or move it to its own pull request.
- Nit: an optional improvement, or a risk with no concrete path to failure on this head.
- Pre-existing: a problem in code the pull request did not change.
- Deferred: a real problem outside the intent. It becomes a follow-up issue.
Only Important blocks. Report each problem once and name every place it occurs.

### Intent
The title and the Intent, Acceptance and (for a fix) Cause sections of the description are frozen by the first
review. Review against them. Changing them needs an owner's `Owner OK: intent change` comment; the other sections
may change.

### Dispositions
Before the next round the author answers each Important finding in one comment whose first line is
`Dispositions for head <reviewed head sha>`, then one line each: `F<n>: fixed in <sha>`,
`F<n>: deferred to <#issue | follow-up>: <reason>` or `F<n>: disputed: <reason>`. Raise a disputed finding again
only with new evidence. One disputed or deferred in two rounds waits for an owner's
`Owner ruling on F<n>: upheld` or `Owner ruling on F<n>: overruled`.

### Tests
A new test needs behaviour the pull request changes or a bug it fixes, one focused regression per bug; replacing
or deleting a test beats adding one. Asking for a stronger test or guard is a Nit or Deferred, unless the test
passes on a broken version of the pull request's own change. Process machinery (checkers, ledgers, baselines,
validators of the repository's own process) is a scope finding unless the intent says an owner asked for it.

### Running things
Reviewers do not run tests or builds: the checks in `AGENTS.md` pass before a review and CI runs them. Judge the
Verified and Not verified sections against `VERIFY.md` when the repository has one.
<!-- agent-governance:review-rules:end -->
