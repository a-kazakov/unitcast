"""Replay each changed button on the host and save matching complete requests."""

import argparse
from pathlib import Path
from equivalent_buttons import refresh

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "source",
        type=Path,
        nargs="?",
        default=Path("results"),
        help="Snapshot directory",
    )
    parser.add_argument("--replay", type=Path, default=Path("latest"))
    args = parser.parse_args()
    refresh(args.source, args.replay.resolve())
