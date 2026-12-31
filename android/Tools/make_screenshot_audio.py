#!/usr/bin/env python3
"""Generate the emulator's 213-second Opus fixture using test pulses and synthesized speech."""

import argparse
from pathlib import Path
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("out", type=Path)
    parser.add_argument("--bpm", type=int, default=124)
    parser.add_argument("--marker", type=int, default=3800)
    args = parser.parse_args()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    beat = f"mod(t,60/{args.bpm})"
    bar = f"mod(t,240/{args.bpm})"
    pulses = (
        f"0.15*sin(2*PI*{args.marker}*t)*exp(-45*{beat})"
        f"+0.25*sin(2*PI*60*t)*exp(-18*{bar})"
    )
    phrase = "This voice was synthesized for the Seaglass test. The next part has generated pulses."
    subprocess.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-f", "lavfi", "-i", f"aevalsrc=exprs='{pulses}':s=48000:d=213",
            "-f", "lavfi", "-i", f"flite=text={phrase}:voice=slt",
            "-filter_complex", "[1:a]volume=0.65,adelay=43000:all=1[voice];[0:a][voice]amix=inputs=2:duration=first:normalize=0",
            "-c:a", "libopus", "-ac", "1", "-b:a", "48k", str(args.out),
        ],
        check=True,
    )


if __name__ == "__main__":
    main()
