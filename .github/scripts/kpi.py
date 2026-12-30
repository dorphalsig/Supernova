#!/usr/bin/env python3
"""Redraws the issue "KPI dashboard" from the issues and their comments.

Usage: kpi.py <owner/repo> [--apply]      without --apply it only prints the text. Needs the whole git history.

Token figures are weighted tokens: input counted once, cache reads 0.05, cache writes 1.25 or 2, output 5.

Measured figures come from comments of the repository's owner, so that nobody else can write them. They are read off
the usage counters of the build's sessions:
  Total: 17.4M from 2026-12-29T13:52Z to 2026-12-29T19:47Z    on the dashboard: all tokens of the build in a period
  Tokens: 1.2M                                                on a bug: the tokens spent on it (several add up)

The time after the newest "Total:" is estimated, because GitHub can't see any token counter: lines of code changed
by the commits, times the tokens per changed line of the measured periods.
"""
import json
import logging
import os
import re
import statistics
import subprocess
import sys

TITLE = "KPI dashboard"
SHOWN = 4  # periods, so that the table stays readable on a phone
TOTAL = re.compile(r"(?m)^Total: *([\d.]+)M from (\S+Z) to (\S+Z) *$")
TOKENS = re.compile(r"(?m)^Tokens: *([\d.]+)([KM]) *$")
CAUSE = re.compile(r"(?m)^Caused by: *#\d+")
CODE = (".kt", ".kts", ".java", ".py", ".sh", ".yml")
log = logging.getLogger("kpi")


def gh(*args):
    return json.loads(subprocess.check_output(["gh", "api", *args]))


def pages(path):
    result, page = [], 1
    while True:
        got = gh(f"{path}&per_page=100&page={page}")
        result += got
        if len(got) < 100:
            return result
        page += 1


def labels(issue):
    return {label["name"] for label in issue["labels"]}


def is_bug(issue):
    return bool(labels(issue) & {"bug", "quality"})


def is_story(issue):
    return "story" in labels(issue) or bool(re.match(r"S\d+:", issue["title"]))


def periods(comments):
    """(start, end, million tokens) of each "Total:" line, the newest first. A later line for a period wins."""
    found = {}
    for text in comments:
        for million, start, end in TOTAL.findall(text):
            found[start, end] = float(million)
    return [(start, end, million) for (start, end), million in sorted(found.items(), reverse=True) if million > 0]


def bug_tokens(issues, comments):
    """Million tokens of each closed bug that has "Tokens:" lines. `comments` is (issue number, text)."""
    closed = {i["number"] for i in issues if is_bug(i) and i.get("state_reason") == "completed" and i["closed_at"]}
    spent = {}
    for number, text in comments:
        for amount, unit in TOKENS.findall(text):
            if number in closed:
                spent[number] = spent.get(number, 0) + float(amount) / (1000 if unit == "K" else 1)
    return spent


def count(issues, start, end):
    within = lambda t: bool(t) and start[:16] < t[:16] <= end[:16]
    closed = [i for i in issues if i.get("state_reason") == "completed" and within(i["closed_at"])]
    created = [i for i in issues if is_bug(i) and within(i["created_at"])]
    return {"stories": sum(map(is_story, closed)), "fixed": sum(map(is_bug, closed)), "created": len(created),
            "caused": sum(bool(CAUSE.search(i.get("body") or "")) for i in created)}


def history():
    """(commit time in UTC, changed lines of code) of each commit that is checked out."""
    out = subprocess.check_output(["git", "log", "--numstat", "--format=@%cd", "--date=format-local:%Y-%m-%dT%H:%MZ"],
                                  text=True, env={**os.environ, "TZ": "UTC"})
    commits = []
    for block in out.split("@")[1:]:
        time, *files = block.strip().split("\n")
        parts = [line.split("\t") for line in files if line]
        commits.append((time, sum(int(a) + int(d) for a, d, path in parts if a != "-" and path.endswith(CODE))))
    return commits


def lines_between(commits, start, end):
    return sum(lines for time, lines in commits if start[:16] < time[:16] <= end[:16])


def estimate(commits, measured):
    """Million tokens per changed line over the measured periods, and how far off it is on each of them."""
    sizes = [(lines_between(commits, start, end), million) for start, end, million in measured]
    sizes = [(lines, million) for lines, million in sizes if lines]
    if not sizes:
        return None, []
    rate = sum(million for _, million in sizes) / sum(lines for lines, _ in sizes)
    return rate, [rate * lines / million - 1 for lines, million in sizes]


def table(head, rows):
    return "\n".join(["| " + " | ".join(head) + " |", "|---" + "|--:" * (len(head) - 1) + "|",
                      *("| " + " | ".join(str(c) for c in row) + " |" for row in rows)])


def render(issues, comments, spent, commits):
    text = ["Redrawn at each merge. Do not edit: the text is replaced.", ""]
    measured = periods(comments)
    rate, errors = estimate(commits, measured)
    shown = [(f"to {end[5:10]} {end[11:16]}", start, end, million, f"{million:.1f}")
             for start, end, million in measured[:SHOWN]]
    newest = max((time for time, _ in commits), default="")
    if rate and newest[:16] > measured[0][1][:16]:
        start = measured[0][1]
        million = rate * lines_between(commits, start, newest)
        if million:
            shown.insert(0, (f"since {start[5:10]} {start[11:16]}, estimated", start, newest, million, f"~{million:.1f}"))
    if shown:
        counts = [count(issues, start, end) for _, start, end, _, _ in shown]
        head = ["Per 10M tokens"] + [name for name, *_ in shown]
        rates = lambda key: [f"{10 * c[key] / p[3]:.2f}" for c, p in zip(counts, shown)]
        text += ["## Per 10 million weighted tokens", "",
                 table(head, [["Stories finished (higher is better)", *rates("stories")],
                              ["Bugs fixed (higher is better)", *rates("fixed")],
                              ["Bugs created (lower is better)", *rates("created")]]), "",
                 "## Counts", "",
                 table(["Count", *head[1:]], [["Stories finished", *(c["stories"] for c in counts)],
                                             ["Bugs fixed", *(c["fixed"] for c in counts)],
                                             ["Bugs created", *(c["created"] for c in counts)],
                                             ["of these with a known cause", *(c["caused"] for c in counts)],
                                             ["Million tokens", *(p[4] for p in shown)]]), ""]
    else:
        text += ["No token total yet.", ""]
    text += ["## Where the numbers come from", "",
             "Counts come from the issues. Weighted tokens count a cache read as 0.05, a cache write as 1.25 or 2 and "
             "output as 5 input tokens. Measured totals were read off the usage counters of the build's sessions and "
             "written here as comments by the owner's account."]
    if rate:
        text += [f"Estimated totals are {1000 * rate:.2f}M tokens for each 1,000 changed lines of code. On the "
                 f"{len(errors)} measured periods this is off by {min(errors):+.0%} to {max(errors):+.0%}. It follows "
                 "the amount of code, so it cannot show whether tokens are used better or worse."]
    text += [""]
    text += ["## Tokens per bug fixed (lower is better)", ""]
    if spent:
        text += [f"Mean {statistics.mean(spent.values()):.2f}M, median {statistics.median(spent.values()):.2f}M, "
                 f"from {len(spent)} fixed bugs that have a figure."]
    else:
        text += ["Not measured yet."]
    text += ["", "A bug is an issue with the label `bug` or `quality`. Times are UTC."]
    return "\n".join(text)


def main():
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    repo, apply = sys.argv[1], "--apply" in sys.argv[2:]
    owner = repo.split("/")[0]
    everything = pages(f"repos/{repo}/issues?state=all")
    issues = [i for i in everything if "pull_request" not in i]
    comments = [(int(c["issue_url"].rsplit("/", 1)[1]), c["body"].replace("\r", ""))
                for c in pages(f"repos/{repo}/issues/comments?sort=created") if c["user"]["login"] == owner]
    board = next((i for i in issues if i["title"] == TITLE and i["user"]["login"] in (owner, "github-actions[bot]")), None)
    totals = [text for number, text in comments if board and number == board["number"]]
    spent = bug_tokens(issues, comments)
    log.debug("%d issues, %d comments of the owner, %d bugs with tokens", len(issues), len(comments), len(spent))
    body = render(issues, totals, spent, history())
    if not apply:
        print(body)
        return
    if board:
        gh(f"repos/{repo}/issues/{board['number']}", "-X", "PATCH", "-f", f"body={body}")
    else:
        board = gh(f"repos/{repo}/issues", "-f", f"title={TITLE}", "-f", f"body={body}")
    log.info("redrew issue #%d", board["number"])


if __name__ == "__main__":
    main()
