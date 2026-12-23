"""Checks the download counter (Tools/count_downloads.py): the badge's total and the history by day
that the developer's dashboard reads. Run with bash Tools/DownloadCountCheck/run.sh."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import count_downloads as counter  # noqa: E402

failures = 0


def check(condition, label, detail=None):
    global failures
    if not condition:
        failures += 1
        print(f"✗ {label}: {detail}")


def release(tag, day, draft=False, **assets):
    names = {"ipa": "Seaglass.ipa", "mac": "Seaglass-mac.zip", "apk": "Seaglass-1.apk", "apk32": "Seaglass-1-32bit.apk",
             "exe": "Seaglass-Setup.exe", "symbols": "Seaglass.dSYM.zip"}
    return {"tag_name": tag, "draft": draft, "published_at": f"{day}T10:00:00Z" if day else None,
            "assets": [{"name": names[key], "download_count": count} for key, count in assets.items()]}


pages = [[release("v2.0.0", "2026-12-23", ipa=6, mac=4, symbols=50), release("v3.0.0", None, draft=True, ipa=99)],
         [release("android-v0.2.0", "2026-12-22", apk=5, apk32=1), release("windows-v1.0.0", "2026-12-24", exe=3),
          release("v1.0.0", "2026-12-01", ipa=10)]]
archived = counter.ARCHIVED_DOWNLOADS

check(counter.badge(pages)["message"] == str(29 + archived), "the badge's total", counter.badge(pages))
start = {"days": [{"day": "2026-12-22", "total": 100}]}
first = counter.history(pages, start, "2026-12-23")
check(first["days"] == [{"day": "2026-12-22", "total": 100},
                        {"day": "2026-12-23", "total": 29 + archived, "platforms": {"iphone": 16, "mac": 4, "android": 6, "windows": 3}}],
      "a new day, by platform", first["days"])
check([(row["platform"], row["version"], row["day"], row["downloads"]) for row in first["releases"]] ==
      [("windows", "1.0.0", "2026-12-24", 3), ("iphone", "2.0.0", "2026-12-23", 6), ("mac", "2.0.0", "2026-12-23", 4),
       ("android", "0.2.0", "2026-12-22", 6), ("iphone", "1.0.0", "2026-12-01", 10)], "the releases, newest first", first["releases"])
pages[1][1]["assets"][0]["download_count"] = 7
again = counter.history(pages, first, "2026-12-23")
check(len(again["days"]) == 2 and again["days"][1]["platforms"]["windows"] == 7, "the same day again replaces its count", again["days"])
check(counter.history(pages, None, "2026-12-23")["days"][0]["total"] == 33 + archived, "without a history", None)
many = counter.history(pages, {"days": [{"day": f"{2000 + n // 300}-{n % 300:03}", "total": n} for n in range(2000)]}, "2026-12-23")
check(len(many["days"]) == counter.HISTORY_DAYS and many["days"][-1]["day"] == "2026-12-23", "the history has a limit", len(many["days"]))
check(all(row["day"] < after["day"] and row["total"] <= after["total"] for row, after in zip(counter.start()["days"], counter.start()["days"][1:])),
      "the days counted before the history began", None)
print(f"{failures} failed" if failures else "Download counter: all checks passed")
sys.exit(1 if failures else 0)
