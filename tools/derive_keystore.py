#!/usr/bin/env python3
"""Derives the P.Lumen release signing key from one secret seed.

The same seed always gives the same RSA key and the same certificate, so every
release is signed identically and updates install over the previous version.
The seed lives only in the GitHub secret SIGNING_SEED; nothing secret is stored
in the repository.

Usage: SIGNING_SEED=... python3 derive_keystore.py <out.p12>
Prints the keystore password on stdout (meant to be captured by the workflow).
"""
import datetime
import hashlib
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID


class Stream:
    """Deterministic byte stream (SHAKE-256 in counter mode)."""

    def __init__(self, seed: bytes):
        self.seed, self.counter = seed, 0

    def take(self, n: int) -> bytes:
        out = hashlib.shake_256(self.seed + self.counter.to_bytes(8, "big")).digest(n)
        self.counter += 1
        return out


def is_probable_prime(n: int, s: Stream, rounds: int = 48) -> bool:
    if n < 2:
        return False
    for p in (2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37):
        if n % p == 0:
            return n == p
    d, r = n - 1, 0
    while d % 2 == 0:
        d //= 2
        r += 1
    for _ in range(rounds):
        a = 2 + int.from_bytes(s.take(len(str(n))), "big") % (n - 3)
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(r - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def prime(bits: int, s: Stream, e: int) -> int:
    while True:
        c = int.from_bytes(s.take(bits // 8), "big") | (3 << (bits - 2)) | 1
        if c % e != 1 and is_probable_prime(c, s):
            return c


def main() -> None:
    seed = os.environ.get("SIGNING_SEED", "").encode()
    if len(seed) < 16:
        sys.exit("SIGNING_SEED missing or shorter than 16 characters")
    s = Stream(b"p.lumen/signing/v1\0" + seed)
    e = 65537
    while True:
        p, q = prime(1536, s, e), prime(1536, s, e)
        if p != q:
            break
    if p < q:
        p, q = q, p
    n, phi = p * q, (p - 1) * (q - 1)
    d = pow(e, -1, phi)
    key = rsa.RSAPrivateNumbers(
        p=p, q=q, d=d, dmp1=d % (p - 1), dmq1=d % (q - 1), iqmp=pow(q, -1, p),
        public_numbers=rsa.RSAPublicNumbers(e, n),
    ).private_key()

    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "P.Lumen"), x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Omar Tabbakha")])
    cert = (
        x509.CertificateBuilder()
        .subject_name(name).issuer_name(name)
        .public_key(key.public_key())
        .serial_number(1)
        .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
        .not_valid_after(datetime.datetime(2126, 1, 1, tzinfo=datetime.timezone.utc))
        .sign(key, hashes.SHA256(), rsa_padding=padding.PKCS1v15())
    )
    password = hashlib.sha256(b"p.lumen/keystore/v1\0" + seed).hexdigest()
    data = pkcs12.serialize_key_and_certificates(
        b"plumen", key, cert, None, serialization.BestAvailableEncryption(password.encode())
    )
    with open(sys.argv[1], "wb") as f:
        f.write(data)
    sys.stderr.write("certificate SHA-256: " + cert.fingerprint(hashes.SHA256()).hex() + "\n")
    print(password)


if __name__ == "__main__":
    main()
