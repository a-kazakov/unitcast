"""Use the prepared workload's boundaries even when the source files change."""

from pathlib import Path
from itertools import takewhile

sections = Path("sections.txt").read_text().splitlines()
first_batch = sum(1 for _ in takewhile(lambda section: section == "corpus", sections))
if not first_batch or "corpus" in sections[first_batch:]:
    raise ValueError("Expected a single initial block of corpus requests")


def batches():
    return [0, *range(first_batch, len(sections), 10000)]


def start_for(index):
    if index <= first_batch:
        return 0
    return (index - first_batch - 1) // 10000 * 10000 + first_batch
