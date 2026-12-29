"""Makes Bellum's sounds: what hands do with a gun from recordings (tools/recordings), all else from nothing. Needs numpy and ffmpeg with libvorbis. Run in the bellum folder: python3 tools/sounds.py"""
import json, os, subprocess
import numpy as np
RATE, ASSETS = 44100, "src/main/resources/assets/bellum"
OUT = ASSETS + "/sounds"

def band(x, low=None, high=None, soft=0.25):
    """Keeps the frequencies between two, with soft edges."""
    f = np.fft.rfftfreq(len(x), 1 / RATE); s = np.fft.rfft(x); g = np.ones(len(f))
    if low: g *= 1 / (1 + (low / np.maximum(f, 1)) ** (1 / soft))
    if high: g *= 1 / (1 + (f / high) ** (1 / soft))
    return np.fft.irfft(s * g, len(x))
def seconds(n): return np.arange(int(n * RATE)) / RATE
def decay(t, attack, fall): return np.minimum(1, t / attack) * np.exp(-t / fall)
def white(r, t): return r.uniform(-1, 1, len(t))
def add(to, x, at, loud=1.0):
    i = int(at * RATE); n = min(len(x), len(to) - i)
    if n > 0: to[i:i + n] += x[:n] * loud

def shot(seed):
    """A 9 mm close by: a crack, the blast, a thump in the chest, and the place answering."""
    r = np.random.default_rng(seed); t = seconds(1.5)
    crack = band(white(r, t), 1800, 11000) * decay(t, 0.0003, 0.011) * 1.5
    blast = band(white(r, t), 180, 3400) * decay(t, 0.0008, 0.042) * 3.0
    body = band(white(r, t), 60, 420) * decay(t, 0.002, 0.085) * 5.0
    pitch = 62 + 95 * np.exp(-t / 0.022) + r.uniform(-4, 4)
    thump = np.sin(2 * np.pi * np.cumsum(pitch) / RATE) * decay(t, 0.001, 0.07) * 1.35
    x = np.tanh((crack + blast + body + thump) * 1.8)
    tail = band(white(r, t), 120, 1500) * np.exp(-t / 0.28) * np.minimum(1, t / 0.03) * 0.42
    for at, loud in ((0.061, 0.20), (0.107, 0.15), (0.172, 0.10), (0.263, 0.07)):
        add(x, band(x[:int(0.25 * RATE)], 150, 2400), at + r.uniform(-0.008, 0.008), loud)
    return x + tail * (1 - t / 1.5)

def far(seed):
    """The same from a distance: no crack, a dull roll."""
    r = np.random.default_rng(seed); t = seconds(2.4)
    x = band(white(r, t), 70, 700) * decay(t, 0.004, 0.10) * 3 + np.sin(2 * np.pi * np.cumsum(58 + 40 * np.exp(-t / 0.04)) / RATE) * decay(t, 0.004, 0.11)
    roll = band(white(r, t), 60, 420) * np.exp(-t / 0.62) * np.minimum(1, t / 0.09) * (1 + 0.5 * np.sin(t * 17 + r.uniform(0, 6))) * 1.3
    return (x + roll) * np.minimum(1, (2.4 - t) / 0.3)

def click(r, pitches, length, bright=6000, body=0.6):
    """Steel on steel: a tick, and some short tones that do not fit together."""
    t = seconds(length)
    x = band(white(r, t), 900, bright) * decay(t, 0.0003, length * 0.07) * 1.2
    for p in pitches:
        x += body * np.sin(2 * np.pi * p * (1 + r.uniform(-.01, .01)) * t + r.uniform(0, 6)) * decay(t, 0.0004, length * r.uniform(0.06, 0.13))
    return x + band(white(r, t), 120, 700) * decay(t, 0.001, length * 0.09) * 1.6
def scrape(r, length, low, high):
    t = seconds(length)
    return band(white(r, t), low, high) * np.sin(np.pi * np.minimum(1, t / length)) ** 0.7 * (0.75 + 0.25 * np.sin(t * 900))

def parts(seed, length, *events):
    r = np.random.default_rng(seed); x = np.zeros(int(length * RATE))
    for at, loud, make in events: add(x, make(r), at, loud)
    return x
heavy = lambda r: click(r, (920, 1730, 2610), 0.16)
light = lambda r: click(r, (2300, 3900, 5200), 0.07, 9000, 0.35)
thud = lambda r: click(r, (310, 640, 1240), 0.14, 3000)

def recorded(name, start, end, low=None):
    """A piece of a recording, as loud as 1 at most, without clicks at its ends."""
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", f"tools/recordings/{name}.flac", "-f", "f32le", "-ac", "1", "-ar", str(RATE), "-"], capture_output=True, check=True).stdout
    x = np.frombuffer(raw, "<f4").astype(float)[int(start * RATE):int(end * RATE)]
    if low: x = band(x, low)
    x[:44] *= np.linspace(0, 1, 44); n = min(len(x) // 3, 2200); x[-n:] *= np.linspace(1, 0, n) ** 2
    return x / np.max(np.abs(x))
def mix(length, *pieces):
    x = np.zeros(int(length * RATE))
    for at, loud, piece in pieces: add(x, piece, at, loud)
    return x

def crackle(seed, length, low, high, grains, fall):
    """Something breaks: many small grains, dense at first."""
    r = np.random.default_rng(seed); t = seconds(length)
    x = band(white(r, t), low, high) * decay(t, 0.0005, fall * 0.4) * 1.6
    for _ in range(grains):
        g = seconds(0.02)
        add(x, band(white(r, g), low, high) * decay(g, 0.0003, r.uniform(0.001, 0.006)), min(length - .03, r.exponential(fall)), r.uniform(0.1, 0.8))
    return x
def whizz(seed):
    r = np.random.default_rng(seed); t = seconds(0.32)
    snap = band(white(r, t), 2200, 12000) * decay(t, 0.0002, 0.006) * 2.4
    hiss = np.zeros(len(t)); n = white(r, t)
    for i, c in enumerate(np.linspace(6200, 1500, 8)):
        hiss += band(n, c * 0.8, c * 1.2) * np.exp(-((t - 0.02 - i * 0.022) / 0.024) ** 2)
    return snap + hiss * 0.9
def whine(seed):
    """A bullet flies on, tumbling."""
    r = np.random.default_rng(seed); t = seconds(0.75)
    f = r.uniform(2700, 3500) * np.exp(-t * 1.25) * (1 + 0.012 * np.sin(2 * np.pi * r.uniform(28, 40) * t))
    x = (np.sin(2 * np.pi * np.cumsum(f) / RATE) + 0.4 * np.sin(4 * np.pi * np.cumsum(f) / RATE)) * decay(t, 0.012, 0.2) * (0.7 + 0.3 * np.sin(2 * np.pi * 34 * t))
    add(x, heavy(r), 0, 0.9)
    return x
def case(seed):
    r = np.random.default_rng(seed); x = np.zeros(int(0.5 * RATE)); at, loud, p = 0.0, 1.0, r.uniform(3300, 4200)
    for _ in range(4):
        t = seconds(0.12)
        add(x, sum(np.sin(2 * np.pi * p * k * t) * decay(t, 0.0003, 0.026 / k ** 0.5) / k for k in (1, 1.58, 2.41)), at, loud)
        at += r.uniform(0.05, 0.11) * loud ** 0.5; loud *= 0.5; p *= r.uniform(0.96, 1.05)
    return x
def flesh(seed):
    r = np.random.default_rng(seed); t = seconds(0.24)
    return band(white(r, t), 90, 900) * decay(t, 0.0015, 0.035) * 3 + np.sin(2 * np.pi * np.cumsum(70 + 130 * np.exp(-t / 0.018)) / RATE) * decay(t, 0.001, 0.04) + band(white(r, t), 1500, 4500) * decay(t, 0.004, 0.02) * 0.5

def grind(seed, length, low, high, teeth, tone=0):
    """A tool with teeth goes over steel or wood: teeth a second."""
    r = np.random.default_rng(seed); t = seconds(length); shape = np.sin(np.pi * np.minimum(1, t / length)) ** 0.6
    x = band(white(r, t), low, high) * (0.45 + 0.55 * np.abs(np.sin(np.pi * teeth * t + 0.8 * np.sin(9 * t))) ** 2)
    if tone: x = x / np.max(np.abs(x)) + 0.22 * np.sin(2 * np.pi * tone * t + 2.5 * np.sin(2 * np.pi * 23 * t))
    return x * shape

SOUNDS = {}
def save(name, samples, loud=0.9, subtitle=None, distance=None):
    """Variants end in a number."""
    samples = samples / np.max(np.abs(samples)) * loud
    n = min(400, len(samples)); samples[-n:] *= np.linspace(1, 0, n)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact",
                    "-c:a", "libvorbis", "-q:a", "5", f"{OUT}/{name}.ogg"], input=(samples * 32767).astype("<i2").tobytes(), check=True)
    event = name.rstrip("0123456789")
    e = SOUNDS.setdefault(event, {"subtitle": f"subtitles.bellum.{event}", "sounds": []})
    e["sounds"].append({"name": f"bellum:{name}", **({"attenuation_distance": distance} if distance else {})})

os.makedirs(OUT, exist_ok=True)
for i in (1, 2, 3): save(f"shot{i}", shot(i), 0.98, distance=64)
for i in (1, 2): save(f"shot_far{i}", far(20 + i), 0.9, distance=200)
save("magazine_out", mix(0.4, (0, 1, recorded("handgun_reload", 0.085, 0.22)), (0.03, 0.55, recorded("airsoft_magazine", 0.11, 0.33))), 0.6)
save("magazine_in", recorded("handgun_reload", 0.60, 0.90), 0.8)
save("slide_back", recorded("handgun_reload", 1.03, 1.175), 0.6)
save("slide_forward", recorded("handgun_reload", 1.178, 1.55), 0.68)
save("dry", recorded("bolt_click", 0.12, 0.36), 0.55)
save("safety", recorded("small_click", 0.11, 0.26), 0.35)
save("round_in1", recorded("single_round", 0.09, 0.27), 0.45)
save("round_in2", recorded("clip", 0.055, 0.2), 0.45)
for i in (1, 2): save(f"whizz{i}", whizz(50 + i), 0.8)
for i in (1, 2): save(f"ricochet{i}", whine(60 + i), 0.6, distance=32)
for i in (1, 2): save(f"hit_stone{i}", crackle(70 + i, 0.35, 700, 7000, 26, 0.05), 0.75, distance=32)
for i in (1, 2): save(f"hit_wood{i}", crackle(80 + i, 0.3, 200, 2400, 14, 0.03) + 0.0, 0.75, distance=32)
for i in (1, 2): save(f"hit_metal{i}", parts(90 + i, 0.4, (0, 1, heavy), (0, 0.6, lambda r: click(r, (1480, 2350, 3710, 5120), 0.38, 9000, 0.8))), 0.7, distance=32)
for i in (1, 2): save(f"hit_soft{i}", crackle(100 + i, 0.28, 90, 1100, 18, 0.04), 0.75, distance=32)
for i in (1, 2): save(f"hit_flesh{i}", flesh(110 + i), 0.75, distance=32)
for i in (1, 2, 3): save(f"case{i}", case(120 + i), 0.3)
# At the bench
for i in (1, 2, 3): save(f"bench_drill{i}", grind(130 + i, 0.42, 300, 3800, 26, 410 + 30 * i), 0.4, distance=12)
for i in (1, 2): save(f"bench_rifle{i}", grind(140 + i, 0.55, 1400, 8000, 60, 1650), 0.35, distance=12)
for i in (1, 2, 3): save(f"bench_saw{i}", grind(150 + i, 0.38, 900, 6500, 75), 0.5, distance=16)
for i in (1, 2, 3): save(f"bench_file{i}", grind(160 + i, 0.40, 1800, 9500, 120), 0.4, distance=12)
for i in (1, 2): save(f"bench_rasp{i}", grind(170 + i, 0.36, 250, 2600, 55), 0.5, distance=12)
for i in (1, 2): save(f"bench_wind{i}", parts(180 + i, 0.3, (0, 0.8, light), (0.09, 0.6, light), (0.17, 0.7, light), (0, 0.10, lambda r: scrape(r, 0.25, 700, 3000))), 0.35, distance=10)
for i in (1, 2, 3): save(f"bench_tap{i}", parts(190 + i, 0.3, (0, 1, heavy), (0.004, 0.7, lambda r: click(r, (1890, 3120, 4700), 0.22, 9000, 0.7))), 0.6, distance=16)
for i in (1, 2): save(f"bench_lay{i}", parts(200 + i, 0.25, (0, 0.6, thud), (0.05, 0.25, light)), 0.4, distance=10)
for i in (1, 2): save(f"bench_screw{i}", parts(210 + i, 0.32, (0, 0.5, lambda r: scrape(r, 0.3, 500, 2200)), (0.12, 0.3, light)), 0.35, distance=10)
for i in (1, 2, 3): save(f"bench_brush{i}", grind(220 + i, 0.34, 2200, 9000, 38), 0.35, distance=10)
for i in (1, 2): save(f"bench_oil{i}", mix(0.3, (0, 0.8, click(np.random.default_rng(230 + i), (260, 390), 0.12, 1500, 0.8)), (0.1, 0.5, np.sin(2 * np.pi * np.cumsum(620 + 900 * seconds(0.09) / 0.09) / RATE) * decay(seconds(0.09), 0.004, 0.02))), 0.4, distance=8)
save("bench_click", mix(0.3, (0, 1, recorded("small_click", 0.11, 0.26)), (0.012, 0.7, recorded("bolt_click", 0.12, 0.36))), 0.6, distance=12)
with open(ASSETS + "/sounds.json", "w") as f: json.dump(SOUNDS, f, indent="\t")
