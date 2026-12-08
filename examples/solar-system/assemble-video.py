#!/usr/bin/env python3
"""Assembles the SolarView film: the frames from SOLAR_VIEW_CINE into a GIF.

    python3 assemble-video.py /tmp/cine solarview.gif

The recording: SOLAR_VIEW_CINE=/tmp/cine ./run-view.sh — the app films itself
(9.5 s of the galaxy drift, then the dive into Sol's system at 1 year/s, 160
frames at ~8 fps via java.awt.Robot). This script downscales to 640x408 and
quantizes to one 256-color palette (PIL; no ffmpeg on this box).
"""
import glob
import os
import sys

from PIL import Image

src = sys.argv[1] if len(sys.argv) > 1 else "/tmp/cine"
dst = sys.argv[2] if len(sys.argv) > 2 else "solarview.gif"

files = sorted(glob.glob(os.path.join(src, "frame-*.png")))
if not files:
    print("no frames in", src)
    sys.exit(1)

frames = [Image.open(f).convert("RGB").resize((640, 408), Image.LANCZOS) for f in files]
pal = frames[0].quantize(colors=256, method=Image.MEDIANCUT)
pal.save(dst, save_all=True,
         append_images=[f.quantize(palette=pal, dither=Image.NONE) for f in frames[1:]],
         duration=125, loop=0, optimize=True)
print("written:", dst, os.path.getsize(dst) // 1024, "KB,", len(frames), "frames")
