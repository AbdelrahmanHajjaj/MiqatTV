"""Review gate for pull requests, run by .github/workflows/review-gate.yml from the default branch.

Only the reviewer named in the REVIEW_GATE_REVIEWER repository variable sets review labels, never on a head it pushed;
labels added by other bots or apps are removed, labels added by people stay but never count. The label names come from
the REVIEW_GATE_LABELS repository variable (JSON with approved, approved_with_comments and changes_requested).
Review labels go when the head differs in patch from the head the reviewer last ruled on (a rebase keeps them), and
when added before the latest base branch change. The review-gate commit status passes
only with an approving label and the reviewer's approval of the current head. A merge into the default branch without
both opens an issue, checked by the push the merge makes.

Pull request and review events run the empty review-gate-trigger workflow, whose completion starts the gate's
workflow_run from the default branch: GitHub blocks pull_request_target in public repositories by default. The run
checks the pull request's current state, never the event.

The reviewer's approval is a native pull request review: the reviewer's latest approving or changes-requesting review
of the current head, or of an earlier head with the same patch, decides. GitHub records a review's commit, so it can't
be retargeted. No head approved this way may have been pushed by the reviewer.

A pull request that changes a path listed in .agents/owner-approval on its base or default branch also needs an owner's
approval, and so does a risky one: it changes a workflow, the gate's copy in .github/review-gate or .agents, or one of
the reviewer's sensitive paths, or it deletes 50 or more files or 20% or more of the files at its base (only the first
when GitHub cuts the base tree short). The status names the rule that fired. The approval is the latest native review
of an owner that approves the current head, or an earlier head with the same patch.
An owner's OK confirmed at the kit's checkpoint counts as that owner's approving review: the post workflow checks that an
owner sent it, and the reviewer posts it as a review comment on the head.
Owners are the owning user of a user's repository, and for an organization's repository the logins in the
REVIEW_GATE_OWNERS repository variable. Only user accounts count, never apps, bots or the reviewer. Reviews from before
the latest base change never count.
Uses the Python standard library only and never runs pull request code.
"""

import base64
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from urllib.parse import quote

import owner_approval

ROLES = ("approved", "approved_with_comments", "changes_requested")
DEFAULT_LABELS = dict(zip(ROLES, ("Approved", "Approved with Comments", "Changes Requested")))
VERDICT_ROLES = {"APPROVED": "approved", "APPROVED WITH COMMENTS": "approved_with_comments",
                 "NEEDS FIXES": "changes_requested"}
REVIEW_EVENTS = {"APPROVED": "APPROVE", "APPROVED WITH COMMENTS": "APPROVE", "NEEDS FIXES": "REQUEST_CHANGES"}
LABELS_VARIABLE = "REVIEW_GATE_LABELS"
CONTEXT = "review-gate"
DECISIONS = ("APPROVED", "CHANGES_REQUESTED")
SUBMITTED = (*DECISIONS, "DISMISSED")
HUNK_HEADER = re.compile(r"^@@ -\d+(?:,\d+)? \+\d+(?:,\d+)? @@", re.MULTILINE)
COMPARE_FILE_LIMIT = 300
PULL_FILE_LIMIT = 3000
DELETED_FILES = 50
DELETED_SHARE = 20
OWNER_LOGIN = re.compile(r"[A-Za-z0-9][A-Za-z0-9-]{0,38}")
SHA = re.compile(r"[0-9a-f]{40}")
PUSH_LOOKUPS = 3
PUSH_WAIT = 10
KIT_RECORD = ".github/review-gate/kit-files.json"
BLOCK_FILES = ("REVIEW.md", "AGENTS.md")
RULES_START, RULES_END = "<!-- agent-governance:review-rules:start -->", "<!-- agent-governance:review-rules:end -->"
RULES_BLOCK = re.compile(re.escape(RULES_START) + r".*?" + re.escape(RULES_END), re.DOTALL)
DRIFT_CHECK = "review-gate kit files"


class ApiError(Exception):
    def __init__(self, status, message):
        super().__init__(f"GitHub answered {status}: {message}")
        self.status = status


class Api:
    """The few GitHub REST calls the gate makes with the workflow's token."""

    def __init__(self, repository, token, url="https://api.github.com"):
        self.repository, self.token, self.url = repository, token, url.rstrip("/")

    def request(self, method, path, body=None):
        return self.call(method, f"repos/{self.repository}/{path}", body)

    def call(self, method, path, body=None):
        headers = {"Accept": "application/vnd.github+json", "Authorization": f"Bearer {self.token}",
                   "User-Agent": "review-gate", "X-GitHub-Api-Version": "2022-11-28"}
        data = None if body is None else json.dumps(body).encode("utf-8")
        if data is not None:
            headers["Content-Type"] = "application/json"
        request = urllib.request.Request(f"{self.url}/{path}", data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                content = response.read()
        except urllib.error.HTTPError as error:
            with error:
                raise ApiError(error.code, f"{method} {path.split('?')[0]}") from None
        return json.loads(content) if content else None

    def pull(self, number):
        return self.request("GET", f"pulls/{number}")

    def pages(self, path):
        found, page = [], 1
        while True:
            batch = self.request("GET", f"{path}{'&' if '?' in path else '?'}per_page=100&page={page}")
            found += batch
            if len(batch) < 100:
                return found
            page += 1

    def reviews(self, number):
        return self.pages(f"pulls/{number}/reviews")

    def events(self, number):
        return self.pages(f"issues/{number}/events")

    def activity(self, branch):
        return self.request("GET", f"activity?ref={quote('refs/heads/' + branch, safe='')}&per_page=100")

    def pulls_from(self, owner, branch):
        return self.pages(f"pulls?state=all&head={quote(owner + ':' + branch, safe='')}")

    def compare(self, base, head):
        return self.request("GET", f"compare/{quote(base, safe='/')}...{head}")

    def files(self, number):
        return self.pages(f"pulls/{number}/files")

    def file(self, path, ref):
        """A file's bytes on a branch, or None when it is not there."""
        try:
            found = self.request("GET", f"contents/{quote(path)}?ref={quote(ref, safe='')}")
        except ApiError as error:
            if error.status == 404:
                return None
            raise
        if not isinstance(found, dict) or found.get("type") != "file":
            return None
        return base64.b64decode(found.get("content") or "")

    def remove_label(self, number, name):
        try:
            self.request("DELETE", f"issues/{number}/labels/{quote(name, safe='')}")
        except ApiError as error:
            if error.status != 404:
                raise

    def comment(self, number, body):
        self.request("POST", f"issues/{number}/comments", {"body": body})

    def status(self, sha, state, description):
        self.request("POST", f"statuses/{sha}", {"state": state, "context": CONTEXT, "description": description[:140]})

    def alert(self, title, body, sha):
        """Open an issue, or set a failing status on this commit when the repository has issues turned off: the job's
        token can't comment on a commit without contents write."""
        try:
            self.request("POST", "issues", {"title": title, "body": body})
        except ApiError as error:
            if error.status != 410:
                raise
            self.status(sha, "failure", f"{title}. {body}")

    def admin(self, login):
        """Whether this account is an admin of the repository."""
        try:
            found = self.request("GET", f"collaborators/{quote(login, safe='')}/permission")
        except ApiError as error:
            if error.status == 404:
                return False
            raise
        return found.get("permission") == "admin"


def changed_lines(patch):
    """A file patch's added and removed lines in order, without hunk headers or context, so a change of the base
    branch next to them leaves it the same."""
    return "\n".join(line for line in patch.splitlines() if line[:1] in ("+", "-", "\\"))


def with_context(patch):
    """A file patch with its context, without the hunk headers' line numbers, which a change elsewhere shifts."""
    return HUNK_HEADER.sub("@@", patch)


def same_login(first, second):
    return bool(first) and bool(second) and first.lower() == second.lower()


def label_names(pull):
    return [label["name"] for label in pull.get("labels", [])]


def review_labels(value):
    """The review label name of each role from the REVIEW_GATE_LABELS value; an unset value or a missing role keeps
    the default."""
    if not (value or "").strip():
        return dict(DEFAULT_LABELS)
    try:
        found = json.loads(value)
    except ValueError:
        found = None
    if not isinstance(found, dict) or set(found) - set(ROLES) or not all(
            isinstance(name, str) and name.strip() for name in found.values()):
        raise ValueError(f"{LABELS_VARIABLE} must be JSON naming only {', '.join(ROLES)} with label names.")
    labels = {**DEFAULT_LABELS, **{role: name.strip() for role, name in found.items()}}
    if len({name.lower() for name in labels.values()}) != len(ROLES):
        raise ValueError(f"{LABELS_VARIABLE} must give each role its own label.")
    return labels


def owner_logins(text):
    """The user logins in an owners list (commas or spaces between them); app bots never count."""
    return [login for login in re.split(r"[\s,]+", text or "") if OWNER_LOGIN.fullmatch(login)]


def kit_digest(path, data):
    """The sha256 of a file the kit wrote, or of the kit's rules block in a file that is otherwise the repository's own;
    None when the file or the block is gone."""
    if data is None:
        return None
    if path in BLOCK_FILES:
        found = RULES_BLOCK.search(data.decode("utf-8", "surrogateescape").replace("\r\n", "\n"))
        if not found:
            return None
        data = found.group(0).encode("utf-8", "surrogateescape")
    return hashlib.sha256(data).hexdigest()


def sealed(record):
    """The digest of the record's entries, which the record keeps under its own path, so an edit to it names it."""
    return hashlib.sha256(json.dumps(record, sort_keys=True).encode("utf-8")).hexdigest()


def drifted(read):
    """The paths whose kit text no longer matches the kit's record, or the record alone when it was edited, from
    read(path), a file's bytes or None; None when there is no record."""
    data = read(KIT_RECORD)
    if data is None:
        return None
    try:
        record = json.loads(data)
    except ValueError:
        return [KIT_RECORD]
    if not isinstance(record, dict) or record.pop(KIT_RECORD, None) != sealed(record):
        return [KIT_RECORD]
    return [path for path, digest in record.items() if kit_digest(path, read(path)) != digest]


def pushed_head(event):
    """The commit a push event put on the default branch, or None for any other push."""
    head = event.get("after", "")
    if event.get("ref") != f"refs/heads/{event['repository']['default_branch']}" or event.get("deleted") \
            or not SHA.fullmatch(head):
        return None
    return head


class Gate:
    """`owners` is the REVIEW_GATE_OWNERS value, or a function that reads it when an organization's repository needs
    it; `labels` is the REVIEW_GATE_LABELS value or a function reading it."""

    def __init__(self, api, repository, reviewer, owners=None, labels=None):
        self.api, self.repository, self.reviewer = api, repository, (reviewer or "").strip()
        self.owners, self.label_source = owners, labels
        self.log, self._activity, self._reviews, self._labels = [], None, None, None
        self._compares, self._events = {}, {}

    @property
    def labels(self):
        if self._labels is None:
            self._labels = review_labels(self.label_source() if callable(self.label_source) else self.label_source)
        return self._labels

    @property
    def verdict_labels(self):
        return tuple(self.labels.values())

    @property
    def approval_labels(self):
        return (self.labels["approved"], self.labels["approved_with_comments"])

    def held_labels(self, pull):
        return [name for name in label_names(pull) if name in self.verdict_labels]

    def reviewer_labels(self, pull):
        """The pull request's labels that count: every label except review labels not set by the reviewer."""
        setters = self.label_setters(pull["number"])
        return [name for name in label_names(pull)
                if name not in self.verdict_labels or same_login(setters.get(name, (None, None))[0], self.reviewer)]

    def post(self, pull, verdict, body, comments):
        """As the reviewer: post the native review of the pull request's head when there is a body, then make the
        verdict's label the only review label the reviewer holds, after the review, since the gate drops a label set
        before it. Returns the review's address, or an empty string."""
        label = self.labels[VERDICT_ROLES[verdict]]
        posted = self.api.request("POST", f"pulls/{pull['number']}/reviews", {
            "commit_id": pull["head"]["sha"], "event": REVIEW_EVENTS[verdict], "body": body,
            "comments": comments}) if body else None
        own = self.reviewer_labels(pull)
        for name in self.held_labels(pull):
            if (name == label) != (name in own):
                self.api.remove_label(pull["number"], name)
        self.api.request("POST", f"issues/{pull['number']}/labels", {"labels": [label]})
        return (posted or {}).get("html_url", "")

    def note(self, text):
        self.log.append(text)

    def handle(self, name, event):
        """Check the pull requests' current state, whatever the event: GitHub may drop queued runs, so no run relies
        on the event that started it."""
        if name == "push":
            self.check_push(event)
            self.check_drift(event)
            return self.log
        if name != "workflow_run":
            raise ValueError(f"Unexpected event {name}.")
        pulls = [self.api.pull(number) for number in self.pull_numbers(event["workflow_run"])]
        pulls = [pull for pull in pulls if pull["state"] == "open"]
        if len(pulls) > 1:
            numbers = ", ".join(f"#{pull['number']}" for pull in pulls)
            for sha in dict.fromkeys(pull["head"]["sha"] for pull in pulls):
                self.api.status(sha, "failure", f"Not approved: open pull requests {numbers} share this head.")
            self.note(f"status failure: {numbers} share a head")
        elif pulls:
            self.enforce(pulls[0])
            self.publish(pulls[0])
        return self.log

    def pull_numbers(self, run):
        """The pull requests of the trigger run. GitHub lists none for a fork's head, so those are found by the head's
        branch and commit."""
        listed = [pull["number"] for pull in run.get("pull_requests") or []]
        owner = ((run.get("head_repository") or {}).get("owner") or {}).get("login")
        if listed or not owner or not run.get("head_branch"):
            return listed
        return [pull["number"] for pull in self.api.pulls_from(owner, run["head_branch"])
                if pull["head"]["sha"] == run.get("head_sha")]

    def remove(self, pull, labels, reason):
        if not labels:
            return
        for name in labels:
            self.api.remove_label(pull["number"], name)
        pull["labels"] = [label for label in pull["labels"] if label["name"] not in labels]
        self.api.comment(pull["number"], f"Removed {', '.join(labels)}: {reason}.")
        self.note(f"removed {', '.join(labels)}: {reason}")

    def enforce(self, pull):
        """Remove review labels other bots or apps set, approvals of a head the reviewer pushed, and the reviewer's
        review labels from before a real change: the head the reviewer last ruled on differs in patch from the current
        head. Labels people add stay, and never count."""
        held = self.held_labels(pull)
        if not held:
            return
        setters = self.label_setters(pull["number"])
        for name in held:
            login, kind = setters.get(name, (None, None))
            if kind == "Bot" and not same_login(login, self.reviewer):
                self.remove(pull, [name], f"only {self.reviewer or 'the reviewer'} sets review labels among bots, "
                                          f"not {login}")
        changed = self.base_change(pull["number"])
        if changed is not None:
            added = {(entry.get("label") or {}).get("name"): entry.get("created_at")
                     for entry in self.events(pull["number"]) if entry.get("event") == "labeled"}
            self.remove(pull, [name for name in self.held_labels(pull) if (added.get(name) or "") <= changed],
                        f"the base changed to {pull['base']['ref']}. Review it again")
        if not self.reviewer:
            return
        sha = pull["head"]["sha"]
        approvals = [name for name in self.own_labels(pull, setters) if name in self.approval_labels]
        if approvals and same_login(self.pusher(pull), self.reviewer):
            self.remove(pull, approvals, f"{self.reviewer} pushed head {sha} and cannot approve it")
        reviewed = self.last_reviewed(pull["number"])
        if reviewed and reviewed != sha and self.own_labels(pull, setters):
            if self.same_patch(pull["base"]["ref"], reviewed, sha):
                self.note(f"kept labels: {sha} has the same patch as {reviewed}")
            else:
                self.remove(pull, self.own_labels(pull, setters),
                            f"new changes in {sha} since the review of {reviewed}. Review this head again")

    def own_labels(self, pull, setters):
        return [name for name in self.held_labels(pull)
                if same_login(setters.get(name, (None, None))[0], self.reviewer)]

    def events(self, number):
        if number not in self._events:
            self._events[number] = self.api.events(number)
        return self._events[number]

    def label_events(self, number):
        """Each label added to the pull request, in order: (label, login of who added it, their account type)."""
        return [((entry.get("label") or {}).get("name"), (entry.get("actor") or {}).get("login"),
                 (entry.get("actor") or {}).get("type"))
                for entry in self.events(number) if entry.get("event") == "labeled"]

    def label_setters(self, number):
        """Who added each label last: label -> (login, account type)."""
        return {name: (login, kind) for name, login, kind in self.label_events(number)}

    def base_change(self, number):
        """When the base branch last changed, or None."""
        return max((entry.get("created_at") or "" for entry in self.events(number)
                    if entry.get("event") == "base_ref_changed"), default=None)

    def pusher(self, pull, sha=None):
        """Who pushed a head of the pull request (the current one by default): the repository activity for the head
        branch, else the pull request's author."""
        head, sha = pull["head"], sha or pull["head"]["sha"]
        if (head.get("repo") or {}).get("full_name", "").lower() == self.repository.lower():
            if self._activity is None:
                self._activity = self.api.activity(head["ref"])
            for entry in self._activity:
                if entry.get("after") == sha and entry.get("actor"):
                    return entry["actor"]["login"]
        return pull["user"]["login"]

    def compared(self, base, head):
        if (base, head) not in self._compares:
            try:
                self._compares[base, head] = self.api.compare(base, head)
            except ApiError as error:
                self.note(f"could not compare {head}: {error}")
                self._compares[base, head] = None
        return self._compares[base, head]

    def patch(self, base, head, shown):
        files = (self.compared(base, head) or {}).get("files")
        if files is None or len(files) >= COMPARE_FILE_LIMIT:
            return None
        return sorted((entry["filename"], entry.get("previous_filename") or "", entry["status"],
                       shown(entry["patch"]) if "patch" in entry else "blob " + entry.get("sha", ""))
                      for entry in files)

    def only_merged(self, base, before, after):
        """Whether every commit `after` gained since `before` that the base lacks is a merge, so the pull request's own
        change can differ from the approved one only in context the base changed."""
        since, own = self.compared(before, after), self.compared(base, after)
        if not since or not own or any(len(found.get("commits") or []) != found.get("total_commits")
                                       for found in (since, own)):
            return False
        mine = {commit["sha"] for commit in own["commits"]}
        return all(len(commit.get("parents") or []) > 1 for commit in since["commits"] if commit["sha"] in mine)

    def same_patch(self, base, before, after):
        """Whether the two heads change the same lines against the base. Context counts unless the later head only
        merged the base, as a commit of the pull request's own could move a line among the same context."""
        old = self.patch(base, before, with_context)
        if old is not None and old == self.patch(base, after, with_context):
            return True
        old = self.patch(base, before, changed_lines)
        return (old is not None and old == self.patch(base, after, changed_lines)
                and self.only_merged(base, before, after))

    def reviews(self, number):
        """Each submitted review that approves, requests changes or was dismissed, in order, with an owner's confirmed
        OK as that owner's approving review."""
        if self._reviews is None:
            self._reviews = [review for review in map(self.confirmed, self.api.reviews(number))
                             if review.get("state") in SUBMITTED]
        return self._reviews

    def confirmed(self, review):
        """The review, or the owner's approval it records when it is the reviewer's comment of an owner's confirmed OK.
        Only an app's comment counts: the reviewer's verdicts carry text any member can send, and in user identity mode
        the reviewer can be a person."""
        found = owner_approval.CONFIRMED.fullmatch((review.get("body") or "").strip())
        user = review.get("user") or {}
        if not found or review.get("state") != "COMMENTED" or user.get("type") != "Bot" or not same_login(
                user.get("login"), self.reviewer):
            return review
        return {**review, "state": "APPROVED", "user": {"login": found.group(1), "type": "User"}}

    def reviews_by(self, number, login, users_only=False):
        return [review for review in self.reviews(number)
                if same_login((review.get("user") or {}).get("login"), login)
                and (not users_only or review["user"].get("type") == "User")]

    def decisions(self, number, login, users_only=False):
        """The account's approving and changes-requesting reviews in order, without those from before the latest base
        change: an approval covers the diff against the base it was given for."""
        since = self.base_change(number)
        return [review for review in self.reviews_by(number, login, users_only) if review["state"] in DECISIONS
                and (since is None or (review.get("submitted_at") or "") > since)]

    def last_reviewed(self, number):
        found = [review for review in self.reviews_by(number, self.reviewer) if review["state"] in DECISIONS]
        return found[-1]["commit_id"] if found else None

    def approved_commit(self, pull, login, sha=None, users_only=False):
        """The commit of the account's latest approving or changes-requesting review of the head, or of an earlier head
        with the same patch, when that review approves it; otherwise None. The one check for the reviewer's approval
        and an owner's. Reviews are read newest first and the first that covers the head decides, so older heads are
        compared with the base only until then."""
        sha = sha or pull["head"]["sha"]
        compared = set()
        for review in reversed(self.decisions(pull["number"], login, users_only)):
            commit = review["commit_id"]
            if commit in compared:
                continue
            if commit == sha or self.same_patch(pull["base"]["ref"], commit, sha):
                return commit if review["state"] == "APPROVED" else None
            compared.add(commit)
        return None

    def approval_problem(self, pull, sha=None):
        """Why the reviewer's approval of this head (the current one by default) is not valid."""
        sha = sha or pull["head"]["sha"]
        approved = self.approved_commit(pull, self.reviewer, sha)
        if approved is None:
            return f"no approving review of head {sha[:12]} from {self.reviewer}"
        for pushed in dict.fromkeys((approved, sha)):
            if same_login(self.pusher(pull, pushed), self.reviewer):
                return f"{self.reviewer} pushed head {pushed[:12]}"
        return None

    def problem(self, pull, labels):
        if not self.reviewer:
            return "REVIEW_GATE_REVIEWER is not set"
        if not set(self.approval_labels).intersection(labels):
            return f"no {' or '.join(self.approval_labels)} label"
        return self.approval_problem(pull) or self.owner_problem(pull)

    def owner_globs(self, pull):
        """The owner-approval globs on the base and default branches, never the pull request's head. Raises ApiError
        or owner_approval.FormatError when they can't be read."""
        globs = []
        for ref in dict.fromkeys((pull["base"]["ref"], pull["base"]["repo"]["default_branch"])):
            data = self.api.file(owner_approval.PATH, ref)
            globs += owner_approval.parse(data) if data is not None else []
        return globs

    def protected_changes(self, pull):
        """What needs an owner's approval, one phrase per rule that fires: a change of owner-approval paths, of risky
        paths (workflows, the gate's copy, .agents) or of the reviewer's sensitive paths, each path named under the
        first that matches it, or a wide deletion. Raises ApiError or owner_approval.FormatError when that is
        unclear."""
        globs = self.owner_globs(pull)
        files = self.api.files(pull["number"])
        paths = list(dict.fromkeys(path for entry in files
                                   for path in (entry["filename"], entry.get("previous_filename")) if path))
        found, named = [], set()
        for kind, patterns in (("owner-approval", globs), ("risky", owner_approval.RISKY_PATHS),
                               ("sensitive", owner_approval.SENSITIVE_PATHS)):
            matched = [path for path in paths if path not in named and owner_approval.protected(path, patterns)]
            named.update(matched)
            if matched:
                found.append(f"changes {kind} paths ({', '.join(matched[:3])}{' and more' if len(matched) > 3 else ''})")
        if len(files) >= PULL_FILE_LIMIT:
            found.append(f"changes more than {PULL_FILE_LIMIT - 1} files, not all listed by GitHub")
        if deleted := self.wide_deletion(pull, files):
            found.append(deleted)
        return found

    def wide_deletion(self, pull, files):
        """The phrase for a deletion of 50 or more files, or of 20% or more of the files at the base, or None. A base
        tree GitHub cuts short counts for the first rule only."""
        removed = sum(entry.get("status") == "removed" for entry in files)
        if removed >= DELETED_FILES:
            return f"deletes {removed} files ({DELETED_FILES} or more)"
        if not removed:
            return None
        tree = self.api.request("GET", f"git/trees/{quote(pull['base']['ref'], safe='')}?recursive=1")
        total = sum(entry.get("type") == "blob" for entry in tree.get("tree") or [])
        if tree.get("truncated") or removed * 100 < DELETED_SHARE * total:
            return None
        return f"deletes {removed} of the {total} files at its base ({DELETED_SHARE}% or more)"

    def owner_logins(self, pull):
        """The owners whose approval counts: REVIEW_GATE_OWNERS, and for a user's repository the user too, since an
        agent acting as the user opens pull requests the user can't approve. A collaborator who can't read the
        variable of a user's repository gets the user alone."""
        owner = pull["base"]["repo"]["owner"]
        user = owner.get("type") == "User"
        try:
            value = self.owners() if callable(self.owners) else self.owners
        except ApiError as error:
            if not (user and error.status == 403):
                raise
            self.note(f"REVIEW_GATE_OWNERS could not be read ({error}); counting the repository's owner only")
            value = ""
        listed = [login for login in owner_logins(value) if not same_login(login, self.reviewer)]
        if not user:
            return listed
        return [owner["login"], *(login for login in listed if not same_login(login, owner["login"]))]

    def owner_problem(self, pull):
        """Why the pull request still needs an owner's approval, or None when it changes no owner-approval path or an
        owner approved its head (or an earlier head with the same patch)."""
        return self.owner_gap(pull)[0]

    def owner_gap(self, pull):
        """(the owner problem or None, whether an owner's approval of the head would settle it)."""
        try:
            changed = self.protected_changes(pull)
            if not changed:
                return None, False
            owners = self.owner_logins(pull)
        except (ApiError, owner_approval.FormatError) as error:
            self.note(f"could not check the owner-approval paths: {error}")
            return f"the owner-approval paths could not be checked ({error})", False
        sha = pull["head"]["sha"]
        rules = "it " + " and ".join(changed)
        if not owners:
            return f"{rules} and REVIEW_GATE_OWNERS names no owner", False
        if any(self.approved_commit(pull, owner, users_only=True) for owner in owners):
            return None, False
        return f"{rules} without an owner's approval of head {sha[:12]}", True

    def publish(self, pull):
        problem = self.problem(pull, self.reviewer_labels(pull))
        sha = pull["head"]["sha"]
        if problem:
            self.api.status(sha, "failure", f"Not approved: {problem}.")
        else:
            self.api.status(sha, "success", f"Approved by {self.reviewer} for {sha[:12]}.")
        self.note(f"status {'failure' if problem else 'success'} on {sha}")

    def check_push(self, event):
        """A push to the default branch that a merged pull request made gets that merge checked. Any other push opens
        an issue naming who pushed, unless a repository admin pushed: the kit's hooks stop every agent push to a default
        branch, so an admin's direct push is that person's own, or the kit's direct gate update run for them. A merge
        never force pushes, so a forced push by anyone else is flagged too, even back to an earlier merge commit."""
        default, head = event["repository"]["default_branch"], pushed_head(event)
        if head is None:
            return
        for attempt in range(0 if event.get("forced") else PUSH_LOOKUPS):
            merged = [pull for pull in self.api.request("GET", f"commits/{head}/pulls")
                      if pull.get("merged_at") and pull.get("merge_commit_sha") == head]
            if merged:
                self.note(f"push of {head} came from a merged pull request")
                for pull in merged:
                    self.check_merge(self.api.pull(pull["number"]))
                return
            if attempt + 1 < PUSH_LOOKUPS:
                time.sleep(PUSH_WAIT)
        pusher = (event.get("sender") or {}).get("login") or (event.get("pusher") or {}).get("name") or "unknown"
        if pusher != "unknown" and self.api.admin(pusher):
            self.note(f"direct push of {head} by the admin {pusher}")
            return
        forced = ", forced," if event.get("forced") else ""
        self.api.alert(f"Direct push to {default}",
                       f"{pusher} pushed{forced} {event.get('before', '')[:12]}..{head[:12]} to {default} without a merged "
                       "pull request, so no review gated it.\n\nChanges reach the default branch through a pull request "
                       "with the reviewer's approval of its head.", head)
        self.note(f"raised an alert: direct push of {head}")

    def check_drift(self, event):
        """A neutral check on the pushed commit naming the kit's files that differ from its record there."""
        head = pushed_head(event)
        if head is None:
            return
        try:
            changed = drifted(lambda path: self.api.file(path, head))
            if changed:
                listed = ", ".join(changed)
                summary = (f"{listed} no longer match what the agent governance kit's repo setup wrote ({KIT_RECORD}). "
                           "Project text belongs outside the kit's marked blocks. Run `install.py repo update` with "
                           "the kit to restore them. This check never blocks a merge.")
                self.api.request("POST", "check-runs", {
                    "name": DRIFT_CHECK, "head_sha": head, "status": "completed", "conclusion": "neutral",
                    "output": {"title": f"Kit files changed: {listed}"[:255], "summary": summary}})
        except ApiError as error:
            self.note(f"could not check the kit's files: {error}")
            return
        self.note(f"kit files that differ from the kit's record: {changed}")

    def check_merge(self, pull):
        """Every merge into the default branch, since agents acting through a member's sign-in merge as that member:
        one without a valid approval opens an issue naming who merged it."""
        problem = self.problem(pull, self.reviewer_labels(pull))
        if not problem:
            self.note(f"merge of {pull['head']['sha']} was approved")
            return
        merged_by = (pull.get("merged_by") or {}).get("login", "unknown")
        self.api.alert(f"Pull request #{pull['number']} merged without a valid approval",
                       f"#{pull['number']} was merged by {merged_by} at head {pull['head']['sha']}: {problem}.\n\n"
                       f"A merge needs the {' or '.join(self.approval_labels)} label and the reviewer's approval of the merged "
                       "head: a native approving pull request review from the reviewer. A change to an owner-approval, risky or "
                       "sensitive path, or a wide deletion, also needs an owner's native approving review, or their OK "
                       "confirmed at the kit's checkpoint.",
                       pull["merge_commit_sha"])
        self.note(f"raised an alert: {problem}")


def main():
    repository = os.environ["GITHUB_REPOSITORY"]
    with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as stream:
        event = json.load(stream)
    api = Api(repository, os.environ["GITHUB_TOKEN"], os.environ.get("GITHUB_API_URL", "https://api.github.com"))
    gate = Gate(api, repository, os.environ.get("REVIEW_GATE_REVIEWER"), os.environ.get("REVIEW_GATE_OWNERS"),
                os.environ.get(LABELS_VARIABLE))
    for line in gate.handle(os.environ["GITHUB_EVENT_NAME"], event):
        print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
