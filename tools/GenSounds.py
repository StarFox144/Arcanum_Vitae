"""
Генератор звуков Arcanum Vitae: синтезирует музыку и звуки на numpy (веха «Арт», п. 4.39 — 41 событие),
пишет WAV и кодирует их в OGG Vorbis через ffmpeg (Minecraft играет только .ogg).

Запуск из папки mod:  python tools/GenSounds.py
ffmpeg ищется в PATH, в переменной FFMPEG и в папке пакетов winget. Результат — src/main/resources/assets/arcanum/sounds/.
Всё детерминировано (зерна фиксированы): повторный запуск даёт те же файлы. Звуки мода пишут и свои записи
в sounds.json, и субтитры в ru_ru/en_us.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import wave
from pathlib import Path

import numpy as np

SR = 44100
OUT = Path("src/main/resources/assets/arcanum/sounds")


# ---------- Общие кирпичики ----------

def midi(n):
    return 440.0 * 2 ** ((n - 69) / 12)


def smooth_env(n, attack, release):
    """Огибающая длины n: плавный (косинусный) подъём attack отсчётов и спад release отсчётов."""
    e = np.ones(n)
    a, r = min(attack, n // 2), min(release, n // 2)
    if a > 0:
        e[:a] = 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, a))
    if r > 0:
        e[n - r:] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, r))
    return e


def fft_filter(x, gain_fn):
    """Фильтр в частотной области: gain_fn(частоты, Гц) → коэффициент."""
    spec = np.fft.rfft(x)
    freqs = np.fft.rfftfreq(len(x), 1 / SR)
    return np.fft.irfft(spec * gain_fn(freqs), len(x))


def reverb(x, seconds, wet, seed):
    """Реверберация свёрткой с затухающим шумом (быстро через FFT, без рекурсивных фильтров)."""
    rng = np.random.default_rng(seed)
    n_ir = int(seconds * SR)
    t = np.arange(n_ir) / SR
    ir = rng.standard_normal(n_ir) * np.exp(-t * 6.9 / seconds)
    ir = fft_filter(ir, lambda f: 1 / (1 + (f / 4000) ** 2))  # тёмный хвост
    ir /= np.sqrt(np.sum(ir ** 2))
    n = len(x) + n_ir
    size = 1 << (n - 1).bit_length()
    y = np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(ir, size), size)[:len(x)]
    return (1 - wet) * x + wet * y


def normalize(x, peak):
    m = np.max(np.abs(x))
    return x if m == 0 else x * (peak / m)


def write_wav(path, data):
    """data: (n,) — моно или (n, 2) — стерео, float в [-1, 1]."""
    data = np.clip(data, -1, 1)
    channels = 1 if data.ndim == 1 else data.shape[1]
    pcm = (data * 32767).astype("<i2")
    with wave.open(str(path), "wb") as w:
        w.setnchannels(channels)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


def find_ffmpeg():
    for c in (os.environ.get("FFMPEG"), shutil.which("ffmpeg")):
        if c and Path(c).exists():
            return c
    packages = Path(os.environ.get("LOCALAPPDATA", "")) / "Microsoft" / "WinGet" / "Packages"
    if packages.exists():
        for p in packages.rglob("ffmpeg.exe"):
            return str(p)
    sys.exit("ffmpeg не найден: установите его (winget install Gyan.FFmpeg) или задайте FFMPEG")


def encode(ffmpeg, data, target, quality):
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "in.wav"
        write_wav(wav, data)
        subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", str(wav), "-c:a", "libvorbis", "-q:a", str(quality),
                        str(target)], check=True)
    print(f"{target}  {target.stat().st_size // 1024} КБ")


# ---------- Музыка «Пустошь Скверны» ----------

def pad_voice(freq, n, brightness, phase_rng):
    """Аддитивный «пилообразный» голос: гармоники 1/k, яркость (0…1) по времени гасит верхние."""
    t = np.arange(n) / SR
    out = np.zeros(n)
    for k in range(1, 13):
        if freq * k > 9000:
            break
        out += (1 / k) * brightness ** (k - 1) * np.sin(2 * np.pi * freq * k * t + phase_rng.uniform(0, 2 * np.pi))
    return out


def chord(stereo, notes, start, length, amp, seed):
    rng = np.random.default_rng(seed)
    s, n = int(start * SR), int(length * SR)
    n = min(n, stereo.shape[0] - s)
    if n <= 0:
        return
    env = smooth_env(n, int(3.5 * SR), int(4.5 * SR))
    tt = np.arange(n) / SR
    bright = 0.35 + 0.25 * np.sin(2 * np.pi * tt / length) ** 2  # «фильтр» медленно открывается и закрывается
    for i, m in enumerate(notes):
        f = midi(m)
        for side, cents in ((0, -7), (1, 7)):  # два голоса чуть врозь — ширина стерео и биения
            v = pad_voice(f * 2 ** (cents / 1200), n, bright, rng)
            stereo[s:s + n, side] += amp * env * v / len(notes)


def bell(stereo, note, start, amp, pan, seed):
    """FM-колокол: несущая с частотой ноты, модулятор ×1.41, индекс модуляции гаснет вместе с громкостью."""
    rng = np.random.default_rng(seed)
    f = midi(note)
    n = min(int(6 * SR), stereo.shape[0] - int(start * SR))
    if n <= 0:
        return
    t = np.arange(n) / SR
    decay = np.exp(-t / 1.6)
    index = 3.0 * np.exp(-t / 0.7)
    x = np.sin(2 * np.pi * f * t + index * np.sin(2 * np.pi * f * 1.41 * t + rng.uniform(0, 6.28)))
    x *= decay * smooth_env(n, int(0.004 * SR), int(0.3 * SR)) * amp
    s = int(start * SR)
    stereo[s:s + n, 0] += x * (1 - pan)
    stereo[s:s + n, 1] += x * pan


def wasteland_music():
    dur = 156.0
    n = int(dur * SR)
    t = np.arange(n) / SR
    mix = np.zeros((n, 2))

    # Гул: Ре контроктавы и малой с медленными биениями; входит за 12 сек, уходит за 14.
    drone_env = smooth_env(n, int(12 * SR), int(14 * SR))
    for side, detune in ((0, -0.18), (1, 0.21)):
        d = 0.55 * np.sin(2 * np.pi * (midi(26) + detune) * t) + 0.35 * np.sin(2 * np.pi * (midi(38) + detune * 2) * t)
        d += 0.12 * np.sin(2 * np.pi * (midi(45) + detune) * t)  # квинта сверху, едва слышно
        mix[:, side] += 0.32 * drone_env * d * (0.85 + 0.15 * np.sin(2 * np.pi * t / 23.0 + side))

    # «Дыхание»: шум в полосе 250–900 Гц, громкость дышит раз в ~14 сек.
    rng = np.random.default_rng(1709)
    for side in (0, 1):
        noise = fft_filter(rng.standard_normal(n), lambda f: np.exp(-((f - 520) / 260) ** 2))
        breath = 0.5 + 0.5 * np.sin(2 * np.pi * t / 14.3 + side * 1.7)
        mix[:, side] += 0.05 * normalize(noise, 1) * breath ** 2 * drone_env

    # Аккорды ре фригийского: тёмная полутоновая ступень (ми-бемоль) — «чужой» звук Скверны.
    progression = [
        ([50, 53, 57], 14), ([51, 55, 58], 26), ([50, 53, 57], 38), ([48, 51, 55], 50),
        ([46, 50, 53], 62), ([51, 55, 58], 74), ([50, 53, 57, 60], 86), ([48, 51, 55], 98),
        ([51, 55, 58, 62], 110), ([50, 53, 57], 122),
    ]
    for i, (notes, start) in enumerate(progression):
        chord(mix, notes, start, 15.0, 0.22, 1710 + i)

    # Колокола: редкий мотив из ре минорной пентатоники и «фальшивого» ми-бемоль.
    motif = [74, 77, 81, 79, 75, 74, 84, 81, 77, 75, 74, 72, 81, 75]
    rng = np.random.default_rng(1711)
    time = 44.0
    for i, note in enumerate(motif):
        bell(mix, note, time, 0.16, rng.uniform(0.2, 0.8), 1720 + i)
        time += rng.uniform(3.2, 6.5)
        if time > 132:
            break

    for side in (0, 1):
        mix[:, side] = reverb(mix[:, side], 4.5, 0.38, 1730 + side)
    mix *= smooth_env(n, int(2 * SR), int(6 * SR))[:, None]
    return normalize(mix, 0.5)


def kick(n_len, amp):
    """Бочка: синус с падением тона 120 → 45 Гц и быстрым затуханием."""
    t = np.arange(n_len) / SR
    freq = 45 + 75 * np.exp(-t * 28)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    return amp * np.sin(phase) * np.exp(-t * 9)


def snare(n_len, amp, rng):
    """Малый: шум в полосе 1.5–6 кГц и короткий тон 190 Гц."""
    t = np.arange(n_len) / SR
    noise = fft_filter(rng.standard_normal(n_len), lambda f: ((f > 1500) & (f < 6000)).astype(float))
    return amp * (0.8 * normalize(noise, 1) * np.exp(-t * 18) + 0.4 * np.sin(2 * np.pi * 190 * t) * np.exp(-t * 30))


def guardian_music():
    """Тема Стража Порога (19.1): 120 уд/мин, 32 такта по 2 сек. Бочка и малый, остинато баса в ре, тёмные аккорды."""
    beat = 0.5
    dur = 64.0
    n = int(dur * SR)
    mix = np.zeros((n, 2))
    rng = np.random.default_rng(1790)
    k = kick(int(0.45 * SR), 0.9)
    for b in range(int(dur / beat)):
        start = int(b * beat * SR)
        if b % 4 in (0, 2) or (b % 8 == 7):
            end = min(n, start + len(k))
            mix[start:end] += k[:end - start, None]
        if b % 4 in (1, 3):
            sn = snare(int(0.3 * SR), 0.45, rng)
            end = min(n, start + len(sn))
            mix[start:end, 0] += sn[:end - start] * 0.9
            mix[start:end, 1] += sn[:end - start]
    # Бас восьмыми: ре — фа — ре — до — ре — ми-бемоль — ре — ля (фригийская тревога).
    pattern = [38, 38, 41, 38, 36, 38, 39, 33]
    eighth = beat / 2
    for i in range(int(dur / eighth)):
        note = pattern[i % len(pattern)] + (12 if (i // 64) % 2 == 1 and i % 8 == 0 else 0)
        start = int(i * eighth * SR)
        length = int(eighth * 0.9 * SR)
        t = np.arange(length) / SR
        f = midi(note)
        tone = np.sign(np.sin(2 * np.pi * f * t)) * 0.5 + np.sin(2 * np.pi * f * t) * 0.5
        tone = fft_filter(tone, lambda fr: 1 / (1 + (fr / 700) ** 2))
        env = np.exp(-t * 6) * smooth_env(length, int(0.004 * SR), int(0.02 * SR))
        end = min(n, start + length)
        mix[start:end] += (0.18 * tone * env)[:end - start, None]
    # Аккорды по 4 такта: ре минор, си-бемоль, до, ми-бемоль (полутон над тоникой — «Порог» не пускает).
    chords = [[50, 53, 57], [46, 50, 53], [48, 52, 55], [51, 55, 58]]
    for i in range(int(dur / 8)):
        chord(mix, chords[i % 4], i * 8.0, 8.2, 0.16, 1791 + i)
    for side in (0, 1):
        mix[:, side] = reverb(mix[:, side], 1.6, 0.18, 1800 + side)
    mix *= smooth_env(n, int(0.05 * SR), int(1.5 * SR))[:, None]
    return normalize(mix, 0.6)


def mother_music():
    """Тема Матери Слизи (19.2): 96 уд/мин, тяжёлая и вязкая. Бочка на сильные доли, «хлюпающий» бас
    с глиссандо вниз в ми миноре, тёмные аккорды с тритоном; 40 тактов по 2.5 сек."""
    beat = 60 / 96
    dur = 100.0
    n = int(dur * SR)
    mix = np.zeros((n, 2))
    rng = np.random.default_rng(1928)
    k = kick(int(0.6 * SR), 1.0)
    for b in range(int(dur / beat)):
        start = int(b * beat * SR)
        if b % 4 == 0 or b % 8 == 5:
            end = min(n, start + len(k))
            mix[start:end] += k[:end - start, None]
        if b % 4 == 2:
            sn = snare(int(0.35 * SR), 0.35, rng)
            end = min(n, start + len(sn))
            mix[start:end, 0] += sn[:end - start]
            mix[start:end, 1] += sn[:end - start] * 0.85
    # Бас по долям: ми — ми — соль — фа-диез — ми — си-бемоль (тритон) — ля — соль; каждая нота сползает на полтона.
    pattern = [28, 28, 31, 30, 28, 34, 33, 31]
    for i in range(int(dur / beat)):
        note = pattern[i % len(pattern)]
        start = int(i * beat * SR)
        length = int(beat * 0.95 * SR)
        t = np.arange(length) / SR
        f = midi(note) * 2 ** (-np.minimum(t / beat, 1) / 12)
        phase = 2 * np.pi * np.cumsum(f) / SR
        tone = np.sin(phase) + 0.45 * np.sin(2 * phase) + 0.2 * np.sign(np.sin(phase))
        tone = fft_filter(tone, lambda fr: 1 / (1 + (fr / 420) ** 2))
        env = np.exp(-t * 3.5) * smooth_env(length, int(0.01 * SR), int(0.05 * SR))
        end = min(n, start + length)
        mix[start:end] += (0.26 * tone * env)[:end - start, None]
    # Аккорды по 4 такта: ми минор, до, си-бемоль (тритон), си — тянутся, как слизь.
    chords = [[52, 55, 59], [48, 52, 55], [46, 50, 53], [47, 51, 54]]
    bar = beat * 4
    for i in range(int(dur / (bar * 2))):
        chord(mix, chords[i % 4], i * bar * 2, bar * 2 + 0.3, 0.17, 1930 + i)
    # «Бульканье»: короткие низкие пузыри в случайных местах.
    for i in range(60):
        start = int(rng.uniform(4, dur - 2) * SR)
        length = int(0.12 * SR)
        t = np.arange(length) / SR
        f = rng.uniform(120, 260) * (1 + 1.5 * t / 0.12)
        b = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 30) * 0.08
        pan = rng.uniform(0.2, 0.8)
        end = min(n, start + length)
        mix[start:end, 0] += b[:end - start] * (1 - pan)
        mix[start:end, 1] += b[:end - start] * pan
    for side in (0, 1):
        mix[:, side] = reverb(mix[:, side], 1.8, 0.22, 1940 + side)
    mix *= smooth_env(n, int(0.05 * SR), int(1.5 * SR))[:, None]
    return normalize(mix, 0.6)


def choir_music():
    """Тема Безмолвного Хора (19.3): 72 уд/мин, без ударных. «Хор» из трёх голосов-гласных (форманты «а» и «о»)
    в ре дорийском, медленные колокола и тихий пульс литавры; 96 сек."""
    beat = 60 / 72
    dur = 96.0
    n = int(dur * SR)
    mix = np.zeros((n, 2))
    rng = np.random.default_rng(1950)

    def voice(note, start, length, amp, pan, formants):
        s, m = int(start * SR), int(length * SR)
        m = min(m, n - s)
        if m <= 0:
            return
        t = np.arange(m) / SR
        f = midi(note) * (1 + 0.006 * np.sin(2 * np.pi * 5.2 * t + rng.uniform(0, 6.28)))  # вибрато
        phase = 2 * np.pi * np.cumsum(f) / SR
        src = sum((1 / k) * np.sin(k * phase) for k in range(1, 16))
        shaped = fft_filter(src, lambda fr: sum(np.exp(-((fr - fc) / bw) ** 2) for fc, bw in formants) + 0.05)
        env = smooth_env(m, int(1.2 * SR), int(1.6 * SR))
        x = amp * normalize(shaped, 1) * env
        mix[s:s + m, 0] += x * (1 - pan)
        mix[s:s + m, 1] += x * pan

    vowel_a = [(800, 120), (1150, 140), (2900, 300)]
    vowel_o = [(450, 100), (800, 120), (2830, 300)]
    # Три голоса — три фигуры: высокий, средний, низкий; аккорды ре дорийского по 8 долей.
    progression = [[62, 57, 50], [64, 60, 52], [65, 60, 53], [64, 59, 55], [62, 57, 50], [60, 55, 48], [62, 58, 53], [61, 57, 52]]
    span = beat * 8
    for i in range(int(dur / span)):
        notes = progression[i % len(progression)]
        for v, (note, pan) in enumerate(zip(notes, (0.25, 0.5, 0.75))):
            voice(note, i * span, span + 1.2, 0.13, pan, vowel_a if (i + v) % 2 == 0 else vowel_o)
    # Колокола: редкий мотив сверху.
    motif = [74, 72, 69, 74, 77, 76, 72, 69]
    time = 6.0
    for i, note in enumerate(motif * 2):
        bell(mix, note, time, 0.12, rng.uniform(0.3, 0.7), 1960 + i)
        time += beat * rng.choice([4, 6, 8])
        if time > dur - 6:
            break
    # Пульс литавры раз в такт.
    k = kick(int(0.8 * SR), 0.35)
    for b in range(0, int(dur / beat), 4):
        start = int(b * beat * SR)
        end = min(n, start + len(k))
        mix[start:end] += k[:end - start, None]
    for side in (0, 1):
        mix[:, side] = reverb(mix[:, side], 3.5, 0.35, 1970 + side)
    mix *= smooth_env(n, int(1.0 * SR), int(3 * SR))[:, None]
    return normalize(mix, 0.55)


def weaver_music():
    """Тема Ткача Миров (19.4): 112 уд/мин, 120 сек, три части — как три фазы. Ударные и бас-остинато в до миноре,
    «хор» гласных из темы Хора поверх, колокола-«нити»; в середине — тише, в конце — плотнее."""
    beat = 60 / 112
    dur = 120.0
    n = int(dur * SR)
    mix = np.zeros((n, 2))
    rng = np.random.default_rng(1990)
    k = kick(int(0.5 * SR), 0.95)
    for b in range(int(dur / beat)):
        t0 = b * beat
        section = 0 if t0 < 40 else 1 if t0 < 80 else 2
        start = int(t0 * SR)
        hit = b % 4 in (0, 2) if section != 1 else b % 4 == 0
        if section == 2 and b % 2 == 1 and b % 8 == 7:
            hit = True
        if hit:
            end = min(n, start + len(k))
            mix[start:end] += k[:end - start, None]
        if b % 4 in (1, 3) and section != 1:
            sn = snare(int(0.3 * SR), 0.4 if section == 0 else 0.5, rng)
            end = min(n, start + len(sn))
            mix[start:end, 0] += sn[:end - start]
            mix[start:end, 1] += sn[:end - start] * 0.9
    # Бас восьмыми: до — до — ми-бемоль — до — си-бемоль — до — ре-бемоль — соль.
    pattern = [36, 36, 39, 36, 34, 36, 37, 31]
    eighth = beat / 2
    for i in range(int(dur / eighth)):
        t0 = i * eighth
        if 40 <= t0 < 80 and i % 2 == 1:
            continue
        note = pattern[i % len(pattern)]
        start = int(t0 * SR)
        length = int(eighth * 0.9 * SR)
        t = np.arange(length) / SR
        f = midi(note)
        tone = np.sign(np.sin(2 * np.pi * f * t)) * 0.4 + np.sin(2 * np.pi * f * t) * 0.6
        tone = fft_filter(tone, lambda fr: 1 / (1 + (fr / 650) ** 2))
        env = np.exp(-t * 5) * smooth_env(length, int(0.004 * SR), int(0.02 * SR))
        end = min(n, start + length)
        mix[start:end] += (0.2 * tone * env)[:end - start, None]
    # Аккорды по 4 такта: до минор, ля-бемоль, ми-бемоль, си-бемоль; в финале — ре-бемоль (неаполитанский).
    chords = [[48, 51, 55], [44, 48, 51], [51, 55, 58], [46, 50, 53]]
    bar = beat * 4
    for i in range(int(dur / (bar * 2))):
        notes = chords[i % 4] if i * bar * 2 < 80 or i % 4 != 3 else [49, 53, 56]
        chord(mix, notes, i * bar * 2, bar * 2 + 0.3, 0.15, 1991 + i)
    # Колокола-нити: восходящие пятизвучия, во второй части — чаще.
    time = 2.0
    motif = [72, 75, 79, 82, 84, 82, 79, 75]
    i = 0
    while time < dur - 4:
        bell(mix, motif[i % len(motif)], time, 0.1, rng.uniform(0.2, 0.8), 2000 + i)
        time += beat * (2 if 40 <= time < 80 else 4)
        i += 1
    for side in (0, 1):
        mix[:, side] = reverb(mix[:, side], 2.2, 0.25, 2010 + side)
    mix *= smooth_env(n, int(0.05 * SR), int(2 * SR))[:, None]
    return normalize(mix, 0.6)


# ---------- Звуки мобов (моно: позиционные звуки Minecraft должны быть моно) ----------

def whisper(seed):
    """Шёпот: шум в полосе «шипящих» 1.6–5 кГц с двумя формантами, рваный на 4–7 «слогов»."""
    rng = np.random.default_rng(seed)
    dur = rng.uniform(1.5, 2.2)
    n = int(dur * SR)
    f1, f2 = rng.uniform(1800, 2400), rng.uniform(2900, 3600)
    noise = fft_filter(rng.standard_normal(n), lambda f: np.exp(-((f - f1) / 500) ** 2) + 0.8 * np.exp(-((f - f2) / 700) ** 2)
                       + 0.15 * np.exp(-((f - 900) / 300) ** 2))
    env = np.zeros(n)
    pos = int(0.05 * SR)
    for _ in range(rng.integers(4, 8)):
        length = int(rng.uniform(0.08, 0.22) * SR)
        if pos + length >= n:
            break
        env[pos:pos + length] = np.maximum(env[pos:pos + length], smooth_env(length, length // 3, length // 2) * rng.uniform(0.5, 1))
        pos += length + int(rng.uniform(0.03, 0.15) * SR)
    x = normalize(noise, 1) * env
    x = reverb(x, 0.7, 0.3, seed + 1)
    return normalize(x, 0.7)


def heartbeat(seed, pitch):
    """Пульс Опухоли: два глухих удара «тук-тук» с понижением тона и влажным хлюпом."""
    rng = np.random.default_rng(seed)
    n = int(1.1 * SR)
    x = np.zeros(n)
    for start, amp in ((0.0, 1.0), (0.27, 0.75)):
        s = int(start * SR)
        m = int(0.45 * SR)
        t = np.arange(m) / SR
        f = (70 * pitch) * np.exp(-t * 3.5) + 35 * pitch
        phase = 2 * np.pi * np.cumsum(f) / SR
        thump = np.sin(phase) * np.exp(-t / 0.11)
        squelch = fft_filter(rng.standard_normal(m), lambda fr: np.exp(-((fr - 380) / 180) ** 2)) * np.exp(-t / 0.06)
        x[s:s + m] += amp * (thump + 0.25 * normalize(squelch, 1))
    x = reverb(x, 0.5, 0.2, seed + 1)
    return normalize(x, 0.85)



# ---------- Звуки мода (веха «Арт», часть 7, п. 4.39): моно, короткие, у каждого — свой синтез ----------

def tl(dur):
    return np.arange(int(dur * SR)) / SR


def decay(n, seconds):
    return np.exp(-np.arange(n) / SR / max(1e-4, seconds))


def fm_bell(freq, dur, index=2.5, ratio=1.41, tail=0.6):
    t = tl(dur)
    env = np.exp(-t / tail)
    mod = np.sin(2 * np.pi * freq * ratio * t) * index * env
    return np.sin(2 * np.pi * freq * t + mod) * env


def noise(n, rng):
    return rng.standard_normal(n)


def band(x, lo, hi):
    return fft_filter(x, lambda f: ((f >= lo) & (f <= hi)).astype(float) * 1.0)


def lowpass(x, cut):
    return fft_filter(x, lambda f: 1 / (1 + (f / cut) ** 4))


def highpass(x, cut):
    return fft_filter(x, lambda f: 1 / (1 + (cut / np.maximum(f, 1)) ** 4))


def sweep_noise(dur, f0, f1, rng, width=0.6, steps=12):
    """Шум с полосой, которая плывёт от f0 к f1 (свист, «вжух»): кусочки с перекрёстным затуханием."""
    n = int(dur * SR)
    x = noise(n, rng)
    out = np.zeros(n)
    seg = n // steps
    for i in range(steps):
        c = f0 * (f1 / f0) ** (i / max(1, steps - 1))
        part = band(x, c * (1 - width / 2), c * (1 + width / 2))
        w = np.zeros(n)
        a, b = max(0, (i - 1) * seg), min(n, (i + 2) * seg)
        w[a:b] = np.hanning(b - a)
        out += part * w
    return out


def tone_sweep(dur, f0, f1, shape="sine"):
    t = tl(dur)
    f = f0 * (f1 / f0) ** (t / dur)
    ph = 2 * np.pi * np.cumsum(f) / SR
    return np.sin(ph) if shape == "sine" else 2 * ((ph / (2 * np.pi)) % 1) - 1


def place(buf, x, at):
    """Вставка куска с мягкими краями 1.5 мс: иначе резкое начало щёлкает (видно на спектрограмме полосой)."""
    x = x * smooth_env(len(x), int(0.0015 * SR), int(0.0015 * SR))
    i = int(at * SR)
    j = min(len(buf), i + len(x))
    buf[i:j] += x[:j - i]


def metal(freq, dur, rng, decay_s=0.5):
    """Металл: неравномерные призвуки (как у пластины), у верхних — быстрее затухание."""
    t = tl(dur)
    out = np.zeros_like(t)
    for k, r in enumerate((1.0, 2.76, 5.40, 8.93, 13.3)):
        out += np.sin(2 * np.pi * freq * r * t + rng.random() * 6) * np.exp(-t / (decay_s / (1 + k * 0.8))) / (1 + k)
    return out


def thud(dur, f0, f1):
    t = tl(dur)
    return tone_sweep(dur, f0, f1) * np.exp(-t / (dur * 0.25))


def finish(x, peak=0.8, verb=0.25, seed=1, room=0.6):
    """Мягкие края, реверберация с местом под хвост (иначе он обрывается щелчком) и плавное затухание в конце."""
    x = x * smooth_env(len(x), int(0.003 * SR), int(0.03 * SR))
    if verb:
        x = np.concatenate([x, np.zeros(int(room * 0.6 * SR))])
        x = reverb(x, room, verb, seed)
    x = x * smooth_env(len(x), 0, int(0.06 * SR))
    return normalize(x, peak)


SFX = {}


def sfx(name, variants=1):
    def reg(fn):
        SFX[name] = (fn, variants)
        return fn
    return reg


@sfx("block.crucible.bubble", 3)
def s_bubble(rng):
    buf = np.zeros(int(1.0 * SR))
    for _ in range(rng.integers(4, 8)):
        f = rng.uniform(320, 900)
        d = rng.uniform(0.04, 0.09)
        place(buf, tone_sweep(d, f, f * 1.35) * decay(int(d * SR), d / 3), rng.uniform(0, 0.85))
    buf += lowpass(noise(len(buf), rng), 400) * 0.08
    return finish(buf, 0.6, 0.2)


@sfx("block.crucible.craft")
def s_craft(rng):
    buf = np.zeros(int(1.6 * SR))
    place(buf, sweep_noise(0.5, 600, 3000, rng) * smooth_env(int(0.5 * SR), 2000, 15000) * 0.4, 0)
    for i, n in enumerate((72, 76, 79, 84)):
        place(buf, fm_bell(midi(n), 1.2, 1.8) * 0.5, 0.25 + i * 0.07)
    return finish(buf, 0.8, 0.35)


@sfx("block.crucible.flux")
def s_flux(rng):
    buf = np.zeros(int(1.2 * SR))
    place(buf, thud(0.5, 110, 40) * 0.9, 0)
    hiss = highpass(noise(int(1.1 * SR), rng), 2500) * np.exp(-tl(1.1) / 0.4) * 0.5
    place(buf, hiss, 0.02)
    place(buf, fm_bell(midi(49), 0.9, 4.0, 1.73) * 0.3, 0.05)
    return finish(buf, 0.8, 0.3)


@sfx("item.monocle.scan")
def s_scan(rng):
    buf = np.zeros(int(0.9 * SR))
    place(buf, tone_sweep(0.25, 900, 1800) * smooth_env(int(0.25 * SR), 500, 4000) * 0.4, 0)
    place(buf, fm_bell(midi(88), 0.7, 1.2, 2.0) * 0.5, 0.2)
    return finish(buf, 0.6, 0.3)


@sfx("research.unlock")
def s_unlock(rng):
    buf = np.zeros(int(2.0 * SR))
    scratch = band(noise(int(0.4 * SR), rng), 2000, 7000) * (0.5 + 0.5 * np.sign(np.sin(2 * np.pi * 14 * tl(0.4)))) * 0.25
    place(buf, scratch * smooth_env(len(scratch), 400, 4000), 0)
    for i, n in enumerate((67, 74, 79)):
        place(buf, fm_bell(midi(n), 1.6, 1.5) * 0.5, 0.35 + i * 0.12)
    return finish(buf, 0.8, 0.4, room=1.2)


@sfx("weave.place", 2)
def s_weave_place(rng):
    buf = np.zeros(int(0.5 * SR))
    place(buf, band(noise(int(0.02 * SR), rng), 800, 4000) * 0.8, 0)
    place(buf, fm_bell(midi(rng.integers(76, 84)), 0.4, 1.0, 3.0) * 0.35, 0.005)
    return finish(buf, 0.6, 0.15)


@sfx("weave.complete")
def s_weave_complete(rng):
    buf = np.zeros(int(2.2 * SR))
    for i, n in enumerate((60, 64, 67, 72, 76, 79)):
        place(buf, fm_bell(midi(n), 1.5, 1.4) * 0.45, i * 0.09)
    place(buf, sweep_noise(1.0, 2000, 6000, rng) * smooth_env(int(1.0 * SR), 20000, 20000) * 0.12, 0.3)
    return finish(buf, 0.8, 0.45, room=1.5)


@sfx("staff.cast", 3)
def s_cast(rng):
    """Каст (п. 4.55, слоями): щелчок печати и суб-толчок в начале, вжух вверх, тональный удар и звенящее
    восходящее арпеджио — каждый вариант со своей тоникой."""
    d = rng.uniform(0.45, 0.6)
    root = int(rng.integers(72, 78))
    buf = np.zeros(int((d + 0.9) * SR))
    place(buf, band(noise(int(0.012 * SR), rng), 1500, 7000) * np.exp(-tl(0.012) / 0.004) * 0.7, 0)
    place(buf, thud(0.16, 170, 60) * 0.55, 0)
    place(buf, sweep_noise(d, rng.uniform(300, 500), rng.uniform(2500, 4000), rng) * smooth_env(int(d * SR), 3000, 12000) * 0.55, 0.01)
    place(buf, fm_bell(midi(root), 0.6, 1.8, 2.0, 0.22) * 0.35, 0.02)
    for i, step in enumerate((12, 16, 19, 24)):
        place(buf, fm_bell(midi(root + step), 0.45, 0.8, 3.0, 0.16) * (0.16 - i * 0.025), 0.06 + i * 0.045)
    shimmer = sum(np.sin(2 * np.pi * midi(root + n) * tl(d)) for n in (12, 16, 19)) * np.exp(-tl(d) / 0.3) * 0.05
    place(buf, shimmer, 0.05)
    return finish(buf, 0.72, 0.24, room=0.8)


@sfx("staff.fizzle")
def s_fizzle(rng):
    buf = np.zeros(int(0.7 * SR))
    place(buf, thud(0.15, 220, 90) * 0.6, 0)
    crackle = np.zeros(int(0.5 * SR))
    for _ in range(25):
        crackle[rng.integers(0, len(crackle))] = rng.uniform(-1, 1)
    place(buf, highpass(crackle, 1500) * np.exp(-tl(0.5) / 0.2) * 3, 0.03)
    return finish(buf, 0.6, 0.1)


@sfx("ritual.start")
def s_ritual_start(rng):
    d = 2.5
    t = tl(d)
    f = 55 * 2 ** (t / d)
    x = sum(np.sin(2 * np.pi * np.cumsum(f * r) / SR) / (k + 1) for k, r in enumerate((1, 1.5, 2.01, 3.0)))
    x = x * smooth_env(len(t), int(1.5 * SR), int(0.4 * SR))
    x += sweep_noise(d, 200, 1200, rng) * smooth_env(len(t), int(2 * SR), int(0.3 * SR)) * 0.2
    return finish(x, 0.75, 0.4, room=1.5)


@sfx("ritual.success")
def s_ritual_success(rng):
    buf = np.zeros(int(3.0 * SR))
    for n in (48, 55, 60, 64, 67, 72):
        place(buf, fm_bell(midi(n), 2.6, 1.6, 1.41, 1.0) * 0.4, rng.uniform(0, 0.04))
    place(buf, thud(0.6, 90, 45) * 0.7, 0)
    return finish(buf, 0.85, 0.5, room=2.0)


@sfx("ritual.fail")
def s_ritual_fail(rng):
    buf = np.zeros(int(2.0 * SR))
    for n in (49, 50, 56, 61):
        place(buf, fm_bell(midi(n), 1.6, 4.5, 1.73, 0.5) * 0.4, 0)
    place(buf, lowpass(noise(int(1.2 * SR), rng), 900) * np.exp(-tl(1.2) / 0.35) * 0.7, 0)
    place(buf, thud(0.5, 70, 30), 0)
    return finish(buf, 0.85, 0.4, room=1.2)


@sfx("entity.aura_node.hum", 2)
def s_node_hum(rng):
    d = 3.0
    t = tl(d)
    f = midi(rng.choice((57, 60, 62)))
    x = sum(np.sin(2 * np.pi * f * r * t + rng.random() * 6) / (k + 1) for k, r in enumerate((1, 2, 3.01, 4.02)))
    x *= 0.7 + 0.3 * np.sin(2 * np.pi * 0.8 * t)
    x *= smooth_env(len(t), int(0.8 * SR), int(0.8 * SR))
    return finish(x, 0.45, 0.3, room=1.0)


@sfx("entity.aura_node.drain")
def s_node_drain(rng):
    d = 1.2
    x = tone_sweep(d, 900, 180) * smooth_env(int(d * SR), 2000, 20000) * 0.6
    x += sweep_noise(d, 3000, 400, rng) * smooth_env(int(d * SR), 2000, 20000) * 0.4
    return finish(x, 0.7, 0.3)


@sfx("corruption.spread", 2)
def s_spread(rng):
    buf = np.zeros(int(1.0 * SR))
    for _ in range(rng.integers(6, 11)):
        d = rng.uniform(0.03, 0.08)
        place(buf, lowpass(noise(int(d * SR), rng), rng.uniform(600, 1500)) * decay(int(d * SR), d / 3), rng.uniform(0, 0.9))
    place(buf, tone_sweep(0.6, 140, 60) * np.exp(-tl(0.6) / 0.2) * 0.4, 0)
    return finish(buf, 0.6, 0.25)


@sfx("corruption.breach")
def s_breach(rng):
    d = 3.0
    t = tl(d)
    x = lowpass(noise(len(t), rng), 160) * 2.5
    x += tone_sweep(d, 70, 35, "saw") * 0.4
    x *= smooth_env(len(t), int(0.6 * SR), int(1.2 * SR))
    x += highpass(noise(len(t), rng), 3000) * np.exp(-t / 0.5) * 0.25
    return finish(x, 0.9, 0.4, room=2.0)


@sfx("entity.golem.step", 3)
def s_golem_step(rng):
    buf = np.zeros(int(0.4 * SR))
    place(buf, thud(0.15, 160, 70) * 0.7, 0)
    place(buf, metal(rng.uniform(300, 420), 0.3, rng, 0.08) * 0.4, 0.005)
    return finish(buf, 0.55, 0.05)


@sfx("entity.golem.hurt", 2)
def s_golem_hurt(rng):
    buf = np.zeros(int(0.8 * SR))
    place(buf, metal(rng.uniform(220, 330), 0.8, rng, 0.35) * 0.8, 0)
    place(buf, band(noise(int(0.05 * SR), rng), 1500, 6000) * 0.5, 0)
    return finish(buf, 0.75, 0.15)


@sfx("entity.golem.death")
def s_golem_death(rng):
    buf = np.zeros(int(2.0 * SR))
    for i in range(6):
        place(buf, metal(rng.uniform(150, 400), 0.8, rng, 0.3) * 0.5, i * 0.18 + rng.uniform(0, 0.05))
    place(buf, tone_sweep(1.2, 600, 80) * np.exp(-tl(1.2) / 0.6) * 0.3, 0)
    place(buf, thud(0.6, 100, 35) * 0.8, 1.1)
    return finish(buf, 0.85, 0.25)


@sfx("entity.golem.activate")
def s_golem_activate(rng):
    d = 1.2
    t = tl(d)
    x = tone_sweep(d, 80, 420, "saw") * smooth_env(len(t), int(0.3 * SR), int(0.2 * SR)) * 0.3
    x = lowpass(x, 2500)
    buf = np.zeros(int(1.8 * SR))
    place(buf, x, 0)
    place(buf, fm_bell(midi(81), 0.8, 1.2) * 0.4, 1.0)
    return finish(buf, 0.7, 0.2)


@sfx("entity.corrupted_beast.ambient", 3)
def s_beast_ambient(rng):
    d = rng.uniform(0.8, 1.2)
    t = tl(d)
    f = rng.uniform(70, 95) * (1 + 0.15 * np.sin(np.pi * t / d))
    x = 2 * ((np.cumsum(f) / SR) % 1) - 1
    x *= 0.6 + 0.4 * np.sin(2 * np.pi * rng.uniform(25, 35) * t)
    x = fft_filter(x, lambda fr: np.exp(-((fr - 500) / 300) ** 2) + 0.6 * np.exp(-((fr - 1100) / 400) ** 2))
    x += lowpass(noise(len(t), rng), 700) * 0.4
    return finish(x * smooth_env(len(t), int(0.1 * SR), int(0.3 * SR)), 0.7, 0.15)


@sfx("entity.corrupted_beast.hurt", 2)
def s_beast_hurt(rng):
    d = 0.4
    t = tl(d)
    f = rng.uniform(160, 200) * (1 - 0.4 * t / d)
    x = 2 * ((np.cumsum(f) / SR) % 1) - 1
    x = fft_filter(x, lambda fr: np.exp(-((fr - 800) / 500) ** 2))
    return finish(x * np.exp(-t / 0.2), 0.75, 0.1)


@sfx("entity.corrupted_beast.death")
def s_beast_death(rng):
    d = 1.6
    t = tl(d)
    f = 120 * (1 - 0.6 * t / d)
    x = 2 * ((np.cumsum(f) / SR) % 1) - 1
    x *= 0.6 + 0.4 * np.sin(2 * np.pi * 18 * t)
    x = fft_filter(x, lambda fr: np.exp(-((fr - 600) / 400) ** 2))
    x += lowpass(noise(len(t), rng), 500) * 0.5 * np.exp(-t / 0.8)
    return finish(x * smooth_env(len(t), 2000, int(0.5 * SR)), 0.8, 0.25)


@sfx("entity.whisperer.hurt", 2)
def s_whisper_hurt(rng):
    d = 0.5
    t = tl(d)
    x = band(noise(len(t), rng), 1800, 6000) * np.exp(-t / 0.15)
    x += tone_sweep(d, 1400, 600) * np.exp(-t / 0.12) * 0.3
    return finish(x, 0.6, 0.35, room=1.0)


@sfx("entity.whisperer.death")
def s_whisper_death(rng):
    d = 1.6
    t = tl(d)
    x = sweep_noise(d, 5000, 800, rng) * smooth_env(len(t), 1000, int(0.8 * SR))
    x += tone_sweep(d, 900, 120) * np.exp(-t / 0.6) * 0.3
    return finish(x, 0.65, 0.5, room=1.5)


@sfx("entity.tumor.hurt", 2)
def s_tumor_hurt(rng):
    d = 0.35
    t = tl(d)
    x = lowpass(noise(len(t), rng), 900) * np.exp(-t / 0.08)
    x += tone_sweep(d, 260, 120) * np.exp(-t / 0.1) * 0.6
    return finish(x, 0.7, 0.1)


@sfx("entity.tumor.death")
def s_tumor_death(rng):
    buf = np.zeros(int(1.4 * SR))
    for i in range(5):
        d = 0.2
        place(buf, lowpass(noise(int(d * SR), rng), 700) * decay(int(d * SR), 0.06), i * 0.12)
    place(buf, thud(0.8, 120, 40) * 0.8, 0.5)
    return finish(buf, 0.8, 0.2)


@sfx("block.underside_portal.open")
def s_portal(rng):
    d = 2.2
    t = tl(d)
    x = sweep_noise(d, 300, 4000, rng) * smooth_env(len(t), int(1.6 * SR), int(0.5 * SR)) * 0.6
    x += sum(np.sin(2 * np.pi * midi(n) * t) for n in (62, 69, 74)) * smooth_env(len(t), int(1.8 * SR), int(0.3 * SR)) * 0.12
    buf = np.zeros(int(2.8 * SR))
    place(buf, x, 0)
    place(buf, thud(0.6, 80, 40) * 0.8, 2.1)
    return finish(buf, 0.85, 0.4, room=1.5)


@sfx("block.trap_rune.trigger")
def s_trap(rng):
    buf = np.zeros(int(0.7 * SR))
    place(buf, tone_sweep(0.25, 3000, 300) * np.exp(-tl(0.25) / 0.08) * 0.7, 0)
    place(buf, highpass(noise(int(0.15 * SR), rng), 2000) * np.exp(-tl(0.15) / 0.04) * 0.5, 0)
    return finish(buf, 0.75, 0.2)


@sfx("block.lock_pedestal.solve")
def s_lock(rng):
    buf = np.zeros(int(1.6 * SR))
    for i in range(3):
        place(buf, metal(rng.uniform(500, 700), 0.15, rng, 0.04) * 0.6, i * 0.09)
    place(buf, thud(0.3, 150, 60) * 0.6, 0.3)
    place(buf, fm_bell(midi(79), 1.0, 1.4) * 0.5, 0.4)
    return finish(buf, 0.75, 0.3)


@sfx("block.mirror.turn", 2)
def s_mirror(rng):
    d = 0.5
    t = tl(d)
    x = lowpass(noise(len(t), rng), 1200) * (0.6 + 0.4 * np.sign(np.sin(2 * np.pi * 22 * t)))
    return finish(x * smooth_env(len(t), 800, 6000), 0.6, 0.1)


@sfx("warp.whisper", 3)
def s_warp(rng):
    x = whisper(int(rng.integers(0, 10000)))
    x = np.concatenate([x, np.zeros(int(0.5 * SR))])
    t = np.arange(len(x)) / SR
    x += np.sin(2 * np.pi * rng.uniform(55, 70) * t) * 0.15 * smooth_env(len(t), int(0.5 * SR), int(0.8 * SR))
    return finish(x, 0.6, 0.6, room=2.5)


@sfx("block.focus_forge.imbue")
def s_forge(rng):
    buf = np.zeros(int(1.8 * SR))
    place(buf, metal(520, 1.2, rng, 0.6) * 0.7, 0)
    place(buf, sweep_noise(0.8, 1000, 5000, rng) * smooth_env(int(0.8 * SR), 8000, 15000) * 0.2, 0.1)
    for i, n in enumerate((79, 83, 86)):
        place(buf, fm_bell(midi(n), 1.0, 1.0) * 0.25, 0.3 + i * 0.08)
    return finish(buf, 0.8, 0.3)


@sfx("block.distiller.drip", 3)
def s_drip(rng):
    buf = np.zeros(int(0.6 * SR))
    f = rng.uniform(900, 1400)
    place(buf, tone_sweep(0.06, f, f * 1.8) * decay(int(0.06 * SR), 0.02), 0)
    return finish(buf, 0.5, 0.35, room=0.8)


# ---------- Отклик мира и интерфейс (п. 4.55) ----------

def crackle(dur, rng, count, lo=1200, hi=6000, tail=0.3):
    """Осыпь: редкие щелчки (камешки, искры), всё реже к концу."""
    x = np.zeros(int(dur * SR))
    for _ in range(count):
        i = int(len(x) * rng.random() ** 1.8)
        x[i] = rng.uniform(-1, 1)
    return band(x, lo, hi) * np.exp(-tl(dur) / tail) * 6


@sfx("fx.slam")
def s_slam(rng):
    """Удар Стража о землю: низкий удар-волна, гул камня, осыпь обломков и глухой отзвук."""
    buf = np.zeros(int(2.2 * SR))
    place(buf, thud(0.9, 95, 30) * 1.0, 0)
    place(buf, thud(0.25, 180, 70) * 0.5, 0)
    rumble = lowpass(noise(int(1.6 * SR), rng), 240) * np.exp(-tl(1.6) / 0.5) * 0.9
    place(buf, rumble * smooth_env(len(rumble), 200, 9000), 0.01)
    place(buf, band(noise(int(0.04 * SR), rng), 400, 3000) * np.exp(-tl(0.04) / 0.012) * 0.8, 0)
    place(buf, crackle(1.2, rng, 70, 900, 5000, 0.45) * 0.35, 0.06)
    place(buf, metal(62, 1.0, rng, 0.6) * 0.12, 0.02)
    return finish(buf, 0.9, 0.3, seed=11, room=1.6)


@sfx("fx.impact", 3)
def s_impact(rng):
    """Удар магическим оружием: хлёсткий щелчок, плотный удар и короткий звон с мерцанием."""
    buf = np.zeros(int(0.8 * SR))
    place(buf, band(noise(int(0.018 * SR), rng), 1200, 7500) * np.exp(-tl(0.018) / 0.005) * 0.9, 0)
    place(buf, thud(0.14, rng.uniform(170, 210), 70) * 0.7, 0)
    place(buf, sweep_noise(0.16, 4500, 1200, rng, 0.5, 6) * np.exp(-tl(0.16) / 0.06) * 0.35, 0.005)
    n = int(rng.integers(86, 93))
    place(buf, fm_bell(midi(n), 0.75, 2.2, 1.41, 0.14) * 0.3, 0.01)
    place(buf, fm_bell(midi(n + 7), 0.6, 1.0, 2.0, 0.1) * 0.12, 0.03)
    return finish(buf, 0.72, 0.15, room=0.5)


@sfx("fx.boss_death")
def s_boss_death(rng):
    """Гибель босса: глубокий удар, гул, рассыпающийся вниз каскад колокольчиков, рассеивающийся вихрь
    и тихий разрешающийся аккорд."""
    buf = np.zeros(int(4.2 * SR))
    place(buf, thud(1.2, 75, 26) * 1.0, 0)
    rumble = lowpass(noise(int(2.4 * SR), rng), 200) * np.exp(-tl(2.4) / 0.9) * 0.8
    place(buf, rumble * smooth_env(len(rumble), 300, 20000), 0.02)
    swirl = sweep_noise(2.6, 6000, 350, rng, 0.5, 16) * smooth_env(int(2.6 * SR), 9000, 40000) * 0.3
    place(buf, swirl, 0.1)
    for i, n in enumerate((88, 84, 81, 79, 76, 72, 69, 67, 64, 60)):
        place(buf, fm_bell(midi(n), 1.4, 1.6, 1.41, 0.5) * (0.32 - i * 0.018), 0.18 + i * 0.13 + rng.uniform(0, 0.03))
    pad = np.zeros(int(2.4 * SR))
    for n in (36, 43, 48, 55):
        pad += np.sin(2 * np.pi * midi(n) * tl(2.4) + rng.random() * 6) / (1 + (n - 36) / 12)
    place(buf, pad * smooth_env(len(pad), int(0.5 * SR), int(1.4 * SR)) * 0.22, 1.4)
    place(buf, crackle(1.5, rng, 90, 2000, 8000, 0.6) * 0.18, 0.1)
    return finish(buf, 0.9, 0.4, seed=17, room=2.2)


@sfx("ui.click", 2)
def s_ui_click(rng):
    """Кнопка: мягкий щелчок дерева по бумаге — короткий, сухой, без хвоста."""
    buf = np.zeros(int(0.12 * SR))
    place(buf, band(noise(int(0.006 * SR), rng), 1800, 6000) * np.exp(-tl(0.006) / 0.0018) * 0.8, 0)
    place(buf, thud(0.04, rng.uniform(620, 720), 330) * 0.45, 0.001)
    return finish(buf, 0.5, 0.06, room=0.15)


@sfx("ui.page", 2)
def s_ui_page(rng):
    """Перелистывание: шелест бумаги (шум с дрожащей громкостью, полоса плывёт вверх) и мягкий шлепок листа."""
    d = rng.uniform(0.24, 0.3)
    buf = np.zeros(int((d + 0.15) * SR))
    rustle = sweep_noise(d, 1600, 4200, rng, 0.8, 8)
    flutter = 0.55 + 0.45 * np.abs(lowpass(noise(len(rustle), rng), 40))
    flutter /= flutter.max()
    place(buf, rustle * flutter * smooth_env(len(rustle), int(0.06 * SR), int(0.1 * SR)) * 0.6, 0)
    place(buf, lowpass(noise(int(0.035 * SR), rng), 900) * np.exp(-tl(0.035) / 0.01) * 0.5, d - 0.02)
    return finish(buf, 0.45, 0.08, room=0.25)


@sfx("ui.open")
def s_ui_open(rng):
    """Журнал открывается: мягкий вжух, скрип кожи переплёта, глухой хлопок и тихий звон."""
    buf = np.zeros(int(1.35 * SR))
    place(buf, sweep_noise(0.32, 450, 1900, rng, 0.7, 8) * smooth_env(int(0.32 * SR), 4000, 6000) * 0.4, 0)
    creak = tone_sweep(0.12, 180, 140, "saw") * (0.6 + 0.4 * np.sin(2 * np.pi * 38 * tl(0.12)))
    place(buf, lowpass(creak, 1400) * smooth_env(len(creak), 400, 2000) * 0.12, 0.12)
    place(buf, thud(0.09, 150, 85) * 0.5, 0.26)
    place(buf, lowpass(noise(int(0.04 * SR), rng), 700) * np.exp(-tl(0.04) / 0.012) * 0.4, 0.26)
    place(buf, fm_bell(midi(83), 1.0, 0.6, 2.0, 0.25) * 0.1, 0.3)
    return finish(buf, 0.5, 0.12, room=0.35)


# --- Существа мира (п. 4.75) ---

@sfx("entity.ether_moth.hurt", 2)
def s_moth_hurt(rng):
    buf = np.zeros(int(0.35 * SR))
    for i in range(4):  # трепет крыльев и тонкий писк
        place(buf, band(noise(int(0.03 * SR), rng), 900, 3000) * 0.5 * np.exp(-np.arange(int(0.03 * SR)) / SR / 0.01), i * 0.035)
    place(buf, tone_sweep(0.12, 2600, 1900) * np.exp(-tl(0.12) / 0.05) * 0.25, 0.02)
    return finish(buf, 0.45, 0.1)


@sfx("entity.ether_moth.death")
def s_moth_death(rng):
    d = 0.8
    buf = np.zeros(int(d * SR))
    for i in range(9):  # затихающий трепет и звёздная пыль
        place(buf, band(noise(int(0.03 * SR), rng), 800, 2600) * 0.45 * (1 - i / 10), i * 0.05)
    place(buf, fm_bell(midi(96), 0.6, 0.8, tail=0.25) * 0.15, 0.1)
    place(buf, fm_bell(midi(91), 0.6, 0.8, tail=0.25) * 0.12, 0.25)
    return finish(buf, 0.45, 0.25, room=1.0)


@sfx("entity.shardback.ambient", 3)
def s_shardback_ambient(rng):
    d = 1.4
    buf = np.zeros(int(d * SR))
    f = rng.uniform(70, 95)
    place(buf, lowpass(tone_sweep(0.5, f, f * 0.8, "saw"), 400) * np.exp(-tl(0.5) / 0.3) * 0.5, 0)  # ворчание
    for i in range(3):  # звон друзы
        place(buf, fm_bell(midi(int(rng.integers(84, 96))), 0.9, 1.0, 2.0, 0.35) * 0.12, 0.3 + i * 0.12 + rng.uniform(0, 0.05))
    return finish(buf, 0.55, 0.25)


@sfx("entity.shardback.hurt", 2)
def s_shardback_hurt(rng):
    buf = np.zeros(int(0.5 * SR))
    place(buf, thud(0.12, 220, 90) * 0.6, 0)
    place(buf, band(noise(int(0.06 * SR), rng), 2000, 7000) * 0.35 * np.exp(-np.arange(int(0.06 * SR)) / SR / 0.02), 0)
    place(buf, fm_bell(midi(int(rng.integers(86, 92))), 0.4, 1.5, 2.6, 0.12) * 0.18, 0.01)
    return finish(buf, 0.7, 0.12)


@sfx("entity.shardback.death")
def s_shardback_death(rng):
    buf = np.zeros(int(1.6 * SR))
    place(buf, lowpass(tone_sweep(0.8, 90, 45, "saw"), 300) * np.exp(-tl(0.8) / 0.4) * 0.6, 0)
    for i in range(7):  # кристаллы осыпаются
        place(buf, fm_bell(midi(int(rng.integers(80, 98))), 0.6, 1.2, 2.2, 0.2) * 0.14, 0.2 + i * 0.09 + rng.uniform(0, 0.04))
    place(buf, thud(0.4, 120, 50) * 0.6, 0.6)
    return finish(buf, 0.75, 0.25)


@sfx("entity.shardback.hide")
def s_shardback_hide(rng):
    buf = np.zeros(int(0.5 * SR))
    place(buf, thud(0.2, 180, 70) * 0.7, 0)  # панцирь ложится на камень
    place(buf, band(noise(int(0.08 * SR), rng), 300, 1500) * 0.4 * np.exp(-np.arange(int(0.08 * SR)) / SR / 0.03), 0.005)
    place(buf, fm_bell(midi(88), 0.4, 1.0, 2.0, 0.15) * 0.1, 0.03)
    return finish(buf, 0.65, 0.08)


@sfx("entity.storm_wisp.ambient", 3)
def s_wisp_ambient(rng):
    d = 1.5
    t = tl(d)
    x = lowpass(noise(len(t), rng), 220) * 0.6 * smooth_env(len(t), int(0.3 * SR), int(0.5 * SR))  # гул тучи
    buf = np.zeros(len(t))
    place(buf, x, 0)
    for _ in range(int(rng.integers(3, 7))):  # потрескивание
        n = int(rng.uniform(0.004, 0.012) * SR)
        place(buf, highpass(noise(n, rng), 2500) * rng.uniform(0.2, 0.5), rng.uniform(0.1, d - 0.1))
    return finish(buf, 0.5, 0.2)


@sfx("entity.storm_wisp.charge")
def s_wisp_charge(rng):
    d = 1.0
    t = tl(d)
    x = tone_sweep(d, 120, 900, "saw") * 0.18 * smooth_env(len(t), int(0.6 * SR), int(0.05 * SR))
    x = band(x, 80, 3000)
    buf = np.zeros(int(1.1 * SR))
    place(buf, x, 0)
    for i in range(14):  # треск чаще к концу
        at = d * (1 - (1 - i / 14) ** 2)
        place(buf, highpass(noise(int(0.006 * SR), rng), 3000) * 0.3, min(at, d - 0.01))
    return finish(buf, 0.6, 0.12)


@sfx("entity.storm_wisp.zap", 2)
def s_wisp_zap(rng):
    buf = np.zeros(int(1.2 * SR))
    crack = highpass(noise(int(0.05 * SR), rng), 1500) * np.exp(-np.arange(int(0.05 * SR)) / SR / 0.012)
    place(buf, crack * 0.9, 0)  # хлёсткий щелчок
    place(buf, lowpass(noise(int(0.9 * SR), rng), 260) * np.exp(-tl(0.9) / 0.3) * 0.9, 0.02)  # раскат
    place(buf, thud(0.3, 90, 40) * 0.5, 0.01)
    return finish(buf, 0.85, 0.3, room=1.2)


@sfx("entity.storm_wisp.hurt", 2)
def s_wisp_hurt(rng):
    buf = np.zeros(int(0.4 * SR))
    place(buf, highpass(noise(int(0.04 * SR), rng), 2500) * 0.5, 0)
    place(buf, lowpass(noise(int(0.3 * SR), rng), 300) * np.exp(-tl(0.3) / 0.1) * 0.6, 0.01)
    return finish(buf, 0.65, 0.12)


@sfx("entity.storm_wisp.death")
def s_wisp_death(rng):
    buf = np.zeros(int(1.8 * SR))
    for i in range(5):  # разряд во все стороны
        place(buf, highpass(noise(int(0.04 * SR), rng), 1500) * 0.6 * np.exp(-np.arange(int(0.04 * SR)) / SR / 0.01), i * 0.06)
    place(buf, lowpass(noise(int(1.4 * SR), rng), 200) * np.exp(-tl(1.4) / 0.5) * 0.8, 0.05)
    place(buf, sweep_noise(1.0, 3000, 400, rng) * smooth_env(int(1.0 * SR), 2000, int(0.5 * SR)) * 0.3, 0.1)
    return finish(buf, 0.8, 0.35, room=1.5)


@sfx("entity.grove_keeper.ambient", 3)
def s_keeper_ambient(rng):
    d = 1.6
    t = tl(d)
    f = rng.uniform(55, 75) * (1 + 0.08 * np.sin(2 * np.pi * 1.3 * t))
    x = 2 * ((np.cumsum(f) / SR) % 1) - 1  # скрип ствола
    x *= 0.5 + 0.5 * (np.sin(2 * np.pi * rng.uniform(18, 26) * t) > 0)
    x = band(x, 120, 1400) * smooth_env(len(t), int(0.25 * SR), int(0.5 * SR)) * 0.5
    x += lowpass(noise(len(t), rng), 300) * 0.15  # шелест кроны
    return finish(x, 0.6, 0.3)


@sfx("entity.grove_keeper.hurt", 2)
def s_keeper_hurt(rng):
    buf = np.zeros(int(0.6 * SR))
    place(buf, band(noise(int(0.05 * SR), rng), 500, 4000) * 0.7 * np.exp(-np.arange(int(0.05 * SR)) / SR / 0.015), 0)  # треск коры
    place(buf, thud(0.25, 140, 60) * 0.6, 0)
    place(buf, band(noise(int(0.4 * SR), rng), 2000, 7000) * np.exp(-tl(0.4) / 0.15) * 0.15, 0.05)  # листва
    return finish(buf, 0.75, 0.15)


@sfx("entity.grove_keeper.death")
def s_keeper_death(rng):
    d = 2.4
    buf = np.zeros(int(d * SR))
    t = tl(1.4)
    f = 90 * (1 - 0.5 * t / 1.4)
    x = 2 * ((np.cumsum(f) / SR) % 1) - 1
    place(buf, band(x, 100, 1200) * smooth_env(len(t), 3000, int(0.4 * SR)) * 0.45, 0)  # долгий скрип падения
    for i in range(5):
        place(buf, band(noise(int(0.04 * SR), rng), 400, 3000) * 0.4, 0.3 + i * 0.2 + rng.uniform(0, 0.05))
    place(buf, thud(0.7, 80, 30) * 0.9, 1.45)  # удар о землю
    place(buf, band(noise(int(0.8 * SR), rng), 2000, 8000) * np.exp(-tl(0.8) / 0.3) * 0.2, 1.45)
    return finish(buf, 0.85, 0.3)


@sfx("entity.grove_keeper.snare")
def s_keeper_snare(rng):
    d = 0.9
    buf = np.zeros(int(d * SR))
    place(buf, thud(0.3, 110, 45) * 0.6, 0)
    for i in range(8):  # корни рвут землю
        place(buf, band(noise(int(0.05 * SR), rng), 300, 2500) * 0.4, 0.05 + i * 0.07 + rng.uniform(0, 0.03))
    return finish(buf, 0.7, 0.15)


@sfx("entity.void_ray.ambient", 3)
def s_ray_ambient(rng):
    d = 2.6
    t = tl(d)
    f0 = rng.uniform(150, 220)
    f = f0 * (1 + 0.35 * np.sin(np.pi * t / d)) * (1 + 0.02 * np.sin(2 * np.pi * 5 * t))
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) + 0.3 * np.sin(4 * np.pi * np.cumsum(f) / SR)  # протяжный зов
    x *= smooth_env(len(t), int(0.6 * SR), int(0.9 * SR)) * 0.4
    return finish(x, 0.55, 0.5, room=2.0)


@sfx("entity.void_ray.hurt", 2)
def s_ray_hurt(rng):
    d = 0.6
    t = tl(d)
    x = tone_sweep(d, 520, 260) * np.exp(-t / 0.2) * 0.5
    x += band(noise(len(t), rng), 600, 2500) * np.exp(-t / 0.08) * 0.3
    return finish(x, 0.65, 0.3, room=1.2)


@sfx("entity.void_ray.death")
def s_ray_death(rng):
    d = 2.2
    t = tl(d)
    x = tone_sweep(d, 300, 70) * smooth_env(len(t), 1500, int(1.0 * SR)) * 0.5
    x += sweep_noise(d, 1500, 200, rng) * smooth_env(len(t), 1500, int(1.0 * SR)) * 0.2
    return finish(x, 0.7, 0.5, room=2.0)


@sfx("entity.void_ray.dive")
def s_ray_dive(rng):
    d = 1.0
    t = tl(d)
    x = sweep_noise(d, 400, 2600, rng) * smooth_env(len(t), int(0.2 * SR), int(0.3 * SR)) * 0.6  # нарастающий свист
    x += tone_sweep(d, 180, 120) * smooth_env(len(t), int(0.1 * SR), int(0.4 * SR)) * 0.25
    return finish(x, 0.6, 0.25)


SUBTITLES = {
    "block.crucible.bubble": ("Тигель булькает", "Crucible bubbles"),
    "block.crucible.craft": ("Тигель создаёт предмет", "Crucible crafts"),
    "block.crucible.flux": ("Тигель выплёскивает Скверну", "Crucible spills blight"),
    "item.monocle.scan": ("Монокль изучает", "Monocle scans"),
    "research.unlock": ("Запись изучена", "Research completed"),
    "weave.place": ("Нить вплетена", "Thread woven"),
    "weave.complete": ("Плетение завершено", "Weaving complete"),
    "staff.cast": ("Посох творит печать", "Staff casts"),
    "staff.fizzle": ("Посох даёт осечку", "Staff fizzles"),
    "ritual.start": ("Ритуал начинается", "Ritual begins"),
    "ritual.success": ("Ритуал завершён", "Ritual completes"),
    "ritual.fail": ("Ритуал срывается", "Ritual fails"),
    "entity.aura_node.hum": ("Узел силы гудит", "Aura node hums"),
    "entity.aura_node.drain": ("Из узла тянут силу", "Aura node drained"),
    "corruption.spread": ("Скверна расползается", "Blight spreads"),
    "corruption.breach": ("Открывается Прорыв", "Breach opens"),
    "entity.golem.step": ("Шаги голема", "Golem steps"),
    "entity.golem.hurt": ("Голем получает удар", "Golem hurts"),
    "entity.golem.death": ("Голем рассыпается", "Golem breaks"),
    "entity.golem.activate": ("Голем пробуждается", "Golem awakens"),
    "entity.corrupted_beast.ambient": ("Порченый зверь рычит", "Corrupted Beast growls"),
    "entity.corrupted_beast.hurt": ("Порченый зверь ранен", "Corrupted Beast hurts"),
    "entity.corrupted_beast.death": ("Порченый зверь гибнет", "Corrupted Beast dies"),
    "entity.whisperer.hurt": ("Шепчущий шипит", "Whisperer hisses"),
    "entity.whisperer.death": ("Шепчущий рассеивается", "Whisperer fades"),
    "entity.tumor.hurt": ("Опухоль хлюпает", "Tumor squelches"),
    "entity.tumor.death": ("Опухоль лопается", "Tumor bursts"),
    "entity.ether_moth.hurt": ("Мотылёк трепещет", "Ether Moth flutters"),
    "entity.ether_moth.death": ("Мотылёк гаснет", "Ether Moth fades"),
    "entity.shardback.ambient": ("Друзник позванивает", "Shardback chimes"),
    "entity.shardback.hurt": ("Друзник ранен", "Shardback hurts"),
    "entity.shardback.death": ("Друзник рассыпается", "Shardback shatters"),
    "entity.shardback.hide": ("Друзник прячется в панцирь", "Shardback hides"),
    "entity.storm_wisp.ambient": ("Грозовик потрескивает", "Storm Wisp crackles"),
    "entity.storm_wisp.charge": ("Грозовик заряжается", "Storm Wisp charges"),
    "entity.storm_wisp.zap": ("Грозовик бьёт молнией", "Storm Wisp strikes"),
    "entity.storm_wisp.hurt": ("Грозовик ранен", "Storm Wisp hurts"),
    "entity.storm_wisp.death": ("Грозовик разряжается", "Storm Wisp discharges"),
    "entity.grove_keeper.ambient": ("Хранитель рощи скрипит", "Grove Keeper creaks"),
    "entity.grove_keeper.hurt": ("Хранитель рощи ранен", "Grove Keeper hurts"),
    "entity.grove_keeper.death": ("Хранитель рощи падает", "Grove Keeper falls"),
    "entity.grove_keeper.snare": ("Корни рвутся из земли", "Roots burst from the ground"),
    "entity.void_ray.ambient": ("Скат зовёт", "Void Ray calls"),
    "entity.void_ray.hurt": ("Скат ранен", "Void Ray hurts"),
    "entity.void_ray.death": ("Скат гибнет", "Void Ray dies"),
    "entity.void_ray.dive": ("Скат пикирует", "Void Ray dives"),
    "block.underside_portal.open": ("Портал Изнанки гудит", "Underside portal hums"),
    "block.trap_rune.trigger": ("Руна-ловушка срабатывает", "Trap rune triggers"),
    "block.lock_pedestal.solve": ("Замок открывается", "Lock opens"),
    "block.mirror.turn": ("Зеркало поворачивается", "Mirror turns"),
    "warp.whisper": ("Шёпот за спиной", "Whisper behind you"),
    "block.focus_forge.imbue": ("Кузня закаляет печать", "Focus Forge imbues"),
    "block.distiller.drip": ("Дистиллятор капает", "Distiller drips"),
    "fx.slam": ("Земля содрогается", "Ground shakes"),
    "fx.impact": ("Удар зачарованным оружием", "Enchanted weapon strikes"),
    "fx.boss_death": ("Могучее существо гибнет", "Mighty creature perishes"),
    # звуки интерфейса — без субтитров, как и у ванильных кнопок
    "ui.click": None,
    "ui.page": None,
    "ui.open": None,
}


def sfx_file(name, v):
    return f"sfx/{name.split('.')[0]}/{name.split('.', 1)[1].replace('.', '_')}{v + 1}"


def sfx_sounds(ffmpeg):
    """Пишет звуки SFX, их записи в sounds.json и субтитры в ru_ru/en_us (новые ключи — в конец файла)."""
    assert set(SFX) == set(SUBTITLES), set(SFX) ^ set(SUBTITLES)
    for name, (fn, variants) in SFX.items():
        for v in range(variants):
            rng = np.random.default_rng(sum(map(ord, name)) * 7 + v * 131)
            encode(ffmpeg, fn(rng), OUT / (sfx_file(name, v) + ".ogg"), 5)
    sounds_json = OUT.parent / "sounds.json"
    sounds = json.loads(sounds_json.read_text(encoding="utf-8"))
    for name, (fn, variants) in SFX.items():
        entry = {"sounds": [f"arcanum:{sfx_file(name, v)}" for v in range(variants)]}
        if SUBTITLES[name] is not None:
            entry = {"subtitle": f"subtitles.arcanum.{name}", **entry}
        sounds[name] = entry
    sounds_json.write_text(json.dumps(sounds, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    for lang, idx in (("ru_ru", 0), ("en_us", 1)):
        path = OUT.parent / "lang" / f"{lang}.json"
        text = path.read_bytes().decode("utf-8")
        have = json.loads(text)
        new = [f'  "subtitles.arcanum.{n}": {json.dumps(s[idx], ensure_ascii=False)}' for n, s in SUBTITLES.items()
               if s is not None and f"subtitles.arcanum.{n}" not in have]
        if not new:
            continue
        end = text.rstrip().rfind("}")
        body = text[:end].rstrip()
        if not body.endswith(","):
            body += ","
        path.write_bytes((body + "\n\n" + ",\n".join(new) + "\n}\n").encode("utf-8"))


def main():
    ffmpeg = find_ffmpeg()
    if not OUT.parent.exists():
        sys.exit("Запускайте из папки mod: нет " + str(OUT.parent))
    encode(ffmpeg, wasteland_music(), OUT / "music" / "blight_wasteland.ogg", 4)
    encode(ffmpeg, guardian_music(), OUT / "music" / "threshold_guardian.ogg", 4)
    encode(ffmpeg, mother_music(), OUT / "music" / "mother_of_slime.ogg", 4)
    encode(ffmpeg, choir_music(), OUT / "music" / "silent_choir.ogg", 4)
    encode(ffmpeg, weaver_music(), OUT / "music" / "world_weaver.ogg", 4)
    for i in range(3):
        encode(ffmpeg, whisper(1740 + i * 7), OUT / "entity" / "whisperer" / f"whisper{i + 1}.ogg", 5)
    for i, pitch in enumerate((1.0, 0.85)):
        encode(ffmpeg, heartbeat(1760 + i * 7, pitch), OUT / "entity" / "tumor" / f"pulse{i + 1}.ogg", 5)
    sfx_sounds(ffmpeg)


if __name__ == "__main__":
    main()
