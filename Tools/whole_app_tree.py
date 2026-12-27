"""The whole app (1.53.x: downloads, Premium) from the tree of TestFlight's version (1.55.x): see HANDOFF.md, section 2.

Usage: python3 Tools/whole_app_tree.py <worktree> <source commit> <version> <build>
The worktree is reset to the source commit, and what comes out is staged there, not committed.
"""
import re, subprocess, sys
tree, source, version, build = sys.argv[1:]
def git(*a, check=True): return subprocess.run(["git", "-C", tree, *a], check=check, capture_output=True, text=True).stdout
git("reset", "-q", "--hard", source)
git("cherry-pick", "-n", "3bbe006", check=False)
for path in git("diff", "--name-only", "--diff-filter=U").split():
    if path == "Seaglass/Services/WidgetPlayback.swift":
        # Away with the quick-play widget, whatever was written in it since.
        git("rm", "-qf", path)
        continue
    s = open(f"{tree}/{path}").read()
    if path.endswith(".strings"):
        s = re.sub(r"<<<<<<< [^\n]*\n(.*?)=======\n(.*?)>>>>>>> [^\n]*\n", r"\1\2", s, flags=re.S)
    elif path == "project.yml":
        # Only the version's lines differ: they are written below.
        s = re.sub(r"<<<<<<< [^\n]*\n.*?=======\n(.*?)>>>>>>> [^\n]*\n", r"\1", s, flags=re.S)
        assert "SEAGLASS_CONDITION" not in s
    elif path == "CHANGELOG.md":
        s = git("show", f"{source}:CHANGELOG.md")
    else:
        sys.exit(f"conflict in {path}")
    assert "<<<<<<<" not in s and ">>>>>>>" not in s
    open(f"{tree}/{path}", "w").write(s)
# What went away with the widget and CarPlay uses: the one-touch Radio, with its checks, and their texts.
git("checkout", source, "--", "Seaglass/Services/QuickPlay.swift", "Tools/LibraryCheck")
code = "".join(open(f"{tree}/{f}").read() for f in git("ls-files", "Seaglass", "Shared", "Widgets").split("\n") if f.endswith(".swift"))
for path in git("ls-files", "Seaglass/Resources").split("\n"):
    if not path.endswith("Localizable.strings"): continue
    s = open(f"{tree}/{path}").read()
    entry = re.compile(r'(?m)^"((?:[^"\\]|\\.)*)" = ')
    kept = set(entry.findall(s))
    back = [line for line in git("show", f"{source}:{path}").splitlines()
            if (m := entry.match(line)) and m[1] not in kept and f'"{m[1]}"' in code]
    if back: open(f"{tree}/{path}", "a").write("\n/* CarPlay */\n" + "\n".join(back) + "\n")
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
