#!/usr/bin/env python3
"""Only publish an APK when the Android release identity changes on main."""

from __future__ import annotations

import json
import os
import subprocess
from pathlib import Path
from typing import Any

RELEASE_IDENTITY_FIELDS = ("versionCode", "versionName", "releaseTag")
MAIN_REF = "refs/heads/main"


def changed_release_identity(previous: dict[str, Any], current: dict[str, Any]) -> list[str]:
    """Return release identity fields that differ; release-notes-only edits are not releases."""
    return [
        key
        for key in RELEASE_IDENTITY_FIELDS
        if previous.get(key) != current.get(key)
    ]


def main() -> int:
    current = json.loads(Path("version.json").read_text(encoding="utf-8"))
    before = os.environ.get("BEFORE_SHA", "")
    publish = False
    reason = "Only a main push that changes the release version may publish."

    if os.environ.get("GITHUB_REF") == MAIN_REF and before and set(before) != {"0"}:
        # Fail closed if the previous commit cannot be read: never publish an unverified version.
        previous_text = subprocess.check_output(
            ["git", "show", f"{before}:version.json"], text=True
        )
        previous = json.loads(previous_text)
        changed = changed_release_identity(previous, current)
        publish = bool(changed)
        reason = (
            "Version changed (" + ", ".join(changed) + "); release publishing is enabled."
            if publish
            else "Version is unchanged; this is a test build and will not be published."
        )

    output_path = os.environ.get("GITHUB_OUTPUT")
    if output_path:
        with open(output_path, "a", encoding="utf-8") as output:
            output.write("publish=true\n" if publish else "publish=false\n")
    print(f"::notice title=Release policy::{reason}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
