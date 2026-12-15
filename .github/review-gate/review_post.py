"""Post the kit's review of a pull request as the reviewer app, run by .github/workflows/review-gate-post.yml from the
default branch on the repository_dispatch the kit's review command sends.

The reviewing agent ran on the sender's machine. This mints a token of the reviewer app for this repository alone, from
the REVIEW_GATE_REVIEWER_KEY secret and the app's client ID in REVIEW_GATE_REVIEWER_APP, checks that the app is the
reviewer REVIEW_GATE_REVIEWER names, posts the review on the head the payload names while it is still the open pull
request's head, sets the review label, and revokes the token. The reviewer's key never leaves GitHub.
An owner's OK for a change to owner-approval paths comes the same way: it is posted as a review comment on the head only
when GitHub names one of the repository's gate owners as the dispatch's sender.
Uses the Python standard library only and never runs pull request code.
"""

import json
import os
import re
import sys

import app_jwt
import owner_approval
import review_gate

EVENT_TYPE = "kit-review"
OWNER_EVENT = "kit-owner-ok"
ACTIONS_BOT = "github-actions[bot]"
BODY_LIMIT = 65_535
SHA = re.compile(r"[0-9a-f]{40}")
SIDES = ("LEFT", "RIGHT")
COMMENT_KEYS = {"path", "line", "side", "body"}
RANGE_KEYS = {"start_line", "start_side"}
LINE_KEYS = {"line", "start_line"}
SIDE_KEYS = {"side", "start_side"}


def line(value):
    return isinstance(value, int) and not isinstance(value, bool) and value > 0


def checked_target(payload):
    """The pull request number and head, or ValueError naming what is wrong."""
    if not isinstance(payload, dict):
        raise ValueError("The dispatch has no payload.")
    number, head = payload.get("pull"), payload.get("head")
    if not isinstance(number, int) or isinstance(number, bool) or number < 1:
        raise ValueError("The payload's pull is not a pull request number.")
    if not isinstance(head, str) or not SHA.fullmatch(head):
        raise ValueError("The payload's head is not a full commit SHA.")
    return number, head


def checked_payload(payload):
    """The pull request number, head, verdict, review text and inline comments, or ValueError naming what is wrong."""
    number, head = checked_target(payload)
    verdict, body, comments = payload.get("verdict"), payload.get("body") or "", payload.get("comments") or []
    if verdict not in review_gate.VERDICT_ROLES:
        raise ValueError(f"The payload's verdict is not one of {', '.join(review_gate.VERDICT_ROLES)}.")
    if not isinstance(body, str) or not isinstance(comments, list):
        raise ValueError("The payload's body is not text or its comments are not a list.")
    if comments and not body:
        raise ValueError("The payload has comments without a review body.")
    for comment in comments:
        keys = set(comment) if isinstance(comment, dict) else set()
        if (keys not in (COMMENT_KEYS, COMMENT_KEYS | RANGE_KEYS) or not isinstance(comment["path"], str)
                or not isinstance(comment["body"], str) or not all(line(comment[name]) for name in keys & LINE_KEYS)
                or any(comment[name] not in SIDES for name in keys & SIDE_KEYS)):
            raise ValueError("A payload comment is not a path, line, side and body, with an optional start line and "
                             "side.")
    return number, head, verdict, body, comments


def reviewer_token(api, repository, client_id, key, reviewer):
    """A token of the reviewer app for this repository, once the app's bot is the configured reviewer."""
    signed = app_jwt.app_jwt(client_id, app_jwt.private_key(key))
    app = review_gate.Api(repository, signed, api.url)
    login = f"{app.call('GET', 'app')['slug']}[bot]"
    if not review_gate.same_login(login, reviewer):
        raise ValueError(f"The key in REVIEW_GATE_REVIEWER_KEY belongs to {login}, not to the reviewer {reviewer}. "
                         "Run repo setup again.")
    installation = app.request("GET", "installation")["id"]
    return app.call("POST", f"app/installations/{installation}/access_tokens",
                    {"repositories": [repository.split("/", 1)[1]]})["token"]


def attributed(body, sender):
    """The review text naming whose machine ran the review: the dispatch's sender, as GitHub reports it, without an @
    so nobody is notified. An empty body stays empty, so a label-only dispatch posts no review."""
    if not sender or not body:
        return body
    note = f"Run on {sender}'s machine."
    return f"{body[:BODY_LIMIT - len(note) - 2]}\n\n{note}"


def current_pull(api, number, head):
    """The open pull request while this is still its head, or ValueError."""
    pull = api.pull(number)
    if pull.get("state") != "open":
        raise ValueError(f"Pull request #{number} is not open.")
    if pull["head"]["sha"] != head:
        raise ValueError(f"Pull request #{number} moved from {head} to {pull['head']['sha']}. Run the command again.")
    return pull


def post(api, gate, payload, sender=None):
    """Post the review the payload carries; returns what to print."""
    number, head, verdict, body, comments = checked_payload(payload)
    body = attributed(body, sender)
    pull = current_pull(api, number, head)
    url = gate.post(pull, verdict, body, comments)
    return f"Posted {verdict} on {head} of #{number}. {url}".rstrip()


def post_owner_ok(api, gate, payload, sender):
    """Post the sender's OK for the head's change to owner-approval paths, when they are a gate owner; returns what to
    print."""
    number, head = checked_target(payload)
    pull = current_pull(api, number, head)
    if not any(review_gate.same_login(sender, owner) for owner in gate.owner_logins(pull)):
        raise ValueError(f"{sender} is not a gate owner of {gate.repository}, so their OK doesn't count.")
    api.request("POST", f"pulls/{number}/reviews", {"commit_id": head, "event": "COMMENT",
                                                    "body": owner_approval.confirmation(sender)})
    return f"Posted the owner OK of {sender} on {head} of #{number}."


def main():
    repository = os.environ["GITHUB_REPOSITORY"]
    with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as stream:
        event = json.load(stream)
    reviewer = os.environ.get("REVIEW_GATE_REVIEWER", "").strip()
    client_id, key = os.environ.get("REVIEW_GATE_REVIEWER_APP", "").strip(), os.environ.get("REVIEW_GATE_REVIEWER_KEY", "")
    url = os.environ.get("GITHUB_API_URL", "https://api.github.com")
    try:
        if event.get("action") not in (EVENT_TYPE, OWNER_EVENT):
            raise ValueError(f"This workflow posts only {EVENT_TYPE} and {OWNER_EVENT} dispatches.")
        if review_gate.same_login((event.get("sender") or {}).get("login"), ACTIONS_BOT):
            raise ValueError("A workflow's own token sent this dispatch. Reviews come only from the kit's review command.")
        if not reviewer or not client_id or not key:
            raise ValueError("REVIEW_GATE_REVIEWER, REVIEW_GATE_REVIEWER_APP or the REVIEW_GATE_REVIEWER_KEY secret is "
                             "not set. Run repo setup again.")
        api = review_gate.Api(repository, reviewer_token(review_gate.Api(repository, None, url), repository, client_id,
                                                         key, reviewer), url)
    except (ValueError, KeyError, review_gate.ApiError) as error:
        print(f"Not posted: {error}", file=sys.stderr)
        return 1
    try:
        gate = review_gate.Gate(api, repository, reviewer, os.environ.get("REVIEW_GATE_OWNERS"),
                                os.environ.get(review_gate.LABELS_VARIABLE))
        send = post_owner_ok if event["action"] == OWNER_EVENT else post
        print(send(api, gate, event.get("client_payload"), (event.get("sender") or {}).get("login")))
        return 0
    except (ValueError, KeyError, review_gate.ApiError) as error:
        print(f"Not posted: {error}", file=sys.stderr)
        return 1
    finally:
        try:
            api.call("DELETE", "installation/token")
        except review_gate.ApiError as error:
            print(f"The reviewer token was not revoked; it expires within the hour: {error}", file=sys.stderr)


if __name__ == "__main__":
    sys.exit(main())
