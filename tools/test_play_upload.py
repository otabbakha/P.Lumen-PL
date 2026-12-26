#!/usr/bin/env python3
"""python3 -B tools/test_play_upload.py"""
import unittest

from play_upload import APP, PlayError, upload

EDIT = f"{APP}/edits/7"
COMMIT = f"{EDIT}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW"


class Google:
    """Answers like Google Play and remembers the requests."""

    def __init__(self, code=30907, there=("30905",), name="internal", refuse=None):
        self.code, self.there, self.name, self.refuse, self.log = code, there, name, refuse, []

    def __call__(self, method, path, body=None, content_type="application/json"):
        self.log.append((method, path, body))
        if self.refuse and self.refuse in path:
            raise PlayError("400: refused")
        if path == f"{APP}/edits":
            return {"id": "7"}
        if method == "GET":
            return {"tracks": [{"track": "production"}, {"track": "alpha", "releases": [{"versionCodes": ["99999"]}]},
                               {"track": self.name, "releases": [{"versionCodes": list(self.there)}]}]}
        return {"versionCode": self.code} if "/bundles" in path else {}

    def did(self, method):
        return [path for m, path, _ in self.log if m == method]


class Upload(unittest.TestCase):
    def test_new_version_goes_to_the_internal_test_only(self):
        for name in ("internal", "qa"):
            google = Google(name=name)
            self.assertIn("is in the internal test", upload(b"aab", "0.3.9-beta.7", google))
            self.assertEqual(google.did("PUT"), [f"{EDIT}/tracks/{name}"])
            release = next(b for m, _, b in google.log if m == "PUT")["releases"]
            self.assertEqual(release, [{"name": "0.3.9-beta.7", "versionCodes": ["30907"], "status": "completed"}])
            self.assertEqual(google.log[-1][1], COMMIT)

    def test_first_version(self):
        google = Google(there=())
        upload(b"aab", "0.3.9-beta.7", google)
        self.assertIn(COMMIT, google.did("POST"))

    def test_older_or_same_version_changes_nothing(self):
        for there in ("30907", "30910"):
            google = Google(there=(there,))
            self.assertIn("not needed", upload(b"aab", "0.3.9-beta.7", google))
            self.assertEqual(google.did("PUT"), [])
            self.assertNotIn(COMMIT, google.did("POST"))
            self.assertEqual(google.did("DELETE"), [EDIT])

    def test_no_internal_test(self):
        google = Google(name="beta")
        with self.assertRaises(PlayError):
            upload(b"aab", "0.3.9-beta.7", google)
        self.assertNotIn(COMMIT, google.did("POST"))

    def test_refused_is_an_error_and_cleaned_up(self):
        for step in ("/bundles", "/tracks/internal", ":commit"):
            google = Google(refuse=step)
            with self.assertRaises(PlayError):
                upload(b"aab", "0.3.9-beta.7", google)
            self.assertEqual(google.did("DELETE"), [EDIT])


unittest.main()
