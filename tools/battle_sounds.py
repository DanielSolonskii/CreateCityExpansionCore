"""Synthesize the map's original brass signals and distant artillery.

Run from anywhere with Python 3.12+, numpy and soundfile (libsndfile with Vorbis).
Only the mono Ogg files ship. WAV previews are written to build/reports/battle.
"""
from pathlib import Path

import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "src/main/resources/assets/createcityexpansioncore/sounds/battle"
REPORT = ROOT / "build/reports/battle"
RATE = 44100
TAU = np.pi * 2


def time(seconds):
    return np.arange(round(seconds * RATE)) / RATE


def noise(t, seed, low, high):
    rng = np.random.default_rng(seed)
    f = np.fft.rfftfreq(len(t), 1 / RATE)
    band = (1 - np.exp(-(f / low)**4)) * np.exp(-(f / high)**2)
    raw = np.fft.irfft(np.fft.rfft(rng.standard_normal(len(t))) * band, n=len(t))
    return raw / raw.std()


def decay(t, attack, tail):
    return (1 - np.exp(-t / attack)) * np.exp(-t / tail)


def strike(f, seconds=.64):
    t = time(seconds)
    # A muted brass plate, with upper partials ringing for much less time.
    partials = ((1., 1., .16), (2.015, .35, .10), (2.77, .23, .066), (4.11, .13, .043))
    body = sum(g * np.sin(TAU*f*r*t) * decay(t, .003, d) for r, g, d in partials)
    return body + .16 * noise(t, int(f), 550, 5200) * decay(t, .001, .009)


def drum(f, seconds=.42):
    t = time(seconds)
    phase = TAU * f * (t + .031 * (1 - np.exp(-t/.016)))
    attack = .50 * noise(t, int(f), 180, 2500) * decay(t, .001, .018)
    return np.sin(phase) * decay(t, .002, .085) + attack


def volley():
    t = time(1.48)
    punch = drum(67)
    rumble = noise(t, 38, 42, 225) * decay(t, .028, .32)
    grit = noise(t, 52, 140, 1100) * decay(t, .012, .145)
    crack = noise(t, 47, 300, 3600) * decay(t, .002, .031)
    tail = noise(t, 60, 53, 400) * decay(t, .08, .38)
    return mix(1.48, (0, 1.5, punch), (.008, .93, crack), (.01, .72, grit),
               (.012, .95, rumble), (.11, .31, crack), (.14, .38, grit),
               (.24, .38, tail), (.41, .32, punch))


def mix(seconds, *parts):
    track = np.zeros(round(seconds * RATE))
    for delay, gain, source in parts:
        pos = round(delay * RATE)
        target = track[pos:pos+len(source)]
        target += gain * source[:len(target)]
    fade = round(.05 * RATE)
    track[-fade:] *= np.linspace(1., 0., fade)
    return track


def main():
    import sys
    OUT.mkdir(parents=True, exist_ok=True)
    REPORT.mkdir(parents=True, exist_ok=True)
    # Open fifth for entry, a warning pair, a high consonant cadence and a falling reset.
    sounds = {
        "volley": volley(),
        "attack": mix(.82, (0, 1., drum(116)), (.03, .76, strike(293.66)),
                      (.16, .95, strike(440)), (.17, .50, drum(156))),
        "contest": mix(.87, (0, .90, strike(392)), (0, 1.15, drum(94)),
                       (.18, 1., strike(369.99)), (.18, 1.05, drum(94))),
        "capture": mix(1.21, (0, 1., drum(123)), (0, .83, strike(293.66)),
                       (.13, .80, strike(440)), (.26, 1., strike(587.33)),
                       (.27, .58, strike(739.99)), (.28, .52, drum(156)), (.44, .23, strike(440))),
        "reset": mix(.89, (0, .91, strike(329.63)), (.16, 1., drum(93)),
                     (.16, 1., strike(220)), (.25, .48, strike(146.83))),
    }
    # Muted double latch, sighting chime, open fifth, turn of a seal, medal and retreat.
    field = {
        "join": mix(.23, (0, .6, drum(210)), (.012, .64, strike(660))),
        "release": mix(.39, (0, .54, strike(392)), (.075, .70, strike(587.33))),
        "sight": mix(.38, (0, .40, strike(880)), (.07, .52, strike(1174.66))),
        "edict": mix(1.09, (0, .76, drum(100)), (.06, .65, strike(220)),
                     (.24, .65, strike(329.63)), (.45, .90, strike(440)), (.46, .60, drum(147))),
        "seal": mix(.68, (0, .72, drum(132)), (.035, .46, strike(440)), (.17, .50, strike(659.25))),
        "honor": mix(.98, (0, .63, strike(587.33)), (.14, .56, strike(739.99)),
                     (.31, .70, strike(880)), (.32, .25, strike(1174.66))),
        "lost": mix(.85, (0, .55, strike(392)), (.20, .76, drum(110)), (.22, .58, strike(196))),
    }
    sounds.update(field)
    if "--field-only" in sys.argv:
        sounds = field
    for name, samples in sounds.items():
        path = OUT / (name + ".ogg")
        peak = .70 if name != "volley" else .56
        samples = np.tanh(.94 * samples)
        sf.write(path, samples * peak / np.max(np.abs(samples)), RATE, subtype="VORBIS")
        data, rate = sf.read(path)
        peak = np.max(np.abs(data))
        rms = np.sqrt(np.mean(data**2))
        if (rate != RATE or data.shape != samples.shape or not 0 < peak < .98
                or not .025 < rms < .28 or sf.info(path).subtype != "VORBIS"):
            raise ValueError(f"{name} failed decode or level check: {rate=} {peak=} {rms=}")
        print(f"{name:8} {len(data)/RATE:.2f} s   peak {20*np.log10(peak):.1f} dBFS   "
              f"RMS {20*np.log10(rms):.1f} dBFS")
        sounds[name] = data

    sf.write(REPORT / "field-signals.wav", mix(8.8, *((.12 + i*1.22, .9, sounds[k])
             for i, k in enumerate(field))), RATE)
    if "--field-only" in sys.argv:
        return
    order = ("attack", "contest", "release", "capture", "reset")
    demo = mix(7.5, *((.20 + i * 1.50, 1., sounds[key]) for i, key in enumerate(order)))
    sf.write(REPORT / "battle-sounds.wav", demo, RATE)
    skirmish = mix(5.5, (0, .85, sounds["contest"]), (.90, .77, sounds["sight"]),
                   (3.36, .65, sounds["release"]), (4.30, .91, sounds["capture"]))
    sf.write(REPORT / "skirmish.wav", skirmish, RATE)


if __name__ == "__main__":
    main()
