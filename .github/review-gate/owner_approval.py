"""Owner-approval paths. A repository lists them as globs in .agents/owner-approval, one per line (`#` starts a comment;
`*` and `?` stay within a folder, `**` crosses folders, a pattern without `/` matches a name in any folder, and a
pattern that matches a folder covers everything in it; backslashes and a leading `./` read as in a path). The file
itself is always protected. A pull request that changes a protected path needs an owner's native approving review of
its head, or the owner's OK confirmed at the kit's checkpoint, which the reviewer app posts as a review comment on that
head. So does one that changes a risky path or one of the reviewer's sensitive paths, kept here once for the gate and
the reviewer. Used by the review gate, the review command and the ask hook; standard library only.
"""

import functools
import re
import unicodedata

PATH = ".agents/owner-approval"
RISKY_PATHS = (".github/workflows/**", ".github/review-gate/**", ".agents/**")
SENSITIVE_PATHS = (".github/workflows/**", ".claude/**", ".codex/**", ".mcp.json", "**/*permission*",
                   "**/*permission*/**", "**/*secret*", "**/*secret*/**", "**/*token*", "**/*token*/**",
                   "**/*credential*", "**/*credential*/**", "**/*security*", "**/*security*/**")
CONFIRMED = re.compile(r"Owner OK: protected paths — confirmed by ([A-Za-z0-9][A-Za-z0-9-]{0,38}) through the kit's local "
                       r"checkpoint\.")


class FormatError(ValueError):
    pass


def confirmation(login):
    """The review comment that records this owner's OK of the head it is posted on."""
    return f"Owner OK: protected paths — confirmed by {login} through the kit's local checkpoint."


def parse(data):
    """The globs in an owner-approval file's bytes, with the file itself. Raises FormatError for text that is not
    UTF-8 or a negated pattern, which this format does not support."""
    try:
        text = data.decode("utf-8").removeprefix("﻿")
    except UnicodeDecodeError:
        raise FormatError(f"{PATH} is not UTF-8 text") from None
    globs = [PATH]
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("!") or "\0" in line:
            raise FormatError(f"{PATH} has a line this format does not support: {line[:80]!r}")
        globs.append(line)
    return globs


@functools.lru_cache(maxsize=512)
def glob_pattern(pattern):
    """A path glob as a regex: `**` crosses folders, `*` and `?` don't, and a pattern without `/` matches a name in
    any folder."""
    pattern = re.sub(r"^(?:\./)+", "", pattern.strip().replace("\\", "/")).strip("/")
    if "/" not in pattern:
        pattern = "**/" + pattern
    text, index = "", 0
    while index < len(pattern):
        if pattern.startswith("**/", index):
            text, index = text + "(?:.*/)?", index + 3
        elif pattern.startswith("**", index):
            text, index = text + ".*", index + 2
        else:
            char = pattern[index]
            text += "[^/]*" if char == "*" else "[^/]" if char == "?" else re.escape(char)
            index += 1
    return re.compile(text, re.IGNORECASE | re.DOTALL)


def normalized(path, windows=True):
    """A repository-relative path in the form globs match: `/` separators, no `.` or `..` parts, NFC, and with
    `windows`, each name without what Windows ignores in it (an `:stream` suffix, trailing dots and spaces)."""
    names = []
    for name in unicodedata.normalize("NFC", path.replace("\\", "/")).split("/"):
        if name == "..":
            names = names[:-1]
            continue
        if windows:
            name = name.split(":", 1)[0].rstrip(". ")
        if name and name != ".":
            names.append(name)
    return "/".join(names)


def protected(path, globs):
    """Whether a repository-relative path, or a folder holding it, matches an owner-approval glob, read as a name on
    Windows or as the same name anywhere else (where `:` and trailing dots are part of it)."""
    patterns = [glob_pattern(glob) for glob in (PATH, *globs)]
    for form in {normalized(path), normalized(path, windows=False)}:
        names = form.split("/")
        if any(pattern.fullmatch("/".join(names[:depth])) for depth in range(1, len(names) + 1) for pattern in patterns):
            return True
    return False
