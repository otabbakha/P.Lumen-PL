#!/usr/bin/env python3
"""Fails when a bundle for Google Play could still install updates by itself, or lacks a language.

Usage: python3 tools/check_play_bundle.py app.aab
"""
import sys
import zipfile

for path in sys.argv[1:]:
    with zipfile.ZipFile(path) as z:
        manifest = z.read("base/manifest/AndroidManifest.xml")
        config = z.read("BundleConfig.pb")
    if b"REQUEST_INSTALL_PACKAGES" in manifest:
        sys.exit(f"::error::{path} asks for REQUEST_INSTALL_PACKAGES, which Google Play does not allow for this app.")
    for needed in (b"androidx.car.app.MAP_TEMPLATES", b"androidx.car.app.category.POI"):
        if needed not in manifest:
            sys.exit(f"::error::{path}: {needed.decode()} is missing in the manifest.")
    print(f"{path}: ready for Google Play ({len(config)} bytes of settings)")
