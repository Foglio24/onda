#!/usr/bin/env python3
"""Generate the emulator's 213-second Opus fixture using test pulses and synthesized speech."""

from pathlib import Path
import subprocess
import sys


def main():
    out = Path(sys.argv[1])
    out.parent.mkdir(parents=True, exist_ok=True)
    beat = "mod(t,60/124)"
    bar = "mod(t,240/124)"
    pulses = (
        f"0.15*sin(2*PI*3800*t)*exp(-45*{beat})"
        f"+0.25*sin(2*PI*60*t)*exp(-18*{bar})"
    )
    phrase = "This voice was synthesized for the Seaglass test. The next part has generated pulses."
    subprocess.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-f", "lavfi", "-i", f"aevalsrc=exprs='{pulses}':s=48000:d=213",
            "-f", "lavfi", "-i", f"flite=text={phrase}:voice=slt",
            "-filter_complex", "[1:a]volume=0.65,adelay=43000:all=1[voice];[0:a][voice]amix=inputs=2:duration=first:normalize=0",
            "-c:a", "libopus", "-ac", "1", "-b:a", "48k", str(out),
        ],
        check=True,
    )


if __name__ == "__main__":
    main()
