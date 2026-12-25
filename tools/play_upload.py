#!/usr/bin/env python3
"""Puts a bundle into the internal test at Google Play. No other track is ever touched.

Usage: PLAY_TOKEN=... python3 tools/play_upload.py app.aab 0.3.9-beta.7

Saving at Google ("commit") also sends every change for review that was saved in the Play Console
but not sent yet, and there is no way to ask for those beforehand. So the upload is switched off
(repository variable PLAY_ACCESS) while such changes are waiting there on purpose.
"""
import json
import os
import sys
import urllib.error
import urllib.request

PACKAGE = "app.plumen"
HOST = "https://androidpublisher.googleapis.com"
APP = f"/androidpublisher/v3/applications/{PACKAGE}"
INTERNAL = ("internal", "qa")  # Google uses both names for the internal test


class PlayError(Exception):
    pass


def call(method, path, body=None, content_type="application/json"):
    """One request to Google; returns the answer as a dict."""
    if isinstance(body, dict):
        body = json.dumps(body).encode()
    request = urllib.request.Request(HOST + path, data=body, method=method, headers={
        "Authorization": f"Bearer {os.environ['PLAY_TOKEN']}", "Content-Type": content_type})
    try:
        with urllib.request.urlopen(request, timeout=600) as answer:
            return json.loads(answer.read() or b"{}")
    except urllib.error.HTTPError as e:
        text = e.read().decode(errors="replace")
        try:
            text = json.loads(text)["error"]["message"]
        except (ValueError, KeyError, TypeError):
            pass
        raise PlayError(f"{e.code}: {text}") from None


def upload(bundle, version, call=call):
    """Returns what happened, as one sentence. Raises PlayError when Google refuses."""
    edit = f"{APP}/edits/" + call("POST", f"{APP}/edits", {})["id"]
    committed = False
    try:
        tracks = call("GET", f"{edit}/tracks").get("tracks", [])
        track = next((t for t in tracks if t["track"] in INTERNAL), None)
        if track is None:
            raise PlayError("There is no internal test at Google Play.")
        there = [int(c) for r in track.get("releases", []) for c in r.get("versionCodes", [])]

        code = int(call("POST", f"/upload{edit}/bundles?uploadType=media", bundle,
                        "application/octet-stream")["versionCode"])
        # Two merges shortly after each other: the older build may finish last.
        if there and max(there) >= code:
            return f"The internal test already has {max(there)}, {version} ({code}) is not needed."

        call("PUT", f"{edit}/tracks/{track['track']}", {
            "track": track["track"],
            "releases": [{"name": version, "versionCodes": [str(code)], "status": "completed"}]})
        # By default Google would cancel a review that is still running.
        call("POST", f"{edit}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW", b"")
        committed = True
        return f"{version} ({code}) is in the internal test."
    finally:
        if not committed:
            try:
                call("DELETE", edit)
            except (PlayError, OSError):
                pass  # Google drops it by itself later


if __name__ == "__main__":
    with open(sys.argv[1], "rb") as f:
        data = f.read()
    try:
        print("::notice::" + upload(data, sys.argv[2]))
    except PlayError as e:
        sys.exit(f"::error::Google Play did not take the version. {e}")
