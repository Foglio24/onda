# For a try: four songs of a minute, each its own noise over a 120 BPM kick, so that a recording says which one plays and where.
import sys, wave
import numpy as np
RATE = 48000
out = sys.argv[1]
for n in range(1, 5):
    rng = np.random.default_rng(n)
    size = 60 * RATE
    noise = np.fft.rfft(rng.standard_normal(size))
    f = np.fft.rfftfreq(size, 1 / RATE)
    noise[(f < 400) | (f > 3500)] = 0
    song = np.fft.irfft(noise, size)
    song *= 0.10 / song.std()
    beat = int(0.5 * RATE)
    t = np.arange(int(0.25 * RATE)) / RATE
    kick = np.sin(2 * np.pi * (50 * t + 60 * (1 - np.exp(-t * 30)) / 30)) * np.exp(-t * 14) * 0.6
    for k, at in enumerate(range(0, size - len(kick), beat)):
        song[at:at + len(kick)] += kick * (1.0 if k % 4 == 0 else 0.7)
    pcm = (np.clip(song, -1, 1) * 32000).astype('<i2')
    with wave.open(f'{out}/mixtrysong{n}.wav', 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(RATE)
        w.writeframes(np.repeat(pcm, 2).tobytes())
