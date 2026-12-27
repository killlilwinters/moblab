"""Rebuild Moblab's two original sample rigs, including their small painted atlases."""
import json
import math
from pathlib import Path
import struct
import zlib

BASE = Path(__file__).parent / "assets/lanterns"
W = H = 128


def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))


def png(path, pixels):
    data = b"".join(b"\0" + b"".join(row) for row in pixels)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)) +
                     chunk(b"IDAT", zlib.compress(data, 9)) + chunk(b"IEND", b""))


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8", newline="\n")


class Rig:
    def __init__(self, name):
        self.name = name
        self.bones = []
        self.x = self.y = self.row = 0
        self.pixels = [[bytes(4)] * W for _ in range(H)]
        self.glow = [[bytes(4)] * W for _ in range(H)]

    def bone(self, name, pivot, parent="root", rotation=None):
        self.current = {"name": name, "pivot": pivot, "cubes": []}
        if parent:
            self.current["parent"] = parent
        if rotation:
            self.current["rotation"] = rotation
        self.bones.append(self.current)

    def cube(self, origin, size, color, face=None, lights="", glowing=False):
        w, h, d = size
        if self.x + 2*w + 2*d > W:
            self.x, self.y, self.row = 0, self.y + self.row, 0
        x, y = self.x, self.y
        self.x += 2*w + 2*d + 1
        self.row = max(self.row, h+d+1)
        self.current["cubes"].append({"origin": origin, "size": size, "uv": [x, y]})
        for v in range(d+h):
            for u in range(2*w+2*d):
                if v < d and not d <= u < d+2*w:
                    continue
                symbol = face[v-d][u-d] if face and v >= d and d <= u < d+w else "."
                rgb = bytes.fromhex(palette.get(symbol, color))
                noise = ((u*17 + v*7 + u*v*23) % 13) - 6
                shade = 5 if v < d else -8 if v == d+h-1 else 0
                pixel = bytes(max(0, min(255, c+noise+shade)) for c in rgb) + b"\xff"
                self.pixels[y+v][x+u] = pixel
                if symbol in lights or glowing:
                    self.glow[y+v][x+u] = pixel

    def save(self, animations):
        desc = dict(identifier="geometry." + self.name, texture_width=W, texture_height=H)
        write(BASE / f"geckolib/models/entity/{self.name}.geo.json",
              {"format_version": "1.12.0", "minecraft:geometry": [dict(description=desc, bones=self.bones)]})
        write(BASE / f"geckolib/animations/entity/{self.name}.animation.json",
              {"format_version": "1.8.0", "animations": animations})
        png(BASE / f"textures/entity/{self.name}.png", self.pixels)
        if any(any(p[3] for p in row) for row in self.glow):
            png(BASE / f"textures/entity/{self.name}_glowmask.png", self.glow)


def wave(axis, amplitude, length=2):
    return {str(i * length / 4): {"vector": [amplitude * round(math.sin(i*math.pi/2)) if j == axis else 0
                                                for j in range(3)], "easing": "easeInOutSine"} for i in range(5)}


def open_close(axis, amount):
    return {str(i / 4): {"vector": [amount * k if axis == j else 0 for j in range(3)], "easing": "easeInOutSine"}
            for i, k in enumerate([0, 1, 2, 1, 0])}


palette = {"*": "ffda81", "+": "fff4cc", "@": "282736", "-": "b66857", "o": "c7edca", "x": "497c75",
           "~": "95a3b6", "s": "3c485f", "r": "eb9783", "f": "f8c477"}

# Sprig, a bell beetle with two hinged shell halves and a luminous tail.
s = Rig("sprig")
s.bone("root", [0, 0, 0], None)
s.bone("body", [0, 5, 0])
s.cube([-5, 3, -4], [10, 6, 10], "365660")
s.cube([-3, 4, 5.6], [6, 4, 3], "ffc96b", glowing=True)
s.bone("head", [0, 7, -3], "body")
s.cube([-5, 4, -8], [10, 7, 5], "48867e",
       ["..oooooo..", ".o......o.", "x.@@..@@.x", "x.+@..@+.x", "x.@@..@@.x", ".**.oo.**.", "..oooooo.."], "*+")
s.current["cubes"][-1]["inflate"] = 0.06
s.cube([-1, 4.9, -9], [2, 1, 1], "ffe39a")
for sign, side in [(-1, "r"), (1, "l")]:
    s.bone("wing_" + side, [0, 10.9, -3], "body", [0, 0, sign * 8])
    s.cube([0.5 if sign > 0 else -5.5, 8, -3], [5, 3, 10], "74c4a6")
    s.cube([4.9 if sign > 0 else -5.9, 8.3, -2], [1, 2, 8], "df9959")
    s.bone("antenna_" + side, [3*sign, 10, -6], "head", [12, 0, sign*23])
    s.cube([sign*3-.5, 10, -6.5], [1, 4, 1], "344052")
    s.cube([sign*3-1, 13, -7], [2, 2, 2], "ffd273", glowing=True)
    for z, part in [(-2, "f"), (4, "h")]:
        s.bone("leg_" + part + side, [sign*3.8, 4, z], "body")
        s.cube([sign*3.8-1, 0, z-1], [2, 4, 2], "644052")
        s.cube([sign*3.8-1, 0, z-2], [2, 1, 1], "c78154")
s.save({"misc.idle": dict(loop=True, animation_length=2, bones={"head": {"rotation": wave(0, 6)},
        "antenna_l": {"rotation": wave(2, 12)}, "antenna_r": {"rotation": wave(2, -12)}}),
        "move.flutter": dict(loop=True, animation_length=1, bones={"root": {"position": open_close(1, 2)},
        "wing_l": {"rotation": open_close(2, -36)}, "wing_r": {"rotation": open_close(2, 36)}}),
        "move.walk": dict(loop=True, animation_length=.6, bones={"leg_"+leg: {"rotation": wave(0, n, .6)}
            for leg, n in zip(["fl","fr","hl","hr"], [32,-32,-32,32])})})

# Puff, a snow hare with a russet scarf.
p = Rig("puff")
p.bone("root", [0, 0, 0], None)
p.bone("body", [0, 4, 0])
p.cube([-3, 2, -3], [6, 7, 7], "becbd5", ["~~~~~~", "..++..", ".++++.", ".++++.", ".++++.", "..++..", "~~~~~~"])
p.cube([-2, 3, 3.6], [4, 4, 3], "f0e6d2")
p.cube([-4, 7, -4], [8, 2, 8], "c45247", ["--ff--ff", ".r..rr.."])
p.current["cubes"][-1]["inflate"] = 0.06
p.cube([1, 4, -4.5], [2, 4, 1], "dc6553")
p.bone("head", [0, 9, -1], "body")
p.cube([-4, 8.6, -5], [8, 6, 7], "e3e2d7", [".~~..~~.", "..~..~..", ".s....s.", ".@.rr.@.", "rr.++.rr", "..++++.."])
p.cube([-1, 9.8, -5.8], [2, 1, 1], "d57976")
for sign, side in [(-1, "r"), (1, "l")]:
    p.bone("ear_"+side, [2.5*sign, 14, -1], "head", [-9, 0, sign*12])
    p.cube([2.5*sign-1.5, 14, -2], [3, 6, 2], "ccd4d8", [".~.", ".r.", ".r.", ".r.", ".r.", "..."])
    p.bone("leg_"+side, [2*sign, 3, 0])
    p.cube([2*sign-1.5, 0, -3.5], [3, 3, 5], "a1b5c2")
    p.bone("arm_"+side, [3*sign, 7, 0], "body")
    p.cube([4*sign-1, 3, -2], [2, 4, 3], "e1ded4")
p.save({"misc.idle": dict(loop=True, animation_length=2, bones={"head": {"rotation": [0, "8 * math.sin(query.anim_time * 180)", 0]}}),
        "misc.listen": dict(loop=True, animation_length=2, bones={"ear_r": {"rotation": wave(2, 35)},
                             "ear_l": {"rotation": wave(0, 38)}, "head": {"rotation": wave(2, 12)}})})
