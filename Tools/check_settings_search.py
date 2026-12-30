#!/usr/bin/env python3
"""Checks "Cerca nelle impostazioni" (Settings) against the settings themselves, on the iPhone and on Android: every switch, choice
and row of a page is in the search's list, and every title in the list is still on a page. (Windows has a test of its own.)"""
import re
import sys

ROOT = __file__.rsplit("/Tools/", 1)[0] if "/Tools/" in __file__ else "."
problems = []


def read(path):
    with open(f"{ROOT}/{path}", encoding="utf-8") as file:
        return file.read()


def part(text, start, end):
    begin = text.index(start)
    return text[begin:text.index(end, begin + len(start))]


# How the songs follow one another: the titles are the options' own (SongTransition), not a row's.
OPTIONS = {"AutoMix", "Dissolvenza incrociata"}


def compare(name, listed, shown, everything, left_out):
    for title in sorted(shown - listed - left_out):
        problems.append(f"{name}: «{title}» isn't in the search's list")
    for title in sorted(listed - OPTIONS):
        if f'"{title}"' not in everything:
            problems.append(f"{name}: «{title}» is in the search's list but not in the settings")


# iPhone, iPad and Mac.
source = read("Seaglass/Views/SettingsView.swift")
places = part(source, "private enum SettingsPlace", "\n}\n")
rest = source.replace(places, "")
listed = set(re.findall(r'String\(localized: "([^"]+)"\)|"(Wi-Fi)"', places))
listed = {a or b for a, b in listed}
pages = part(rest, "// MARK: Audio", "private struct DiagnosticsSettingsView")
shown = set(re.findall(r'(?:Label|Toggle|Picker|LabeledContent)\("([^"\\]+)"', pages))
compare("iPhone", listed, shown, rest, {
    # Not settings: what is connected, an account's state, a slider's own name.
    "Auto collegata", "Dispositivo collegato", "È un'auto", "Cuffie collegate", "Ampiezza", "Account", "Scrobble in attesa", "Ascolti in attesa",
    "Mix Lab", "Il tuo nome",
})

# Android.
source = read("android/app/src/main/java/com/onda/seaglass/ui/SettingsScreen.kt")
places = part(source, "private fun settingsPlaces()", "\n)\n")
rest = source.replace(places, "")
listed = set(re.findall(r'tr\("([^"]+)"\)', places))
pages = rest[rest.index("private fun AudioSettings()"):]
shown = set(re.findall(r'(?:ToggleRow|ValueRow)\(tr\("([^"%]+)"\)', pages))
compare("Android", listed, shown, rest, {
    "Auto collegata", "Dispositivo collegato", "È un'auto", "Cuffie collegate", "Account", "Scrobble in attesa", "Ascolti in attesa",
    # Actions within a page that is already in the list.
    "Apri gli effetti del telefono", "Ultimo passaggio AutoMix", "Elimina tutti i download", "Apri su GitHub", "Consenti l'installazione degli aggiornamenti",
    "Salva chiavi", "Crea una API key su last.fm", "Disconnetti", "Connetti account Last.fm", "Modifica chiavi API", "Nessun artista nascosto",
    "Connetti", "Apri la pagina con il tuo token",
})

if problems:
    print("\n".join(problems))
    sys.exit(1)
print("Every setting can be searched")
