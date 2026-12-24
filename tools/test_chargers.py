#!/usr/bin/env python3
"""Tests of the weekly run of chargers.py with a made-up server: python3 tools/test_chargers.py"""
import json, os, shutil, tempfile, unittest, urllib.error

import chargers as c

ALL = ["AD", "AT", "DE", "NL"]


class Run(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        self.asked, self.failing = [], {}
        c.ask = self.ask
        c.time.sleep = lambda s: None

    def ask(self, cc):
        self.asked.append(cc)
        if cc in self.failing:
            raise self.failing[cc]
        return [{"lat": 48 + i / 100, "lon": 9, "tags": {"operator": "X"}} for i in range(10)]

    def old(self, **ages):
        """Published files, so many days old."""
        d = f"{self.dir}/old"
        os.makedirs(d, exist_ok=True)
        for cc in ages:
            with open(f"{d}/{cc}.tsv.gz", "wb") as f:
                f.write(b"old")
        with open(f"{d}/index.json", "w") as f:
            json.dump({"countries": {cc: {"date": c.day(a), "stations": 10, "bytes": 3, "cells": []} for cc, a in ages.items()}}, f)

    def go(self):
        """Exit code, whether to publish, and the age in days of each country's file."""
        self.asked.clear()
        out = f"{self.dir}/new"
        shutil.rmtree(out, ignore_errors=True)
        os.environ["GITHUB_OUTPUT"] = f"{self.dir}/output"
        open(os.environ["GITHUB_OUTPUT"], "w").close()
        code = c.main([out, "--old", f"{self.dir}/old", "--part", f"{self.dir}/part", *ALL])
        with open(os.environ["GITHUB_OUTPUT"]) as f:
            publish = "publish=true" in f.read()
        for cc in c.load(f"{out}/index.json"):
            self.assertTrue(os.path.exists(f"{out}/{cc}.tsv.gz"))
        return code, publish, {cc: e["date"] for cc, e in c.load(f"{out}/index.json").items()}

    def test_first_time(self):
        self.assertEqual((0, True, {cc: c.day() for cc in ALL}), self.go())

    def test_first_time_broken_off_and_continued(self):
        self.failing = {"DE": RuntimeError("504"), "NL": RuntimeError("504")}
        code, publish, _ = self.go()
        self.assertEqual((1, False), (code, publish))
        self.failing = {}
        self.assertEqual((0, True, {cc: c.day() for cc in ALL}), self.go())
        self.assertEqual(["DE", "NL"], self.asked)

    def test_all_fresh(self):
        self.old(AD=1, AT=5, DE=0, NL=5)
        code, publish, _ = self.go()
        self.assertEqual((0, False, []), (code, publish, self.asked))

    def test_all_old_and_no_server(self):
        self.old(AD=7, AT=7, DE=7, NL=7)
        self.failing = {cc: urllib.error.URLError("unreachable") for cc in ALL}
        self.assertEqual((0, False, {cc: c.day(7) for cc in ALL}), self.go())
        self.assertEqual(ALL[:3], self.asked)

    def test_far_too_old_fails(self):
        self.old(AD=30, AT=7, DE=7, NL=7)
        self.failing = {cc: urllib.error.URLError("unreachable") for cc in ALL}
        self.assertEqual((1, False), self.go()[:2])

    def test_half_new_is_published_and_the_rest_follows(self):
        self.old(AD=7, AT=7, DE=7, NL=7)
        self.failing = {"DE": RuntimeError("504"), "NL": RuntimeError("504")}
        self.assertEqual((0, True, {"AD": c.day(), "AT": c.day(), "DE": c.day(7), "NL": c.day(7)}), self.go())
        shutil.rmtree(f"{self.dir}/old")
        shutil.copytree(f"{self.dir}/new", f"{self.dir}/old")
        # Still no answer: nothing new, so nothing is published again.
        self.assertEqual((0, False), self.go()[:2])
        self.assertEqual({"DE", "NL"}, set(self.asked))
        self.failing = {}
        self.assertEqual((0, True, {cc: c.day() for cc in ALL}), self.go())
        self.assertEqual(["DE", "NL"], self.asked)

    def test_suspiciously_small_answer_keeps_the_old_file(self):
        self.old(AD=7, AT=0, DE=0, NL=0)
        index = f"{self.dir}/old/index.json"
        with open(index) as f:
            d = json.load(f)
        d["countries"]["AD"]["stations"] = 100
        with open(index, "w") as f:
            json.dump(d, f)
        self.assertEqual((0, False), self.go()[:2])


if __name__ == "__main__":
    unittest.main(buffer=True)
