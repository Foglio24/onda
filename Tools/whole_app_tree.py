"""The whole app (1.53.x: downloads, Premium) from the tree of TestFlight's version (1.55.x): see HANDOFF.md, section 2.

Usage: python3 Tools/whole_app_tree.py <worktree> <source commit> <version> <build>
The worktree is reset to the source commit, and what comes out is staged there, not committed.
"""
import os, re, subprocess, sys
tree, source, version, build = sys.argv[1:]
def git(*a, check=True): return subprocess.run(["git", "-C", tree, *a], check=check, capture_output=True, text=True).stdout
# The last whole app (1.53.10) and the commit that went back from it to TestFlight's version. After each release of the whole
# app, put its two commits here: the nearer they are, the less there is to settle below.
WHOLE, BACK = "732b47d", "6bf1fb3"
git("reset", "-q", "--hard", source)
git("revert", "-n", BACK, check=False)
CONFLICT = re.compile(r"<<<<<<< [^\n]*\n(.*?)=======\n(.*?)>>>>>>> [^\n]*\n", re.S)
for path in git("diff", "--name-only", "--diff-filter=U").split():
    s = open(f"{tree}/{path}").read()
    if path.endswith(".strings"):
        s = CONFLICT.sub(r"\1\2", s)
    elif path == "project.yml":
        # Only the version's lines differ: they are written below.
        s = CONFLICT.sub(r"\2", s)
        assert "SEAGLASS_CONDITION" not in s
    elif path == "CHANGELOG.md":
        s = git("show", f"{source}:CHANGELOG.md")
    elif path == "Seaglass/Services/DownloadManager.swift":
        # The source's, with what TestFlight's version leaves out and without what it has in its place.
        s = git("show", f"{source}:{path}")
        s, n = re.subn(r"    #if TESTFLIGHT\n.*?    #else\n(.*)    #endif\n", r"\1", s, flags=re.S)
        assert n == 1 and "#if" not in s, path
    elif path == "Seaglass/Views/SettingsView.swift":
        s = CONFLICT.sub(r"\1", s)
    else:
        sys.exit(f"conflict in {path}")
    assert "<<<<<<<" not in s and ">>>>>>>" not in s
    open(f"{tree}/{path}", "w").write(s)
# This version always downloads: the code written since asks, and has one answer.
p = f"{tree}/Seaglass/Services/Distribution.swift"; s = open(p).read()
assert "allowsDownloads" not in s and s.endswith("}\n")
open(p, "w").write(s[:-2] + "\n    /// Whether songs can be downloaded: always, but in TestFlight's version, whose tree is another.\n    var allowsDownloads: Bool { true }\n}\n")
for path in git("ls-files", "Seaglass").split("\n"):
    if not path.endswith(".swift") or not os.path.exists(f"{tree}/{path}"): continue
    s = before = open(f"{tree}/{path}").read()
    s = re.sub(r"library\.showsDownloads\s*\? (.*) : nil", r"\1", s)
    if s != before: open(f"{tree}/{path}", "w").write(s)
code = "".join(open(f"{tree}/{f}").read() for f in git("ls-files", "Seaglass", "Shared", "Widgets").split("\n") if f.endswith(".swift") and os.path.exists(f"{tree}/{f}"))
entry = re.compile(r'(?m)^"((?:[^"\\]|\\.)*)" = ')
for path in git("ls-files", "Seaglass/Resources").split("\n"):
    if not path.endswith("Localizable.strings"): continue
    s = open(f"{tree}/{path}").read()
    away = set(entry.findall(git("show", f"{BACK}:{path}"))) - set(entry.findall(git("show", f"{WHOLE}:{path}")))
    # Those only 1.54 has, which a conflict kept, go; those CarPlay uses come back.
    s = "".join(line for line in s.splitlines(True) if not (m := entry.match(line)) or m[1] not in away or f'"{m[1]}"' in code)
    kept = set(entry.findall(s))
    back = [line for line in git("show", f"{source}:{path}").splitlines()
            if (m := entry.match(line)) and m[1] in away and m[1] not in kept and f'"{m[1]}"' in code]
    open(f"{tree}/{path}", "w").write(s + "".join(line + "\n" for line in back))
# Android reads the same files: a text of its own that went away with 1.54 goes into its folder.
kotlin = "".join(open(f"{tree}/{f}").read() for f in git("ls-files", "android/app/src/main/java").split("\n") if f.endswith(".kt"))
for path in git("ls-files", "Seaglass/Resources").split("\n"):
    if not path.endswith("Localizable.strings") or "/it.lproj/" in path: continue
    own = f"{tree}/android/app/src/main/assets/l10n-android/{path.split('/')[-2].removesuffix('.lproj')}.strings"
    has = set(entry.findall(open(f"{tree}/{path}").read())) | set(entry.findall(open(own).read()))
    moved = [line for line in git("show", f"{source}:{path}").splitlines()
             if (m := entry.match(line)) and m[1] not in has and f'"{m[1]}"' in kotlin]
    if moved: open(own, "a").write("".join(line + "\n" for line in moved))
s = git("show", f"{source}:CHANGELOG.md")
head, *entries = re.split(r"(?m)^(?=## )", s)
entries = [e for e in entries if not re.match(r"## 1\.5[45]\.", e)]
assert entries[0].startswith(f"## {version} ")
open(f"{tree}/CHANGELOG.md", "w").write(head + "".join(entries))
p = f"{tree}/project.yml"; s = open(p).read()
s, a = re.subn(r'MARKETING_VERSION: "[\d.]+"', f'MARKETING_VERSION: "{version}"', s)
s, b = re.subn(r'CURRENT_PROJECT_VERSION: "\d+"', f'CURRENT_PROJECT_VERSION: "{build}"', s)
assert a == b == 1, (a, b)
open(p, "w").write(s)
git("add", "-A")
print(git("diff", "--cached", "--stat", source).splitlines()[-1])
