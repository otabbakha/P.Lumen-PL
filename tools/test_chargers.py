#!/usr/bin/env python3
"""Tests of the weekly run of chargers.py with a made-up server: python3 tools/test_chargers.py"""
import gzip, json, os, shutil, tempfile, unittest, urllib.error

import chargers as c

ALL = ["AD", "AT", "DE", "NL"]


class Run(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        self.asked, self.failing = [], {}
        self.near, self.near_failing = [], {}
        c.ask, c.ask_near = self.ask, self.ask_near
        self.register, self.around = [spot(i) for i in range(20)], lambda places: [{"lat": 52, "lon": 5, "tags": {"amenity": "cafe"}}]
        c.ask_register, c.ask_around, c.ask_roads = lambda: self.answer(self.register), lambda p: self.answer(self.around)(p), lambda p: []
        c.time.sleep = lambda s: None

    def ask(self, cc):
        self.asked.append(cc)
        if cc in self.failing:
            raise self.failing[cc]
        return [{"lat": 48 + i / 100, "lon": 9, "tags": {"operator": "X"}} for i in range(10)]

    def ask_near(self, cc):
        self.near.append(cc)
        if cc in self.failing or cc in self.near_failing:
            raise {**self.failing, **self.near_failing}[cc]
        return [{"lat": 48, "lon": 9, "tags": {"amenity": "charging_station", "socket:type2_combo": "2"}}, {"lat": 48.001, "lon": 9, "tags": {"amenity": "cafe"}}]

    @staticmethod
    def answer(what):
        if isinstance(what, Exception):
            raise what
        return what

    def old(self, **ages):
        """Published files, so many days old."""
        d = f"{self.dir}/old"
        os.makedirs(d, exist_ok=True)
        for cc in ages:
            with open(f"{d}/{cc}.tsv.gz", "wb") as f:
                f.write(b"old")
            with gzip.open(f"{d}/{cc}.near.tsv.gz", "wb") as f:
                f.write(b"4800000\t900000\t1\n")
        with open(f"{d}/index.json", "w") as f:
            json.dump({"countries": {cc: {"date": c.day(a), "stations": 10, "bytes": 3, "cells": [], "near": c.day(a)} for cc, a in ages.items()}}, f)

    def go(self):
        """Exit code, whether to publish, and the age in days of each country's file."""
        self.asked.clear()
        self.near.clear()
        out = f"{self.dir}/new"
        shutil.rmtree(out, ignore_errors=True)
        os.environ["GITHUB_OUTPUT"] = f"{self.dir}/output"
        open(os.environ["GITHUB_OUTPUT"], "w").close()
        code = c.main([out, "--old", f"{self.dir}/old", "--part", f"{self.dir}/part", *ALL])
        with open(os.environ["GITHUB_OUTPUT"]) as f:
            publish = "publish=true" in f.read()
        for cc in c.load(f"{out}/index.json"):
            self.assertTrue(os.path.exists(f"{out}/{cc}.tsv.gz"))
        self.dates = {cc: e.get("near") for cc, e in c.load(f"{out}/index.json").items()}
        for cc, date in self.dates.items():
            self.assertEqual(bool(date), os.path.exists(f"{out}/{cc}.near.tsv.gz"))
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
        self.near_failing = {"AD": RuntimeError("504")}
        self.assertEqual((0, False), self.go()[:2])

    def test_what_is_near_never_holds_up_the_stations(self):
        self.near_failing = {"DE": RuntimeError("504")}
        self.assertEqual((0, True, {cc: c.day() for cc in ALL}), self.go())
        self.assertEqual({"AD": c.day(), "AT": c.day(), "DE": None, "NL": c.day()}, self.dates)
        shutil.copytree(f"{self.dir}/new", f"{self.dir}/old")
        self.near_failing = {}
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual(([], ["DE"]), (self.asked, self.near))
        self.assertEqual({cc: c.day() for cc in ALL}, self.dates)

    def test_files_from_before_there_was_a_second_one(self):
        self.old(AD=1, AT=1, DE=1, NL=1)
        index = f"{self.dir}/old/index.json"
        with open(index) as f:
            d = json.load(f)
        for cc, e in d["countries"].items():
            del e["near"]
            os.remove(f"{self.dir}/old/{cc}.near.tsv.gz")
        with open(index, "w") as f:
            json.dump(d, f)
        self.assertEqual((0, True, {cc: c.day(1) for cc in ALL}), self.go())
        self.assertEqual(([], ALL), (self.asked, self.near))


    def more(self):
        return c.load(f"{self.dir}/new/index.json")["NL"].get("more")

    def test_the_register_is_a_file_of_its_own(self):
        self.go()
        m = self.more()
        # The ten of OpenStreetMap are far away from those of the register.
        self.assertEqual(("NL.ndw", 30, c.day(), c.day()), (m["file"], m["stations"], m["date"], m["near"]))
        self.assertEqual(30, len(c.read(f"{self.dir}/new/NL.ndw.tsv.gz")))
        self.assertEqual(10, len(c.read(f"{self.dir}/new/NL.tsv.gz")))
        self.assertEqual([(5200000, 500000, "4")], c.read(f"{self.dir}/new/NL.ndw.near.tsv.gz"))
        shutil.copytree(f"{self.dir}/new", f"{self.dir}/old")
        self.assertEqual((0, False), self.go()[:2])
        self.assertEqual(m, self.more())

    def published(self, **ages):
        """A finished run becomes the published files, with other dates for the Netherlands."""
        self.go()
        shutil.rmtree(f"{self.dir}/part", ignore_errors=True)
        shutil.copytree(f"{self.dir}/new", f"{self.dir}/old")
        index = f"{self.dir}/old/index.json"
        with open(index) as f:
            d = json.load(f)
        nl = d["countries"]["NL"]
        nl["date"], nl["more"]["date"], nl["more"]["near"] = c.day(ages["osm"]), c.day(ages["register"]), c.day(ages["register"])
        with open(index, "w") as f:
            json.dump(d, f)
        return nl["more"]

    def test_the_register_stays_when_only_openstreetmap_answers(self):
        more = self.published(osm=7, register=7)
        self.register = urllib.error.URLError("unreachable")
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual(["NL"], self.asked)
        self.assertEqual(more, self.more())
        self.assertEqual(30, len(c.read(f"{self.dir}/new/NL.ndw.tsv.gz")))

    def test_the_register_stays_when_only_openstreetmap_is_due(self):
        more = self.published(osm=7, register=2)
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual(more, self.more())

    def test_a_missing_or_small_register_keeps_the_old_file(self):
        self.go()
        shutil.copytree(f"{self.dir}/new", f"{self.dir}/old")
        index = f"{self.dir}/old/index.json"
        with open(index) as f:
            d = json.load(f)
        d["countries"]["NL"]["more"].update(date=c.day(7), near=c.day(7))
        with open(index, "w") as f:
            json.dump(d, f)
        shutil.rmtree(f"{self.dir}/part")
        for bad in (urllib.error.URLError("unreachable"), self.register[:5]):
            good, self.register = self.register, bad
            self.assertEqual((0, False), self.go()[:2])
            self.assertEqual((c.day(7), 30), (self.more()["date"], self.more()["stations"]))
            self.assertEqual(30, len(c.read(f"{self.dir}/new/NL.ndw.tsv.gz")))
            self.register = good
        # Without an answer about what is near, the stations are new and the rest stays.
        self.around = RuntimeError("504")
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual((c.day(), c.day(7)), (self.more()["date"], self.more()["near"]))
        self.assertTrue(os.path.exists(f"{self.dir}/new/NL.ndw.near.tsv.gz"))

    def test_no_register_at_all_is_no_reason_to_wait(self):
        self.register = urllib.error.URLError("unreachable")
        self.assertEqual((0, True), self.go()[:2])
        self.assertIsNone(self.more())


def spot(i=0, lat=52.0, lon=5.0, name="Net A", kw=150000, status="AVAILABLE", **more):
    """A made-up station of the register."""
    return {"coordinates": {"latitude": str(lat + i / 50), "longitude": str(lon)}, "operator": {"name": name} if name else None, "publish": True,
            "evses": [{"evse_id": f"NL*AAA*E{lat}{lon}{i}{name}", "status": status, "connectors": [
                {"standard": "IEC_62196_T2_COMBO", "power_type": "DC", "max_electric_power": kw, "max_voltage": 400, "max_amperage": 500}]}], **more}


class Register(unittest.TestCase):
    def test_power(self):
        def kw(watts, kind="DC", volts=0, amps=0):
            return c.power({"max_electric_power": watts, "power_type": kind, "max_voltage": volts, "max_amperage": amps})
        self.assertEqual([150, 150, 11, 0], [kw(150000), kw(150), kw(11000, "AC_3_PHASE"), kw(None)])
        # Nothing entered, or nothing that can be true: out of volts and amperes.
        self.assertEqual([200, 200, 0], [kw(None, volts=400, amps=500), kw(7360000, volts=400, amps=500), kw(7360000)])
        self.assertAlmostEqual(11.04, kw(350000, "AC_3_PHASE", 230, 16))

    def test_only_stations_in_use_and_open_to_everybody(self):
        self.assertEqual([], c.registered([spot(status="REMOVED"), spot(status="PLANNED"), spot(publish=False), spot(lat=48.0),
                                           spot(suboperator={"name": "Op afgesloten terrein"}), {"coordinates": None}]))
        self.assertEqual([(5200000, 500000, "1", "150", "1", "Net A", "Net B")], c.registered([spot(suboperator={"name": "Net B"})]))
        self.assertEqual("Net B", c.registered([spot(name="", suboperator={"name": "Net B"})])[0][5])

    def test_one_line_per_place_and_operator(self):
        a, b = spot(), spot()
        b["evses"][0].update(evse_id="NL-AAA-E2", connectors=[{"standard": "IEC_62196_T2", "power_type": "AC_3_PHASE", "max_electric_power": 22000}])
        self.assertEqual([(5200000, 500000, "2", "150", "3", "Net A", "")], c.registered([a, b]))
        # The same point again, from another operator.
        self.assertEqual(1, len(c.registered([a, {**a, "operator": {"name": "Net B"}}])))

    def test_left_overs_of_a_station_with_a_new_operator(self):
        def names(*spots):
            return sorted(r[5] for r in c.registered(spots))
        old, new = spot(name="Old", last_updated=c.day(80) + "T10:00:00Z"), spot(lat=52.0004, name="New", last_updated=c.day() + "T10:00:00Z")
        self.assertEqual(["New"], names(old, new))
        # Alone, with news of its own, further away, or with other power it stays.
        self.assertEqual(["Old"], names(old))
        self.assertEqual(["New", "Old"], names({**old, "last_updated": c.day(5) + "T10:00:00Z"}, new))
        self.assertEqual(["New", "Old"], names(old, spot(lat=52.001, name="New", last_updated=c.day())))
        self.assertEqual(["New", "Old"], names(old, spot(lat=52.0004, name="New", kw=300000, last_updated=c.day())))

    def test_of_a_point_reported_twice_the_newest_counts(self):
        old, new = spot(name="Old", last_updated=c.day(80)), spot(name="New", last_updated=c.day())
        new["evses"][0]["evse_id"] = old["evses"][0]["evse_id"]
        for order in ([old, new], [new, old]):
            self.assertEqual(["New"], [r[5] for r in c.registered(order)])

    def test_broken_for_months(self):
        self.assertEqual([], c.registered([spot(status="INOPERATIVE", last_updated=c.day(80))]))
        self.assertEqual(1, len(c.registered([spot(status="INOPERATIVE", last_updated=c.day(5))])))

    def line(self, metres, name="Net A", kw="150", plugs="1", more=""):
        return (round(5200000 + metres / 1.112), 500000, "2", kw, plugs, name, more)

    def kept(self, r, *roads):
        official = [self.line(0), (5300000, 500000, "2", "11", "2", "Net A", "")]
        return r in c.together(official, [r], lambda places: roads)

    def test_fast_stations_only_openstreetmap_knows(self):
        self.assertFalse(self.kept(self.line(150)))
        self.assertFalse(self.kept(self.line(150, "Net A GmbH · Park")))
        self.assertFalse(self.kept(self.line(150, "Other", more="Net A")))
        self.assertTrue(self.kept(self.line(150, "Other")))
        self.assertTrue(c.same_operator(self.line(0, "E.ON Drive · Essent"), self.line(0, "Essent | E.ON Drive Public")))
        self.assertTrue(self.kept(self.line(210)))
        self.assertFalse(self.kept(self.line(90, "")))
        self.assertTrue(self.kept(self.line(150, "")))
        # A slow one of the register does not replace a fast one.
        self.assertTrue(self.kept((5300000, 500000, "2", "150", "1", "Net A", "")))

    def test_the_other_side_of_a_motorway_stays(self):
        across, beside = [(5200060, 499000), (5200060, 501000)], [(5199000, 500100), (5201000, 500100)]
        self.assertTrue(self.kept(self.line(150), across))
        self.assertFalse(self.kept(self.line(150), beside))

    def test_slow_stations_only_openstreetmap_knows(self):
        self.assertFalse(self.kept(self.line(90, "Other", "11", "2")))
        self.assertTrue(self.kept(self.line(110, "Net A", "11", "2")))


class Near(unittest.TestCase):
    FAST = {"amenity": "charging_station", "socket:type2_combo": "2"}

    def lines(self, *around, tags=FAST, at=(48.0, 9.0)):
        return c.surroundings([{"lat": at[0], "lon": at[1], "tags": tags}, *around])

    def at(self, lat, lon=9.0, **tags):
        return {"lat": lat, "lon": lon, "tags": tags}

    def test_within_200_m(self):
        self.assertEqual(["4800000\t900000\t1\n"], self.lines(self.at(48.0017, amenity="toilets"), self.at(48.0019, amenity="cafe")))
        # A degree of longitude is shorter here.
        self.assertEqual(["4800000\t900000\t4\n"], self.lines(self.at(48, 9.0026, amenity="cafe"), self.at(48, 9.0028, amenity="toilets")))
        self.assertEqual([], self.lines())
        self.assertEqual([], self.lines(self.at(48, amenity="cafe"), tags={"amenity": "charging_station", "socket:type2": "2"}))

    def test_a_large_building_counts_from_its_edge(self):
        shop = {"bounds": {"minlat": 48.001, "maxlat": 48.004, "minlon": 8.99, "maxlon": 9.01}, "tags": {"shop": "supermarket"}}
        self.assertEqual(["4800000\t900000\t8\n"], self.lines(shop))

    def test_kinds(self):
        def of(**t):
            return sorted(c.KINDS[k] for k in c.kinds(t))
        self.assertEqual(["shop", "toilets"], of(amenity="fuel", shop="kiosk", toilets="yes"))
        self.assertEqual([], of(amenity="fuel", shop="no", toilets="no"))
        self.assertEqual([], of(amenity="toilets", access="private"))
        self.assertEqual(["cafe"], of(shop="bakery"))
        self.assertEqual(["seating"], of(leisure="picnic_table"))
        self.assertEqual(["food"], of(amenity="fast_food", toilets="yes"))

    def test_a_service_area_only_counts_for_a_station_inside(self):
        ring = [(47.99, 8.999), (47.99, 9.02), (48.01, 9.02), (48.01, 8.999), (47.99, 8.999)]
        area = {"geometry": [{"lat": a, "lon": o} for a, o in ring], "tags": {"highway": "services", "toilets": "yes"}}
        self.assertEqual(["4800000\t900000\t1\n"], self.lines(area))
        self.assertEqual([], self.lines(area, at=(48.0, 8.998)))
        self.assertEqual([], self.lines(self.at(48, highway="services", toilets="yes")))


if __name__ == "__main__":
    unittest.main(buffer=True)
