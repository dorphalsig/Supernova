#!/usr/bin/env python3
"""Redraws the issue "KPI dashboard" from the issues and their comments.

Usage: kpi.py <owner/repo> [--apply]      without --apply it only prints the text

Token figures are weighted tokens. They come from comments of the repository's owner, so that nobody else can
write figures into the dashboard:
  Total: 17.4M from 2026-12-29T13:52Z to 2026-12-29T19:47Z    on the dashboard: all tokens of the build in a period
  Tokens: 1.2M                                                on a bug: the tokens spent on it (several add up)
"""
import json
import logging
import re
import statistics
import subprocess
import sys

TITLE = "KPI dashboard"
SHOWN = 4  # periods, so that the table stays readable on a phone
TOTAL = re.compile(r"(?m)^Total: *([\d.]+)M from (\S+Z) to (\S+Z) *$")
TOKENS = re.compile(r"(?m)^Tokens: *([\d.]+)([KM]) *$")
CAUSE = re.compile(r"(?m)^Caused by: *#\d+")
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


def table(head, rows):
    return "\n".join(["| " + " | ".join(head) + " |", "|---" + "|--:" * (len(head) - 1) + "|",
                      *("| " + " | ".join(str(c) for c in row) + " |" for row in rows)])


def render(issues, comments, spent):
    text = ["Redrawn at each merge. Do not edit: the text is replaced.", ""]
    shown = periods(comments)[:SHOWN]
    if shown:
        counts = [count(issues, start, end) for start, end, _ in shown]
        head = ["Per 10M tokens"] + [f"to {end[5:10]} {end[11:16]}" for _, end, _ in shown]
        rate = lambda key: [f"{10 * c[key] / m:.2f}" for c, (_, _, m) in zip(counts, shown)]
        text += ["## Per 10 million weighted tokens", "",
                 table(head, [["Stories finished (higher is better)", *rate("stories")],
                              ["Bugs fixed (higher is better)", *rate("fixed")],
                              ["Bugs created (lower is better)", *rate("created")]]), "",
                 "## Counts", "",
                 table(["Count", *head[1:]], [["Stories finished", *(c["stories"] for c in counts)],
                                             ["Bugs fixed", *(c["fixed"] for c in counts)],
                                             ["Bugs created", *(c["created"] for c in counts)],
                                             ["of these with a known cause", *(c["caused"] for c in counts)],
                                             ["Million tokens", *(f"{m:.1f}" for _, _, m in shown)]]), ""]
    else:
        text += ["No token total yet.", ""]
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
    body = render(issues, totals, spent)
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
