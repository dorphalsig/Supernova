#!/usr/bin/env python3
"""Prints which emulator tests a pull request needs, as the JSON matrix of the workflow `build`.

Usage: device-tests-of-pr.py <changed files, one per line> <text of the pull request> [newest release]
The first two are files.

Always FirstJoinTest on Android 8. Then each emulator test class that the pull request adds or changes, and
each one it names in a line such as `Device tests: HomeTest TabletHomeTest`. The Android version follows from
the test: 36 for a test that needs the tablet, 26 for the other tests of app, both for the tests of core.

A new version of the database also gets the update test (scripts/update-test.sh) from the newest release.
"""
import glob
import json
import logging
import os
import re
import sys

FIRST_JOIN = "FirstJoinTest"
# They run with a script of their own, see scripts/device-test.sh.
OWN_SCRIPT = {"CertificateTest", "UpdateTest", "UpdateSetUpTest"}
log = logging.getLogger("device-tests")


def find_tests(root="."):
    """Class name to (full class name, Android versions) for each emulator test."""
    tests = {}
    for path in sorted(glob.glob(os.path.join(root, "*/src/androidTest/kotlin/**/*Test.kt"), recursive=True)):
        with open(path, encoding="utf-8") as f:
            text = f.read()
        name = os.path.basename(path)[:-3]
        if "@Test" not in text or name in OWN_SCRIPT:
            continue
        module, inner = os.path.relpath(path, root).replace(os.sep, "/").split("/src/androidTest/kotlin/")
        needs_tablet = re.search(r"^@SdkSuppress\(minSdkVersion", text, re.M)
        tests[name] = (inner[:-3].replace("/", "."), [36] if needs_tablet else [26] if module == "app" else [26, 36])
    return tests


def choose(tests, changed, body):
    """The matrix entries, and the names in the text that are no test."""
    wanted = [FIRST_JOIN]
    wanted += [os.path.basename(p)[:-3] for p in changed if "/src/androidTest/" in p and p.endswith(".kt")]
    named = [n for line in re.findall(r"(?im)^device tests:(.*)$", body) for n in re.findall(r"[\w.]+", line)]
    named = [n.rstrip(".").split(".")[-1] for n in named]
    unknown = [n for n in named if n not in tests and n.lower() != "none"]
    chosen = [n for n in dict.fromkeys(wanted + named) if n in tests]
    return [{"name": n, "class": tests[n][0], "android": str(a)} for n in chosen for a in tests[n][1]], unknown


def main():
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    with open(sys.argv[1], encoding="utf-8") as f:
        changed = f.read().split("\n")
    with open(sys.argv[2], encoding="utf-8") as f:
        body = f.read()
    matrix, unknown = choose(find_tests(), changed, body)
    if unknown:
        sys.exit(f"The line \"Device tests:\" names what is no emulator test, or one with its own script: {', '.join(unknown)}")
    log.info("emulator tests: %s", ", ".join(f"{m['name']} on Android {m['android']}" for m in matrix))
    by_hand = sorted(OWN_SCRIPT & {os.path.basename(p)[:-3] for p in changed if "/src/androidTest/" in p})
    if by_hand:
        log.warning("::warning::Changed, but not started here: %s. Start `emulator` by hand.", ", ".join(by_hand))
    release = sys.argv[3] if len(sys.argv) > 3 else ""
    if any(p.startswith("core/schemas/") for p in changed):
        if release:
            log.info("update test from %s", release)
            matrix.append({"name": "UpdateTest", "class": "", "android": "36", "update": release})
        else:
            log.warning("::warning::The database changes, but there is no release to update from. Start `emulator` by hand.")
    print(json.dumps({"include": matrix}))


if __name__ == "__main__":
    main()
