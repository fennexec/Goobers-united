"""Makes Malady's sounds from nothing. Needs ffmpeg with libvorbis. Run in the malady folder: python3 tools/sounds.py"""
import math, os, random, struct, subprocess

RATE = 44100
OUT = "src/main/resources/assets/malady/sounds"

def swallow(seed, low):
    """A dry gulp: the tongue lets go, the throat closes with a falling thump, and opens again. No rising tone, that would be a drop of water."""
    noise = random.Random(seed)
    samples = [0.0] * int(RATE * 0.42)
    def burst(at, length, cut, loud):  # breath, dull because it is inside
        state = other = 0.0
        for i in range(int(length * RATE)):
            t = i / RATE
            state += cut * (noise.uniform(-1, 1) - state)
            other += cut * (state - other)
            samples[int(at * RATE) + i] += loud * other * math.sin(math.pi * t / length) ** 2
    def thump(at, length, start, end, loud):
        phase = 0.0
        for i in range(int(length * RATE)):
            t = i / RATE / length
            phase += math.tau * (end + (start - end) * math.exp(-5 * t)) / RATE
            shape = min(1, t * 14) * math.exp(-5.5 * t) * (1 - t)
            samples[int(at * RATE) + i] += loud * shape * (math.sin(phase) + 0.45 * math.sin(2 * phase) + 0.2 * math.sin(3 * phase))
    burst(0.0, 0.035, 0.25, 1.4)
    thump(0.05, 0.17, 330 * low, 120 * low, 0.8)
    burst(0.05, 0.13, 0.12, 2.2)
    thump(0.23, 0.10, 210 * low, 130 * low, 0.28)
    burst(0.24, 0.12, 0.1, 1.2)
    top = max(map(abs, samples))
    return [s / top * 0.8 for s in samples]

os.makedirs(OUT, exist_ok=True)
for k, low in enumerate((1.0, 0.9, 1.12), 1):
    data = b"".join(struct.pack("<h", int(s * 32767)) for s in swallow(k, low))
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-map_metadata", "-1", "-fflags", "+bitexact",
                    "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "5", f"{OUT}/swallow{k}.ogg"], input=data, check=True)

def save(name, samples, loud):
    top = max(map(abs, samples))
    data = b"".join(struct.pack("<h", int(s / top * loud * 32767)) for s in samples)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-map_metadata", "-1", "-fflags", "+bitexact",
                    "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "4", f"{OUT}/{name}.ogg"], input=data, check=True)

def wind(seconds, over):
    """Wind around the ears: a deep rumble and a hollow band of noise whose pitch wanders. Ends where it begins."""
    noise = random.Random(5)
    count = int(RATE * (seconds + over))
    samples = []
    low = band = speed = 0.0
    for i in range(count):
        t = i / RATE / seconds * math.tau  # every wave fits whole times
        white = noise.uniform(-1, 1)
        low += 0.012 * (white - low)
        pitch = 420 + 130 * math.sin(2 * t) + 90 * math.sin(5 * t + 1) + 45 * math.sin(11 * t + 2)
        f = 2 * math.sin(math.pi * pitch / RATE)
        band += f * speed
        speed += f * (white - band - 0.35 * speed)
        gust = 0.62 + 0.2 * math.sin(3 * t + 0.5) + 0.13 * math.sin(7 * t)
        samples.append(5.5 * low * (0.7 + 0.3 * gust) + 0.55 * speed * gust)
    whole, fade = int(RATE * seconds), int(RATE * over)
    for i in range(fade):
        k = i / fade
        samples[i] = samples[i] * math.sqrt(k) + samples[whole + i] * math.sqrt(1 - k)
    return samples[:whole]
save("wind", wind(16, 1.5), 0.75)

def shiver(seed):
    """Teeth that chatter, and a trembling breath."""
    noise = random.Random(seed)
    samples = [0.0] * int(RATE * 0.95)
    at = 0.05
    while at < 0.8:
        loud = math.sin(math.pi * at / 0.85) * noise.uniform(0.6, 1)
        pitch = noise.uniform(1900, 2500)
        for i in range(int(0.016 * RATE)):
            t = i / RATE
            samples[int(at * RATE) + i] += loud * math.exp(-t * 330) * (math.sin(math.tau * pitch * t) + 0.6 * math.sin(math.tau * pitch * 1.63 * t) + 0.5 * noise.uniform(-1, 1))
        at += noise.uniform(0.062, 0.085)
    state = other = 0.0
    for i in range(len(samples)):
        t = i / RATE
        state += 0.3 * (noise.uniform(-1, 1) - state)
        other += 0.08 * (state - other)
        samples[i] += 0.5 * (state - other) * math.sin(math.pi * t / 0.95) ** 2 * (0.6 + 0.4 * math.sin(math.tau * 9 * t))
    return samples
for k in (1, 2, 3):
    save(f"shiver{k}", shiver(k), 0.6)

# ---------------------------------------------------------------- devices

def tones(seconds, *parts):
    """Pure tones: start, length, pitch, loudness, and how fast they die away."""
    samples = [0.0] * int(RATE * seconds)
    for at, length, pitch, loud, decay in parts:
        for i in range(int(length * RATE)):
            t = i / RATE
            shape = min(1, t * 250, (length - t) * 120) * math.exp(-decay * t)
            samples[int(at * RATE) + i] += loud * shape * (math.sin(math.tau * pitch * t) + 0.12 * math.sin(math.tau * 2 * pitch * t))
    return samples
save("monitor_beep", tones(0.14, (0, 0.11, 960, 1, 4)), 0.5)
save("monitor_alarm", tones(1.0, *((at, 0.13, pitch, 1, 1) for at, pitch in ((0, 880), (0.17, 880), (0.34, 1175), (0.6, 880), (0.77, 1175)))), 0.6)
save("sterilizer_done", tones(1.6, (0, 0.5, 1319, 1, 6), (0.22, 1.3, 1760, 1, 4), (0.22, 1.3, 2637, 0.3, 6)), 0.6)

def steady(seconds, seed, low_cut, hum, air, flutter):
    """A sound that goes round without a seam: what comes after its end fades into its beginning. The hum has to fit in whole waves."""
    noise = random.Random(seed)
    low = high = 0.0
    tones, airs = [], []
    whole, fade = RATE * 4, int(RATE * (seconds - 4))
    for i in range(whole + fade):
        t = i / RATE
        low += low_cut * (noise.uniform(-1, 1) - low)
        high += 0.02 * (low - high)
        tone = sum(loud * math.sin(math.tau * pitch * t) for pitch, loud in hum)
        tones.append(tone * (1 + flutter * math.sin(math.tau * 6.25 * t)))
        airs.append(air * (low - high))
    for i in range(fade):
        airs[i] = math.sqrt(i / fade) * airs[i] + math.sqrt(1 - i / fade) * airs[whole + i]
    return [tone + air for tone, air in zip(tones[:whole], airs)]
save("device_hum", steady(4.25, 1, 0.05, ((50, 0.5), (100, 1), (150, 0.35), (200, 0.3), (300, 0.12)), 0.5, 0.05), 0.45)
save("device_fan", steady(4.25, 2, 0.12, ((112, 0.05), (224, 0.03)), 1.6, 0.3), 0.5)
save("sterilizer_steam", steady(4.25, 3, 0.55, ((60, 0.06),), 1.2, 0.2), 0.45)

# ---------------------------------------------------------------- trees

def knock(seed, pitch):
    """An axe in green wood: a click of the edge, the hollow knock of the trunk, and splinters."""
    noise = random.Random(seed)
    samples = [0.0] * int(RATE * 0.4)
    low = 0.0
    for i in range(len(samples)):
        t = i / RATE
        low += 0.35 * (noise.uniform(-1, 1) - low)
        click = low * math.exp(-t * 130) * 2.2
        body = sum(loud * math.sin(math.tau * pitch * k * t) * math.exp(-t * decay) for k, loud, decay in ((1, 1, 26), (2.41, 0.55, 38), (4.3, 0.25, 60)))
        chips = 0.25 * low * math.exp(-t * 14) * (1 if noise.random() < 0.3 else 0.2)
        samples[i] = (click + body + chips) * min(1, t * 1500)
    return samples
for k, pitch in enumerate((150, 138, 163), 1):
    save(f"chop{k}", knock(20 + k, pitch), 0.75)

def creak(seconds, seed):
    """Fibres that tear one after another, faster and faster, over a groan."""
    noise = random.Random(seed)
    samples = [0.0] * int(RATE * seconds)
    at = 0.05
    while at < seconds - 0.12:
        far = at / seconds
        pitch, loud, start = noise.uniform(260, 900) * (1.2 - 0.5 * far), noise.uniform(0.2, 0.7) * (0.5 + far), int(at * RATE)
        for i in range(int(0.07 * RATE)):
            t = i / RATE
            samples[start + i] += loud * math.exp(-t * 75) * (math.sin(math.tau * pitch * t) + 0.8 * noise.uniform(-1, 1)) * min(1, t * 2500)
        at += noise.expovariate(1) * 0.11 * (1.15 - far) + 0.006
    phase = 0.0
    for i in range(len(samples)):
        t = i / RATE
        phase += math.tau * (95 - 28 * t / seconds + 9 * math.sin(t * 7)) / RATE
        teeth = max(0, math.sin(phase)) ** 6
        samples[i] += 0.45 * teeth * math.sin(phase * 5.3) * math.sin(math.pi * min(1, t / seconds)) ** 0.7
    return samples
save("tree_creak", creak(2.4, 31), 0.7)

def crash(seconds, seed):
    """The trunk hits the ground, bounces once, and the branches rustle after it."""
    noise = random.Random(seed)
    samples = []
    low = lower = high = phase = 0.0
    for i in range(int(RATE * seconds)):
        t = i / RATE
        raw = noise.uniform(-1, 1)
        low += 0.06 * (raw - low)
        lower += 0.06 * (low - lower)
        high += 0.5 * (raw - high)
        phase += math.tau * (38 + 50 * math.exp(-t * 9)) / RATE
        thump = 1.5 * math.sin(phase) * math.exp(-t * 7) + 9 * lower * math.exp(-t * 9)
        again = 5 * lower * math.exp(-(t - 0.32) * 12) if t > 0.32 else 0
        leaves = 0.32 * (raw - high) * math.exp(-t * 2.3) * min(1, t * 14) * (0.6 + 0.4 * math.sin(t * 31) * math.sin(t * 13))
        samples.append((thump + again + leaves) * min(1, t * 700) * min(1, (seconds - t) * 6))
    return samples
save("tree_fall", crash(2.2, 32), 0.9)

# ---------------------------------------------------------------- fireplace

def slide(seconds, seed):
    """A pane of glass on a felted track: a soft roll as loud as the pane is fast, and a quiet tap where it stops."""
    noise = random.Random(seed)
    samples = []
    low = lower = deep = 0.0
    for i in range(int(RATE * (seconds + 0.22))):
        t = i / RATE
        far = min(1, t / seconds)
        fast = 4 * far * (1 - far)
        low += (0.05 + 0.05 * fast) * (noise.uniform(-1, 1) - low)
        lower += 0.09 * (low - lower)
        deep += 0.008 * (lower - deep)
        roll = 5 * (lower - deep) * fast * (0.85 + 0.15 * math.sin(math.tau * 17 * t))
        after = t - seconds + 0.02
        tap = 0.0
        if after > 0:
            tap = min(1, after * 900) * (0.4 * math.sin(math.tau * 190 * after) * math.exp(-after * 45)
                    + 0.09 * math.sin(math.tau * 1480 * after) * math.exp(-after * 38) + 0.05 * math.sin(math.tau * 2310 * after) * math.exp(-after * 55))
        samples.append((roll + tap) * min(1, (seconds + 0.22 - t) * 40))
    return samples
save("glass_slide", slide(0.65, 41), 0.5)

# ---------------------------------------------------------------- mortar

def pound(seed, pitch):
    """Wood on stone with leaves in between: a short dull knock, a small ring of the bowl and a wet crunch."""
    noise = random.Random(seed)
    samples = []
    low = lower = 0.0
    for i in range(int(RATE * 0.22)):
        t = i / RATE
        raw = noise.uniform(-1, 1)
        low += 0.22 * (raw - low)
        lower += 0.22 * (low - lower)
        knock = math.sin(math.tau * 210 * pitch * t) * math.exp(-t * 55) + 0.22 * math.sin(math.tau * 940 * pitch * t) * math.exp(-t * 60)
        crunch = 1.3 * lower * math.exp(-t * 24) * (1 if noise.random() > 0.4 else 0.35)
        samples.append((knock + crunch) * min(1, t * 1500) * min(1, (0.22 - t) * 40))
    return samples

def grind(seed, pitch):
    """Once around the bowl: a gritty scrape that swells and falls."""
    noise = random.Random(seed)
    samples = []
    seconds = 0.5
    low = lower = deep = grit = 0.0
    for i in range(int(RATE * seconds)):
        t = i / RATE
        low += 0.2 * pitch * (noise.uniform(-1, 1) - low)
        lower += 0.2 * pitch * (low - lower)
        deep += 0.03 * (lower - deep)
        if i % 90 == 0:
            grit = noise.random() ** 2
        samples.append((lower - deep) * math.sin(math.pi * t / seconds) ** 1.3 * (0.45 + grit))
    return samples
for k, pitch in enumerate((1.0, 0.92, 1.1), 1):
    save(f"mortar_pound{k}", pound(50 + k, pitch), 0.6)
    save(f"mortar_grind{k}", grind(60 + k, pitch), 0.45)

# ---------------------------------------------------------------- hunting

def cut(seed, pitch):
    """A blade through hide: a dull tearing rasp that speeds up, over something soft."""
    noise = random.Random(seed)
    samples = []
    seconds = 0.42
    low = lower = deep = grit = 0.0
    for i in range(int(RATE * seconds)):
        t = i / RATE
        low += 0.3 * pitch * (noise.uniform(-1, 1) - low)
        lower += 0.3 * pitch * (low - lower)
        deep += 0.02 * (lower - deep)
        if i % int(260 - 380 * t) == 0:
            grit = noise.random()
        shape = min(1, t * 18) * (1 - t / seconds) ** 0.8
        samples.append(((lower - deep) * (0.25 + grit) + 2.2 * deep) * shape)
    return samples
for k, pitch in enumerate((1.0, 0.86, 1.14), 1):
    save(f"hide_cut{k}", cut(70 + k, pitch), 0.4)

# ---------------------------------------------------------------- hurt inside

def cough(seed, low):
    """Two short bursts of breath against a closed throat, the second weaker, with something wet in them."""
    noise = random.Random(seed)
    samples = [0.0] * int(RATE * 0.75)
    for at, length, loud in ((0.0, 0.26, 1.0), (0.34, 0.3, 0.7)):
        band = speed = dull = phase = 0.0
        for i in range(int(RATE * length)):
            t = i / RATE / length
            white = noise.uniform(-1, 1)
            f = 2 * math.sin(math.pi * (900 - 420 * t) * low / RATE)
            band += f * speed
            speed += f * (white - band - 0.55 * speed)
            dull += 0.05 * (white - dull)
            phase += math.tau * (190 - 70 * t) * low / RATE
            wet = 0.65 + 0.35 * math.sin(phase * 0.23 + 3 * math.sin(phase * 0.05))
            shape = min(1, t * 22) * math.exp(-4.2 * t) * (1 - t)
            samples[int(at * RATE) + i] += loud * shape * (wet * speed + 2.4 * dull + 0.35 * math.sin(phase) * math.exp(-6 * t))
    return samples
for k, low in enumerate((1.0, 0.9, 1.1), 1):
    save(f"cough{k}", cough(80 + k, low), 0.55)

def pulse():
    """Lub and a softer dub, as they are felt: deep and dull, with some overtones that small speakers can play."""
    samples = [0.0] * int(RATE * 0.42)
    for at, high, length, loud in ((0.0, 72, 0.2, 1.0), (0.17, 88, 0.15, 0.55)):
        phase = 0.0
        for i in range(int(RATE * length)):
            t = i / RATE / length
            phase += math.tau * high * (0.8 + 0.7 * math.exp(-9 * t)) / RATE
            shape = min(1, t * 16) * math.exp(-4.5 * t) * (1 - t)
            samples[int(at * RATE) + i] += loud * shape * (math.sin(phase) + 0.5 * math.sin(2 * phase) + 0.22 * math.sin(3 * phase))
    return samples
save("pulse", pulse(), 0.8)
