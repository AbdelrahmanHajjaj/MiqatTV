"""Select affected PR checks and reject missing, failed or unexpectedly skipped jobs."""
import json
import os
from pathlib import Path
import subprocess
import sys

CHECK_LABELS = {"core": "Core", "android": "Android TV", "webos": "LG webOS",
                "preview": "Website preview", "companion": "Miqat Phone"}
JOBS = tuple(CHECK_LABELS)


def affected(paths):
    jobs = set()
    for path in paths:
        if path in ("LICENSE", "docs/CLEANYOURTV-LICENSE.txt", "docs/THIRD-PARTY.md",
                    "docs/UI-GAPS.md", "CHANGELOG.md"):
            jobs.update(JOBS)
        elif path.startswith("docs/screenshots/") and path.endswith(".png"):
            jobs.add("preview")
        elif path.startswith("docs/") or path in (
                "README.md", "AGENTS.md", "CONTRIBUTING.md",
                ".github/pull_request_template.md"):
            continue
        elif path.startswith("site/"):
            jobs.add("preview")
        elif path.startswith("platforms/android-tv/src/main/res/drawable-nodpi/bg_") and path.endswith(".png"):
            jobs.update(("android", "companion"))
        elif path.startswith("platforms/android-tv/"):
            jobs.add("android")
            if path.endswith(("/ui-gaps.json", "/ui-choice-gaps.json")):
                jobs.update(JOBS)
        elif path.startswith("platforms/webos/"):
            jobs.add("webos")
            if path.endswith(("/ui-gaps.json", "/ui-choice-gaps.json")):
                jobs.update(JOBS)
        elif path.startswith("installer/"):
            jobs.update(("android", "companion"))
        elif path.startswith(("companion/android/", "companion/core/")):
            jobs.add("companion")
        elif path.startswith("companion/"):
            # TV shells and preview consume the companion contract, QR and LAN sources.
            jobs.update(("android", "webos", "preview", "companion"))
        else:
            # Unknown paths fail safe: shared sources, tooling and workflow changes reach all consumers.
            jobs.update(JOBS)
    return jobs


def require_jobs(needs):
    if needs["changes"]["result"] != "success":
        raise ValueError("Change selection did not pass")
    outputs = needs["changes"]["outputs"]
    for name in JOBS:
        selected = outputs[name]
        if selected not in ("true", "false"):
            raise ValueError("Missing selection for " + name)
        expected = "success" if selected == "true" else "skipped"
        if needs[name]["result"] != expected:
            raise ValueError(name + " must be " + expected)


if __name__ == "__main__":
    if sys.argv[1] == "select":
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
        selected = set(JOBS)
        if os.environ["GITHUB_EVENT_NAME"] == "pull_request":
            pr = event["pull_request"]
            paths = subprocess.check_output([
                "git", "diff", "--name-only", "--no-renames", "-z",
                pr["base"]["sha"] + "..." + pr["head"]["sha"],
            ]).decode("utf-8").split("\0")
            selected = affected(path for path in paths if path)
        elif os.environ.get("BUILD_CHANNEL") in ("development", "staging"):
            selected.remove("preview")
            if os.environ["BUILD_CHANNEL"] == "development":
                for job, option in (("companion", "BUILD_PHONE"), ("android", "BUILD_ANDROID_TV"),
                                    ("webos", "BUILD_WEBOS")):
                    if os.environ.get(option) == "false":
                        selected.remove(job)
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            for name in JOBS:
                print(name + "=" + str(name in selected).lower(), file=output)
        if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
            sha = os.environ["GITHUB_SHA"]
            url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/commit/{sha}"
            checks = ", ".join(CHECK_LABELS[name] for name in JOBS if name in selected)
            with Path(summary).open("a", encoding="utf-8") as output:
                print(f"## Validation target\n\nChecked commit [{sha[:12]}]({url})", file=output)
                print(f"\n### Selected checks\n\n{checks or 'Selection and merge gate only'}", file=output)
        print("Selected checks:", ", ".join(sorted(selected)) or "documentation only")
    elif sys.argv[1] == "require":
        require_jobs(json.loads(os.environ["RESULTS"]))
        print("All applicable checks passed.")
    else:
        raise ValueError("Expected select or require")
