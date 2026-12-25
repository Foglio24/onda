#!/usr/bin/env python3
"""Checks the App Store Connect key testflight.yml signs and uploads with, and writes it to a file.

  python3 Tools/TestFlight/credentials.py AuthKey.p8

Reads APPLE_TEAM_ID, APPSTORE_KEY_ID, APPSTORE_ISSUER_ID and APPSTORE_PRIVATE_KEY from the environment
(the repository's secrets of the same names). They are pasted by hand, often on a phone, so a key that
lost its line breaks or its first and last line is put back in order, and what's missing or in the
wrong place is said by name, never with its value: the logs are public.
"""
import base64
import binascii
import os
import re
import sys

FORMS = {
    "APPLE_TEAM_ID": (r"[A-Z0-9]{10}", "10 letters and digits (developer.apple.com/account, Membership details)"),
    "APPSTORE_KEY_ID": (r"[A-Z0-9]{8,14}", "about 10 letters and digits (App Store Connect, beside the key)"),
    "APPSTORE_ISSUER_ID": (r"[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", "five groups joined by dashes (App Store Connect, above the keys)"),
}
# The start of every PKCS #8 key on the P-256 curve, which App Store Connect's keys are: the version,
# then the algorithm (ecPublicKey) and the curve (prime256v1).
ALGORITHM = bytes.fromhex("301306072a8648ce3d020106082a8648ce3d030107")


def private_key(text):
    """The key as a PEM file, whatever became of its lines; None when it isn't one."""
    body = re.sub(r"-----[A-Z ]*-----", "", text.replace("\\n", "\n"))
    body = re.sub(r"\s+", "", body)
    try:
        der = base64.b64decode(body, validate=True)
    except (binascii.Error, ValueError):
        return None
    # A sequence as long as it says it is (a key cut short while copying isn't), of the right kind.
    if len(der) < 40 or der[:1] != b"\x30" or ALGORITHM not in der[:40]:
        return None
    if len(der) != (der[2] + 3 if der[1] == 0x81 else der[1] + 2):
        return None
    lines = [body[at:at + 64] for at in range(0, len(body), 64)]
    return "\n".join(["-----BEGIN PRIVATE KEY-----", *lines, "-----END PRIVATE KEY-----", ""])


def problems(environment):
    found = []
    for name, (form, hint) in FORMS.items():
        value = environment.get(name, "").strip()
        if not value:
            found.append(f"{name} is missing: {hint}")
        elif not re.fullmatch(form, value):
            found.append(f"{name} doesn't look right: it should be {hint}")
    key = environment.get("APPSTORE_PRIVATE_KEY", "")
    if not key.strip():
        found.append("APPSTORE_PRIVATE_KEY is missing: the whole text of the AuthKey_….p8 file")
    elif private_key(key) is None:
        found.append("APPSTORE_PRIVATE_KEY isn't a key: it should be the whole text of the AuthKey_….p8 file")
    return found


def main():
    found = problems(os.environ)
    for problem in found:
        print(f"::error::{problem}")
    if found:
        sys.exit(1)
    file = os.open(sys.argv[1], os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(file, "w") as out:
        out.write(private_key(os.environ["APPSTORE_PRIVATE_KEY"]))
    print("The App Store Connect key is in order.")


if __name__ == "__main__":
    main()
