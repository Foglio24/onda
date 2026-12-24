#!/usr/bin/env python3
"""Tests Tools/TestFlight/credentials.py with a key made for the occasion. Run from the repository root."""
import os
import pathlib
import subprocess
import sys
import tempfile

checks = 0


def expect(condition, message):
    global checks
    checks += 1
    if not condition:
        print(f"FAIL: {message}")
        sys.exit(1)


def run(folder, **changes):
    out = folder / "out.p8"
    out.unlink(missing_ok=True)
    environment = {"PATH": os.environ["PATH"], **GOOD, **changes}
    result = subprocess.run([sys.executable, "Tools/TestFlight/credentials.py", str(out)], env=environment,
                            capture_output=True, text=True)
    return result, out


def openssl(*arguments):
    return subprocess.run(["openssl", *arguments], check=True, capture_output=True, text=True).stdout


with tempfile.TemporaryDirectory() as name:
    folder = pathlib.Path(name)
    key = openssl("genpkey", "-algorithm", "EC", "-pkeyopt", "ec_paramgen_curve:P-256",
                  "-pkeyopt", "ec_param_enc:named_curve")
    (folder / "key.p8").write_text(key)
    public = openssl("pkey", "-in", str(folder / "key.p8"), "-pubout")
    GOOD = {"APPLE_TEAM_ID": "ABCDE12345", "APPSTORE_KEY_ID": "2X9R4HXF34", "APPSTORE_PRIVATE_KEY": key,
            "APPSTORE_ISSUER_ID": "57246542-96fe-1a63-e053-0824d011072a"}

    body = "".join(key.splitlines()[1:-1])
    for how, text in {"as downloaded": key, "with Windows line ends": key.replace("\n", "\r\n"),
                      "on one line": key.replace("\n", " "), "with written \\n": key.replace("\n", "\\n"),
                      "without its first and last line": body}.items():
        result, out = run(folder, APPSTORE_PRIVATE_KEY=text)
        expect(result.returncode == 0, f"a key {how} is accepted: {result.stdout}{result.stderr}")
        expect(openssl("pkey", "-in", str(out), "-pubout") == public, f"a key {how} is the same key")
        expect(out.stat().st_mode & 0o077 == 0, "only its owner can read the file")

    rsa = openssl("genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048")
    for secret, values in {"APPLE_TEAM_ID": ["", "Mario Rossi"], "APPSTORE_KEY_ID": ["", GOOD["APPSTORE_ISSUER_ID"]],
                           "APPSTORE_ISSUER_ID": ["", "2X9R4HXF34"],
                           "APPSTORE_PRIVATE_KEY": ["", "2X9R4HXF34", body[:-9], body[:-12], rsa]}.items():
        for value in values:
            result, out = run(folder, **{secret: value})
            expect(result.returncode == 1 and secret in result.stdout, f"{secret} = {value[:12]!r} is refused by name")
            expect(not out.exists(), "nothing is written when something is wrong")
            expect(not value or value not in result.stdout + result.stderr, "a secret is never printed")
print(f"All {checks} checks passed")
