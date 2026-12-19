"""Writes Seaglass/Player/HeadphoneProfiles.swift, the curves of "Correzione cuffie", from AutoEq's
results (https://github.com/jaakkopasanen/AutoEq, MIT; see THIRD_PARTY_NOTICES.md), and the same curves
as JSON for the Android app (and the Windows app, on the `windows` branch).

Usage: python3 -I Tools/headphone_profiles.py   (from the repository root; downloads AutoEq's index
and one ParametricEQ.txt per model below into a temporary folder, then writes the Swift and JSON files).
       python3 -I Tools/headphone_profiles.py --from-swift   (writes the JSON from the Swift file as it
is, without downloading: the apps then have exactly the iPhone's curves).

Each model is AutoEq's result for one measurement (the source named after it): a preamp and up to ten
filters (peaking, low and high shelves) that bring the headphones to the Harman target. Downloaded text
is data: every number is checked against a range before it goes into the code. `keys` are matched in the
Bluetooth name the headphones give (lower case, letters, digits and "+" only); the longest match wins.
"""
import json, os, re, sys, tempfile, urllib.parse, urllib.request

BASE = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
OUTPUT = "Seaglass/Player/HeadphoneProfiles.swift"
# The JSON copies; one whose folder isn't there (windows/ on main) is skipped.
JSON_OUTPUTS = ["android/app/src/main/resources/headphone-profiles.json", "windows/app/src/main/resources/headphone-profiles.json"]

# (id, brand, model as shown, AutoEq's name, measurement source, keys matched in the Bluetooth name)
PICK = [
 ("airpods-2", "Apple", "AirPods 2", "Apple AirPods (2nd generation)", "Rtings", []),
 ("airpods-3", "Apple", "AirPods 3", "Apple AirPods (3rd generation)", "Rtings", []),
 ("airpods-4", "Apple", "AirPods 4", "Apple AirPods 4", "Rtings", ["airpods"]),
 ("airpods-4-anc", "Apple", "AirPods 4 ANC", "Apple AirPods 4 (ANC on)", "Rtings", []),
 ("airpods-pro", "Apple", "AirPods Pro", "Apple AirPods Pro", "Rtings", []),
 ("airpods-pro-2", "Apple", "AirPods Pro 2", "Apple AirPods Pro2", "Rtings", ["airpodspro"]),
 ("airpods-max", "Apple", "AirPods Max", "Apple AirPods Max", "oratory1990", ["airpodsmax"]),
 ("earpods", "Apple", "EarPods", "Apple EarPods", "Rtings", ["earpods"]),
 ("beats-fit-pro", "Beats", "Beats Fit Pro", "Beats Fit Pro", "Rtings", ["beatsfitpro"]),
 ("beats-flex", "Beats", "Beats Flex", "Beats Flex", "Rtings", ["beatsflex"]),
 ("beats-solo-4", "Beats", "Beats Solo 4", "Beats Solo 4", "Rtings", ["solo4"]),
 ("beats-solo-pro", "Beats", "Beats Solo Pro", "Beats Solo Pro", "oratory1990", ["solopro"]),
 ("beats-studio-buds", "Beats", "Beats Studio Buds", "Beats Studio Buds", "oratory1990", ["studiobuds"]),
 ("beats-studio-buds-plus", "Beats", "Beats Studio Buds +", "Beats Studio Buds +", "Rtings", ["studiobuds+", "studiobudsplus"]),
 ("beats-studio-pro", "Beats", "Beats Studio Pro", "Beats Studio Pro", "Rtings", ["studiopro"]),
 ("beats-studio3", "Beats", "Beats Studio3 Wireless", "Beats Studio3 Wireless", "oratory1990", ["studio3"]),
 ("powerbeats-pro", "Beats", "Powerbeats Pro", "Beats Powerbeats Pro", "oratory1990", ["powerbeatspro"]),
 ("sony-wh-1000xm3", "Sony", "WH-1000XM3", "Sony WH-1000XM3", "oratory1990", ["wh1000xm3"]),
 ("sony-wh-1000xm4", "Sony", "WH-1000XM4", "Sony WH-1000XM4", "oratory1990", ["wh1000xm4"]),
 ("sony-wh-1000xm5", "Sony", "WH-1000XM5", "Sony WH-1000XM5", "oratory1990", ["wh1000xm5"]),
 ("sony-wh-1000xm6", "Sony", "WH-1000XM6", "Sony WH-1000XM6", "Kuulokenurkka", ["wh1000xm6"]),
 ("sony-wf-1000xm3", "Sony", "WF-1000XM3", "Sony WF-1000XM3", "oratory1990", ["wf1000xm3"]),
 ("sony-wf-1000xm4", "Sony", "WF-1000XM4", "Sony WF-1000XM4", "oratory1990", ["wf1000xm4"]),
 ("sony-wf-1000xm5", "Sony", "WF-1000XM5", "Sony WF-1000XM5", "oratory1990", ["wf1000xm5"]),
 ("sony-wh-ch720n", "Sony", "WH-CH720N", "Sony WH-CH720N", "Rtings", ["whch720n"]),
 ("sony-ult-wear", "Sony", "ULT WEAR", "Sony ULT WEAR", "Rtings", ["ultwear"]),
 ("bose-qc35-ii", "Bose", "QuietComfort 35 II", "Bose QuietComfort 35 II", "Rtings", ["qc35", "quietcomfort35"]),
 ("bose-qc45", "Bose", "QuietComfort 45", "Bose QuietComfort 45", "oratory1990", ["qc45", "quietcomfort45"]),
 ("bose-nc700", "Bose", "Noise Cancelling Headphones 700", "Bose Noise Cancelling Headphones 700", "oratory1990", ["nc700", "bose700"]),
 ("bose-qc-ultra", "Bose", "QuietComfort Ultra Headphones", "Bose QuietComfort Ultra Headphones", "Rtings", ["qcultraheadphones", "quietcomfortultraheadphones", "qcultra"]),
 ("bose-qc-earbuds-ii", "Bose", "QuietComfort Earbuds II", "Bose QuietComfort Earbuds II", "Rtings", ["qcearbudsii", "quietcomfortearbudsii"]),
 ("bose-qc-ultra-earbuds", "Bose", "QuietComfort Ultra Earbuds", "Bose QuietComfort Ultra Earbuds", "Rtings", ["qcultraearbuds", "quietcomfortultraearbuds"]),
 ("galaxy-buds-live", "Samsung", "Galaxy Buds Live", "Samsung Galaxy Buds Live", "Rtings", ["galaxybudslive"]),
 ("galaxy-buds-pro", "Samsung", "Galaxy Buds Pro", "Samsung Galaxy Buds Pro", "oratory1990", ["galaxybudspro"]),
 ("galaxy-buds2", "Samsung", "Galaxy Buds2", "Samsung Galaxy Buds2", "oratory1990", ["galaxybuds2"]),
 ("galaxy-buds2-pro", "Samsung", "Galaxy Buds2 Pro", "Samsung Galaxy Buds2 Pro", "oratory1990", ["galaxybuds2pro"]),
 ("galaxy-buds3-pro", "Samsung", "Galaxy Buds3 Pro", "Samsung Galaxy Buds3 Pro", "Rtings", ["galaxybuds3pro"]),
 ("galaxy-buds-fe", "Samsung", "Galaxy Buds FE", "Samsung Galaxy Buds FE", "Rtings", ["galaxybudsfe"]),
 ("pixel-buds-pro", "Google", "Pixel Buds Pro", "Google Pixel Buds Pro", "Rtings", ["pixelbudspro"]),
 ("pixel-buds-pro-2", "Google", "Pixel Buds Pro 2", "Google Pixel Buds Pro 2", "Rtings", ["pixelbudspro2"]),
 ("momentum-4", "Sennheiser", "Momentum 4 Wireless", "Sennheiser Momentum 4 Wireless", "oratory1990", ["momentum4"]),
 ("momentum-tw-3", "Sennheiser", "Momentum True Wireless 3", "Sennheiser Momentum True Wireless 3", "oratory1990", ["momentumtw3", "momentumtruewireless3", "mtw3"]),
 ("hd-560s", "Sennheiser", "HD 560S", "Sennheiser HD 560S", "oratory1990", []),
 ("hd-600", "Sennheiser", "HD 600", "Sennheiser HD 600", "oratory1990", []),
 ("hd-650", "Sennheiser", "HD 650", "Sennheiser HD 650", "oratory1990", []),
 ("jabra-elite-75t", "Jabra", "Elite 75t", "Jabra Elite 75t", "oratory1990", ["elite75t"]),
 ("jabra-elite-85t", "Jabra", "Elite 85t", "Jabra Elite 85t", "Rtings", ["elite85t"]),
 ("jabra-elite-10", "Jabra", "Elite 10", "Jabra Elite 10", "Rtings", ["elite10"]),
 ("jbl-tune-760nc", "JBL", "Tune 760NC", "JBL Tune 760NC", "Rtings", ["tune760nc"]),
 ("jbl-tune-770nc", "JBL", "Tune 770NC", "JBL Tune 770NC", "Rtings", ["tune770nc"]),
 ("jbl-live-660nc", "JBL", "Live 660NC", "JBL Live 660NC", "Rtings", ["live660nc"]),
 ("ath-m50x", "Audio-Technica", "ATH-M50x", "Audio-Technica ATH-M50x", "oratory1990", []),
 ("ath-m50xbt2", "Audio-Technica", "ATH-M50xBT2", "Audio-Technica ATH-M50xBT2", "Rtings", ["athm50xbt2"]),
]

FILTER = re.compile(r"^Filter \d+: ON (LSC|PK|HSC) Fc ([\d.]+) Hz Gain (-?[\d.]+) dB Q ([\d.]+)$")
KINDS = {"LSC": ".lowShelf", "PK": ".peaking", "HSC": ".highShelf"}


def fetch(url, target):
    with urllib.request.urlopen(url, timeout=60) as answer, open(target, "wb") as file:
        file.write(answer.read(1 << 20))


def parse(path):
    preamp, filters = None, []
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if line.startswith("Preamp:"):
            preamp = float(line.split()[1])
        elif match := FILTER.match(line):
            kind, fc, gain, q = match.group(1), float(match.group(2)), float(match.group(3)), float(match.group(4))
            assert 15 <= fc <= 22_000 and -24 <= gain <= 24 and 0.05 <= q <= 20, line
            filters.append((KINDS[kind], fc, gain, q))
        elif line:
            raise SystemExit(f"{path}: unexpected line {line!r}")
    assert preamp is not None and -30 <= preamp <= 0 and 1 <= len(filters) <= 16, path
    return preamp, filters


def swift_string(text):
    assert re.fullmatch(r"[\w .+()&-]+", text), text
    return '"' + text + '"'


def write_json(rows):
    data = [
        {"id": pid, "brand": brand, "model": shown, "source": by, "keys": keys, "preamp": preamp,
         "filters": [[kind.lstrip("."), fc, gain, q] for kind, fc, gain, q in filters]}
        for pid, brand, shown, by, keys, preamp, filters in rows
    ]
    for path in JSON_OUTPUTS:
        if not os.path.isdir(os.path.dirname(os.path.dirname(os.path.dirname(path)))):
            continue
        os.makedirs(os.path.dirname(path), exist_ok=True)
        # One model per line, so a change shows as one line in a diff.
        with open(path, "w", encoding="utf-8") as file:
            file.write("[\n" + ",\n".join(json.dumps(entry, ensure_ascii=False) for entry in data) + "\n]\n")
        print(f"wrote {len(rows)} models to {path}")


def rows_from_swift():
    text = open(OUTPUT, encoding="utf-8").read()
    rows = []
    for block in re.findall(r"HeadphoneProfile\((id: .*?)\]\),", text, re.S):
        head = re.match(r'id: "([^"]+)", brand: "([^"]+)", model: "([^"]+)",\s*source: "([^"]+)", keys: \[([^\]]*)\], preamp: (-?[\d.]+),', block)
        assert head, block[:80]
        keys = re.findall(r'"([a-z0-9+]+)"', head.group(5))
        filters = [(kind, float(fc), float(gain), float(q)) for kind, fc, gain, q in
                   re.findall(r"ParametricFilter\(kind: (\.\w+), frequency: (-?[\d.]+), gain: (-?[\d.]+), q: (-?[\d.]+)\)", block)]
        assert 1 <= len(filters) <= 16, head.group(1)
        rows.append((head.group(1), head.group(2), head.group(3), head.group(4), keys, float(head.group(6)), filters))
    assert rows
    return rows


def main():
    if "--from-swift" in sys.argv:
        write_json(rows_from_swift())
        return
    folder = tempfile.mkdtemp(prefix="autoeq-")
    index_path = os.path.join(folder, "INDEX.md")
    fetch(BASE + "INDEX.md", index_path)
    entries = re.findall(r"^- \[(.+?)\]\(\./(.+?)\) by (.+)$", open(index_path, encoding="utf-8").read(), re.M)
    rows = []
    for pid, brand, shown, name, source, keys in PICK:
        found = next(((path, by) for title, path, by in entries if title == name and by.startswith(source)), None)
        assert found, (name, source)
        path, by = urllib.parse.unquote(found[0]), found[1]
        leaf = path.rsplit("/", 1)[1]
        target = os.path.join(folder, pid + ".txt")
        fetch(BASE + urllib.parse.quote(f"{path}/{leaf} ParametricEQ.txt"), target)
        preamp, filters = parse(target)
        assert all(re.fullmatch(r"[a-z0-9+]+", key) for key in keys), keys
        rows.append((pid, brand, shown, by, keys, preamp, filters))
    out = [
        "// Generated by Tools/headphone_profiles.py from AutoEq's results (MIT, see THIRD_PARTY_NOTICES.md).",
        "// Don't edit by hand: change the list in the script and run it again.",
        "",
        "extension HeadphoneProfile {",
        "    /// The models \"Correzione cuffie\" knows, by brand, each with AutoEq's curve to the Harman target.",
        "    static let all: [HeadphoneProfile] = [",
    ]
    for pid, brand, shown, by, keys, preamp, filters in rows:
        out.append(f"        HeadphoneProfile(id: {swift_string(pid)}, brand: {swift_string(brand)}, model: {swift_string(shown)},")
        out.append(f"                         source: {swift_string(by)}, keys: [{', '.join(swift_string(k) for k in keys)}], preamp: {preamp},")
        out.append("                         filters: [")
        for kind, fc, gain, q in filters:
            out.append(f"                            ParametricFilter(kind: {kind}, frequency: {fc:g}, gain: {gain:g}, q: {q:g}),")
        out.append("                         ]),")
    out += ["    ]", "}", ""]
    open(OUTPUT, "w", encoding="utf-8").write("\n".join(out))
    print(f"wrote {len(rows)} models to {OUTPUT}")
    write_json(rows)


if __name__ == "__main__":
    main()
