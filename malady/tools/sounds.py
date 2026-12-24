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
