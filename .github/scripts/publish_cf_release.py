#!/usr/bin/env python3
"""Publish the verified signed APK + manifest to the Cloudflare Worker (R2).

Uploads the APK binary first (`PUT /updates/release/apk/<versionCode>`) and then
publishes the manifest (`PUT /updates/release/manifest`), which atomically points
phones to the new release and prunes all older APKs so only 1 latest APK stays in R2.
"""

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path


def _put(url: str, data: bytes, content_type: str, secret: str, timeout: int = 120) -> dict:
    req = urllib.request.Request(
        url,
        data=data,
        method="PUT",
        headers={
            "Authorization": f"Bearer {secret}",
            "Content-Type": content_type,
            "Content-Length": str(len(data)),
            "User-Agent": "NChat-Release-Publisher",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")[:300]
        raise RuntimeError(f"PUT {url} failed with HTTP {err.code}: {detail}") from None
    except urllib.error.URLError as err:
        raise RuntimeError(f"PUT {url} failed: {err.reason}") from None


def publish_release(api_base: str, secret: str, manifest_path: Path, apk_path: Path) -> dict:
    base = api_base.strip().rstrip("/")
    if not base:
        raise RuntimeError("NCHAT_API_BASE is empty")
    if not base.startswith(("https://", "http://")):
        base = "https://" + base
    token = secret.strip()
    if len(token) < 16:
        raise RuntimeError("NCHAT_RELEASE_SECRET must be at least 16 characters")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    version_code = int(manifest["versionCode"])
    apk_bytes = apk_path.read_bytes()

    # Step 1: Upload the signed APK first so latest.json never points to a missing file.
    apk_url = f"{base}/updates/release/apk/{version_code}"
    _put(apk_url, apk_bytes, "application/vnd.android.package-archive", token, timeout=180)

    # Step 2: Publish the manifest (Worker computes canonical apkUrl and prunes older APKs).
    payload = {
        "versionCode": version_code,
        "versionName": manifest["versionName"],
        "releaseTag": manifest["releaseTag"],
        "signingCertSha256": manifest["signingCertSha256"],
        "releaseNotes": manifest.get("releaseNotes", ""),
        "apkUrls": [],
    }
    manifest_url = f"{base}/updates/release/manifest"
    return _put(
        manifest_url,
        json.dumps(payload).encode("utf-8"),
        "application/json; charset=utf-8",
        token,
        timeout=60,
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()

    api_base = os.environ.get("NCHAT_API_BASE", "")
    secret = os.environ.get("NCHAT_RELEASE_SECRET", "")
    try:
        result = publish_release(api_base, secret, args.manifest, args.apk)
    except (RuntimeError, KeyError, ValueError, OSError) as err:
        print(f"Cloudflare release publish failed: {err}", file=sys.stderr)
        sys.exit(1)

    pruned = result.get("prunedApks", 0)
    print(
        f"Published NChat release to Cloudflare R2 "
        f"(pruned {pruned} older APK(s); keeping only the 1 latest APK)."
    )


if __name__ == "__main__":
    main()
