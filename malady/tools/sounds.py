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
