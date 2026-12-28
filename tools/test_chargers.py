#!/usr/bin/env python3
"""Tests of the weekly run of chargers.py with a made-up server: python3 tools/test_chargers.py"""
import gzip, io, json, os, shutil, tempfile, unittest, urllib.error

import chargers as c

ALL = ["AD", "AT", "DE", "NL"]
REAL_DE, REAL_AROUND = c.ask_register_de, c.ask_around


class Run(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        self.asked, self.failing = [], {}
        self.near, self.near_failing = [], {}
        c.ask, c.ask_near = self.ask, self.ask_near
        self.register, self.around = [spot(i) for i in range(20)], lambda places: [{"lat": 52, "lon": 5, "tags": {"amenity": "cafe"}}]
        c.ask_register, c.ask_around, c.ask_roads = lambda: self.answer(self.register), lambda p, *_: self.answer(self.around)(p), lambda p, *_: []
        c.ask_register_de = lambda: self.answer(self.german)
        self.german = [pole(lat=50 + i / 50) for i in range(20)]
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

    def test_for_the_first_time_only_with_what_is_near(self):
        self.around = RuntimeError("504")
        self.assertEqual((0, True), self.go()[:2])
        self.assertIsNone(self.more())
        self.around = lambda places: []
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual(c.day(), self.more()["near"])

    def test_when_the_time_is_up_the_countries_are_published_and_the_next_run_goes_on(self):
        c.ask_around, places = REAL_AROUND, []
        self.addCleanup(setattr, c, "overpass", c.overpass)
        self.addCleanup(setattr, c.time, "time", c.time.time)
        # 500 fast stations of the register, far apart: three questions.
        self.register = []
        self.german = [pole(lat=48 + i / 100, lon=9 + j / 2) for i in range(100) for j in range(5)]
        late, now = 0, c.time.time

        def answer(q, timeout):
            nonlocal late
            places.append(q.count("around:") // 4)
            if len(places) == 2:
                late = 151 * 60
            return [{"type": "node", "id": len(places), "lat": 48, "lon": 9, "tags": {"amenity": "cafe"}}]
        c.overpass, c.time.time = answer, lambda: now() + late
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual([200, 200], places)
        countries = c.load(f"{self.dir}/new/index.json")
        self.assertEqual((ALL, None), (sorted(countries), countries["DE"].get("more")))
        # Only the rest is asked for, and nothing is left behind.
        shutil.copytree(f"{self.dir}/new", f"{self.dir}/old")
        self.assertEqual((0, True), self.go()[:2])
        self.assertEqual([200, 200, 100], places)
        self.assertEqual((500, c.day()), (c.load(f"{self.dir}/new/index.json")["DE"]["more"]["stations"], c.load(f"{self.dir}/new/index.json")["DE"]["more"]["near"]))
        self.assertFalse(os.path.exists(f"{self.dir}/part/DE.bnetza.answers"))

    def test_waiting_for_a_busy_server_ends_with_the_time(self):
        self.addCleanup(setattr, c, "overpass", c.overpass)
        waited, busy = [], urllib.error.HTTPError("", 429, "", {}, None)

        def answer(q, timeout):
            raise busy
        c.overpass, c.time.sleep = answer, waited.append
        now = 1000.0
        self.addCleanup(setattr, c.time, "time", c.time.time)
        c.time.time = lambda: now + sum(waited)
        self.assertRaises(c.TimeUp, c.ask_places, [(5000000, 900000)], [(["nwr"], "out;")], now + 70, f"{self.dir}/answers")
        self.assertEqual([30, 40], waited)

    def test_no_register_at_all_is_no_reason_to_wait(self):
        self.register = urllib.error.URLError("unreachable")
        self.assertEqual((0, True), self.go()[:2])
        self.assertIsNone(self.more())


def spot(i=0, lat=52.0, lon=5.0, name="Net A", kw=150000, status="AVAILABLE", **more):
    """A made-up station of the register."""
    return {"coordinates": {"latitude": str(lat + i / 50), "longitude": str(lon)}, "operator": {"name": name} if name else None, "publish": True,
            "evses": [{"evse_id": f"NL*AAA*E{lat}{lon}{i}{name}", "status": status, "connectors": [
                {"standard": "IEC_62196_T2_COMBO", "power_type": "DC", "max_electric_power": kw, "max_voltage": 400, "max_amperage": 500}]}], **more}


def pole(lat=50.0, lon=9.0, name="Net A GmbH", shown="", kw="150", plug="DC Fahrzeugkupplung Typ Combo 2 (CCS)", points=2, **more):
    """A made-up charger of the German register."""
    return {"Betreiber": name, "Anzeigename (Karte)": shown, "Anzahl Ladepunkte": str(points), "Nennleistung Ladeeinrichtung [kW]": kw, "Öffnungszeiten": "Keine Angabe",
            "Breitengrad": f"{lat:.6f}".replace(".", ","), "Längengrad": f"{lon:.6f}".replace(".", ","), "Steckertypen1": plug, "Nennleistung Stecker1": kw, **more}


AC = {"plug": "AC Typ 2 Steckdose", "kw": "22"}


class German(unittest.TestCase):
    def test_a_line(self):
        self.assertEqual([(5000000, 900000, "2", "150", "1", "Net A", "")], c.registered_de([pole()]))
        self.assertEqual([(5000000, 900000, "2", "22", "2", "Net A", "")], c.registered_de([pole(**AC)]))
        self.assertEqual(("ALDI SÜD", ""), c.registered_de([pole(name="ALDI SÜD Immobilienverwaltungs-SE & Co. oHG", shown="ALDI SÜD")])[0][5:])
        self.assertEqual(("Aral Pulse", "BP Europa"), c.registered_de([pole(name="BP Europa SE", shown="Aral Pulse")])[0][5:])

    def test_names(self):
        for company, name in (("EnBW mobility+ AG und Co.KG ", "EnBW"), ("Lidl Dienstleistung GmbH & Co. KG", "Lidl"), ("Shell Deutschland GmbH", "Shell"), ("IONITY GmbH", "IONITY"),
                              ("E.ON Drive Infrastructure GmbH", "E.ON Drive Infrastructure"), ("Stadtwerke Speyer GmbH", "Stadtwerke Speyer"), ("GmbH", "GmbH"), ("Agrar Service", "Agrar Service")):
            self.assertEqual(name, c.brand(company))

    def test_power(self):
        def kw(**more):
            return c.registered_de([pole(**more)])[0][3]
        self.assertEqual("150", kw(kw="300", **{"Nennleistung Ladeeinrichtung [kW]": "150"}))
        self.assertEqual("150", kw(plug="AC Typ 2 Steckdose; DC Fahrzeugkupplung Typ Combo 2 (CCS)", kw="150", **{"Nennleistung Stecker1": "43; 150"}))
        self.assertEqual("", kw(plug=AC["plug"], kw="22000"))
        self.assertEqual("3.7", kw(plug=AC["plug"], kw="3,7"))

    def test_chargers_side_by_side_are_one_station(self):
        rows = [pole(points=2), pole(lat=50.0003, points=4, kw="300"), pole(lat=50.0002, name="Net B GmbH"), pole(lat=50.0002, **AC), pole(lat=50.001)]
        self.assertEqual([("6", "300", "1", "Net A"), ("2", "150", "1", "Net A"), ("2", "150", "1", "Net B"), ("2", "22", "2", "Net A")], [r[2:6] for r in c.registered_de(rows)])
        self.assertEqual("60", c.registered_de([pole(points=2)] * 40)[0][2])

    def test_left_out(self):
        self.assertEqual([], c.registered_de([pole(lat=40), pole(name="Milence Germany GmbH"), pole(**AC, **{"Informationen zum Parkraum": "Nur für Kunden/Besucher"}), {**pole(), "Breitengrad": "50,12"}, {**pole(), "Längengrad": ""}]))
        self.assertEqual(2, len(c.registered_de([pole(**{"Informationen zum Parkraum": "Nur für Kunden/Besucher"}),
                                                 {**pole(lat=51, **AC), "Informationen zum Parkraum": "Nur für Kunden/Besucher", "Öffnungszeiten": "247"}])))

    def test_the_link_is_on_the_page(self):
        base = "https://data.bundesnetzagentur.de/x/Ladesaeulenregister_BNetzA_2027-01-15.csv"
        answers = {c.BNETZA: f'<a href="{base[:-3]}xlsx">a</a> <a href="{base}">b</a>'.encode(),
                   base: "\ufeffHinweis;;\n;;\nLadeeinrichtungs-ID;Betreiber\n1;Net A\n".encode()}
        real = c.urllib.request.urlopen
        self.addCleanup(setattr, c.urllib.request, "urlopen", real)
        c.urllib.request.urlopen = lambda r, timeout: io.BytesIO(answers[r.full_url])
        self.assertEqual([{"Ladeeinrichtungs-ID": "1", "Betreiber": "Net A"}], REAL_DE())
        answers[c.BNETZA] = b"moved"
        self.assertRaises(RuntimeError, REAL_DE)


def point(lat=48.0, lon=2.0, operator="Net A France", sign="", kw="150.0", plug="combo_ccs", source="s1", date="2026-12-01", **more):
    return {"consolidated_latitude": str(lat), "consolidated_longitude": str(lon), "nom_operateur": operator, "nom_enseigne": sign, "puissance_nominale": kw,
            "prise_type_" + plug: "true", "condition_acces": "Accès libre", "implantation_station": "Voirie", "station_deux_roues": "false",
            "datagouv_dataset_id": source, "date_maj": date, **more}


class French(unittest.TestCase):
    def lines(self, *points):
        return [r[2:] for r in c.registered_fr(points)]

    def test_a_line_per_station(self):
        self.assertEqual([(4800000, 200000, "2", "300", "1", "Net A", "")], c.registered_fr([point(), point(kw="300.0")]))
        self.assertEqual([("1", "150", "1", "Net A", ""), ("1", "22", "2", "Net A", "")], self.lines(point(), point(kw="22.0", plug="2")))

    def test_names(self):
        self.assertEqual("Freshmile", self.lines(point(operator="Freshmile | FR*FR1"))[0][3])
        self.assertEqual("Net A", self.lines(point(sign="Aire de Repos"))[0][3], "the name of a place")
        signs = self.lines(*(point(lat=48 + i / 10, sign="eborn") for i in range(5)))
        self.assertEqual({("eborn", "Net A")}, {r[3:] for r in signs}, "a sign in five places is a network")

    def test_power(self):
        self.assertEqual("3", self.lines(point(plug="2"))[0][2], "nothing but CCS delivers 150 kW")
        self.assertEqual([("1", "", "2", "Net A", "")], self.lines(point(plug="2", kw="50.0")))
        self.assertEqual([("1", "50", "0", "Net A", "")], self.lines(point(plug="chademo", kw="50.0")))
        self.assertEqual("", self.lines(point(kw="16000.0"))[0][1])

    def test_left_out(self):
        slow = {"plug": "2", "kw": "22.0"}
        self.assertEqual([], self.lines(point(lat=-21.1, lon=55.5), point(operator="Milence"), point(plug="ef", kw="3.7"), point(**slow, condition_acces="Accès réservé"),
                                        point(plug="2", kw="7.0", station_deux_roues="true")))
        self.assertEqual(2, len(self.lines(point(condition_acces="Accès réservé"), point(lat=49, **slow, condition_acces="Accès réservé", implantation_station="Parking public"))))

    def test_reported_twice(self):
        self.assertEqual("3", self.lines(*[point()] * 3, *[point(source="s2")] * 2)[0][0], "two sources tell of the same points")
        self.assertEqual(["Net B"], [r[3] for r in self.lines(point(), point(operator="Net B", date="2026-12-20"))], "a new operator in the same spot")
        self.assertEqual(2, len(self.lines(point(), point(operator="Net B", kw="300.0"))))

    def test_an_old_entry_of_another_source_a_little_further_away(self):
        def left(*points):
            return sorted(r[0] for r in self.lines(*points))
        new = [point(source="s2", date="2026-12-01")] * 4
        old = {"lat": 48.0015, "operator": "Net A", "date": "2023-03-21"}
        self.assertEqual(["4"], left(*new, point(**old)))
        self.assertEqual(["1", "4"], left(*new, point(**{**old, "date": "2026-11-20"})), "both up to date: the other side of a motorway")
        self.assertEqual(["1", "4"], left(*new, point(**old, source="s2")), "one source has both sides")
        self.assertEqual(["1", "4"], left(*new, point(**{**old, "operator": "Net B"})))
        self.assertEqual(["1", "4"], left(*new, point(**{**old, "lat": 48.003})))
        self.assertEqual(["4", "9"], left(*new, *[point(**old)] * 9), "much larger: another station")

    def test_one_spelling(self):
        self.assertEqual({"Lidl"}, {r[3] for r in self.lines(point(operator="LIDL"), point(lat=49, operator="Lidl France"), point(lat=50, operator="Lidl"))})

    def test_only_for_customers(self):
        reserved = {"condition_acces": "Accès réservé", "implantation_station": "Parking privé réservé à la clientèle"}
        self.assertEqual([], self.lines(point(**reserved)))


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
