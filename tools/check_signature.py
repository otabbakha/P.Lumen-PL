#!/usr/bin/env python3
"""Fails unless an APK is signed with the P.Lumen release certificate.

An update only installs over the existing app when both are signed with the same key. If the
SIGNING_SEED secret were changed by mistake (even a trailing space), CI would otherwise publish
APKs that phones refuse to install.  Usage: python3 tools/check_signature.py app.apk
"""
import hashlib
import struct
import sys

# SHA-256 of the release certificate (public; same as `apksigner verify --print-certs`).
EXPECTED = "9cdc4a3ec8af2454125c36feb48b5c55dd8cd1df11852c9cbec3d05d92c5dbc4"


def certificate_sha256(path: str) -> str:
    """First signer certificate from the APK Signature Scheme v2/v3 block."""
    data = open(path, "rb").read()
    eocd = data.rfind(b"PK\x05\x06")
    cd = struct.unpack("<I", data[eocd + 16:eocd + 20])[0]
    if data[cd - 16:cd] != b"APK Sig Block 42":
        sys.exit(f"{path}: no APK signing block")
    size = struct.unpack("<Q", data[cd - 24:cd - 16])[0]
    block = data[cd - size - 8:cd]
    i = block.find(b"\x30\x82")
    while i >= 0:
        length = struct.unpack(">H", block[i + 2:i + 4])[0]
        der = block[i:i + 4 + length]
        if der[4:6] == b"\x30\x82" and length > 500:
            return hashlib.sha256(der).hexdigest()
        i = block.find(b"\x30\x82", i + 1)
    sys.exit(f"{path}: no certificate found")


for apk in sys.argv[1:]:
    got = certificate_sha256(apk)
    if got != EXPECTED:
        sys.exit(f"::error::{apk} is signed with another key ({got[:16]}…), expected {EXPECTED[:16]}…. "
                 "Check the SIGNING_SEED secret; nothing is published.")
    print(f"{apk}: release certificate OK")
