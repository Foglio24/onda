# For a try: what a recording of the phone's sound holds, by looking for each song in it. Usage: listen.py songs-dir rec.wav...
import sys, wave
from concurrent.futures import ProcessPoolExecutor
import numpy as np
RATE, BLOCK, HOP = 8000, 2000, 800
def read(path):
    with wave.open(path) as w:
        assert w.getframerate() == RATE and w.getnchannels() == 1, path
        return np.frombuffer(w.readframes(w.getnframes()), '<i2').astype(np.float32) / 32768
def band(x):
    X = np.fft.rfft(x); f = np.fft.rfftfreq(len(x), 1 / RATE); X[(f < 400) | (f > 3500)] = 0
    return np.fft.irfft(X, len(x)).astype(np.float32)
folder = sys.argv[1]
SIZE = 1 << 20
songs, spectra, energy = [], [], []
for n in range(1, 5):
    s = band(read(f'{folder}/mixtrysong{n}.8k.wav')); songs.append(s)
    spectra.append(np.fft.rfft(s, SIZE))
    c = np.concatenate([[0], np.cumsum(s.astype(np.float64) ** 2)])
    energy.append(np.sqrt(np.maximum(c[BLOCK:] - c[:-BLOCK], 1e-9)))
def look(args):
    at, block = args
    e = float(np.sqrt((block ** 2).sum()))
    if e / np.sqrt(BLOCK) < 0.002: return at, None, []
    B = np.conj(np.fft.rfft(block, SIZE)); found = []
    for n, S in enumerate(spectra):
        c = np.fft.irfft(S * B, SIZE)[:len(energy[n])] / energy[n] / e
        k = int(np.argmax(c))
        if c[k] > 0.2: found.append((n + 1, k / RATE, round(float(c[k]), 2)))
    return at, e, found
def report(path):
    rec = band(read(path))
    with ProcessPoolExecutor(4) as pool:
        got = list(pool.map(look, ((i / RATE, rec[i:i + BLOCK]) for i in range(0, len(rec) - BLOCK, HOP)), chunksize=16))
    heard = [g for g in got if g[2]]
    if not heard: return print('  nothing heard')
    first, last = heard[0][0], heard[-1][0]
    quiet = longest = 0.0
    for at, e, f in got:
        if first <= at <= last:
            quiet = quiet + HOP / RATE if e is None else 0.0; longest = max(longest, quiet)
    print(f'  heard {first:.1f}–{last:.1f} s, longest silence {longest:.1f} s')
    for n in range(1, 5):
        runs = []
        for at, _, f in heard:
            for song, pos, c in f:
                if song != n: continue
                off = pos - at
                # (The two songs' tempos are the same, so where a song is goes with the time.)
                if runs and abs(runs[-1]['off'] - off) < 0.004 and at - runs[-1]['end'] < 0.6: runs[-1].update(end=at, to=pos, off=off, n=runs[-1]['n'] + 1)
                elif runs and abs(runs[-1]['off'] - off) < 0.03 and at - runs[-1]['end'] < 0.25: runs[-1].update(end=at, to=pos, slid=runs[-1]['slid'] + off - runs[-1]['off'], off=off, n=runs[-1]['n'] + 1)
                else: runs.append(dict(at=at, end=at, frm=pos, to=pos, off=off, slid=0.0, n=1))
        runs = [r for r in runs if r['n'] >= 2]
        for i, r in enumerate(runs):
            jump = f"  JUMP {1000 * (r['off'] - runs[i - 1]['off']):+.0f} ms" if i else ''
            print(f"  song {n}: {r['at']:6.1f}–{r['end']:6.1f} s plays {r['frm']:5.2f}→{r['to']:5.2f} (slid {1000 * r['slid']:+.0f} ms){jump}")
if __name__ == '__main__':
    for path in sys.argv[2:]:
        print(path); report(path)
