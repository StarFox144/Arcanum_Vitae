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
from concurrent.futures import ProcessPoolExecutor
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


# Запись файлов (п. 4.166): после мастеринга выше 10 кГц в звуках почти пусто, поэтому хватает 24 кГц с качеством 4 — это на 40 % легче.
# Кольца (.loop и ветер ковра) остаются на 44,1 кГц: пересчёт частоты смял бы края, и на стыке был бы щелчок.
SFX_Q = MUSIC_Q = 4
RATE = 24000
RINGS = (".loop", "carpet.wind")


def encode(ffmpeg, data, target, quality, rate=RATE):
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "in.wav"
        write_wav(wav, data)
        subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", str(wav), "-ar", str(rate), "-c:a", "libvorbis", "-q:a", str(quality),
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


def hive_music():
    """Тема Королевы Улья (п. 4.125): 6/8, 100 уд/мин по четверти с точкой, ре дорийский. Гудящий бас-рой, щипковый
    наигрыш по шести долям, бубен; вторая часть реже, третья — плотнее, с пением матки поверх."""
    e = 0.2                                      # восьмая
    bar, bars = e * 6, 72
    dur = bar * bars
    n = int(dur * SR)
    out = np.zeros((n, 2))
    rng = np.random.default_rng(4125)
    k = kick(int(0.4 * SR), 0.85)

    def put(x, at, amp, pan=0.5):
        s = int(at * SR)
        end = min(n, s + len(x))
        if end > s:
            out[s:end, 0] += x[:end - s] * amp * (1 - pan) * 2
            out[s:end, 1] += x[:end - s] * amp * pan * 2
    prog = [(38, (62, 65, 69, 72)), (36, (60, 64, 67, 72)), (43, (59, 62, 67, 71)), (34, (58, 62, 65, 70))]      # ре минор, до, соль, си-бемоль
    riffs = ((0, 1, 2, 3, 2, 1), (0, 2, 1, 3, 1, 2), (3, 2, 1, 2, 0, 1), (0, 1, 3, 2, 3, 1))
    shake = normalize(band(noise(int(0.07 * SR), rng), 5000, 11000), 1) * decay(int(0.07 * SR), 0.02)
    strings = {}
    for b in range(bars):
        sect, t0 = b // 24, b * bar
        root, notes = prog[b // 2 % 4]
        for i in range(6):                                                   # ударные
            t = t0 + i * e
            if i == 0 or i == 3 and sect != 1 or sect == 2 and i == 5 and b % 2:
                put(k, t, 1.0)
            if sect != 1 and i == 3 or sect == 2 and i in (2, 5) and b % 4 == 3:
                put(snare(int(0.25 * SR), 0.36, rng), t, 1.0)
            put(shake, t, 0.10 if i in (0, 3) else 0.055, 0.65)
        ln = int(bar * SR)                                                   # бас: рой гудит на основном тоне, дрожит шестнадцатыми
        tt = np.arange(ln) / SR
        f = midi(root)
        saw = sum(np.sin(2 * np.pi * f * h * tt + 0.3 * h) / h for h in range(1, 9)) + 0.6 * sum(np.sin(2 * np.pi * f * 1.006 * h * tt) / h for h in range(1, 7))
        trem = 0.45 + 0.55 * np.abs(np.sin(np.pi * tt / (e / 2)))
        put(lowpass(saw, 750) * trem * smooth_env(ln, int(0.01 * SR), int(0.03 * SR)), t0, 0.085 if sect != 1 else 0.05)
        riff = riffs[(b + b // 8) % 4]
        for i in range(6):                                                   # наигрыш
            m = notes[riff[i]] + (12 if sect == 2 or b % 8 >= 6 else 0)
            if sect == 1 and i in (1, 4):
                continue
            if m not in strings:
                strings[m] = pluck(midi(m), 1.0, rng, 0.75, 0.4)
            put(strings[m], t0 + i * e, 0.17 if i in (0, 3) else 0.12, 0.32 + 0.07 * i)
        if b % 2 == 0:
            chord(out, [x - 12 for x in notes[:3]], t0, bar * 2 + 0.3, 0.12 if sect != 1 else 0.17, 4200 + b)
        if sect >= 1 and b % 4 == 0:                                         # пение матки: длинная нота и четыре коротких
            lead = notes[2 if b % 8 else 3]
            for d, at in ((bar * 0.95, 0), (e * 0.8, bar), (e * 0.8, bar + e), (e * 0.8, bar + 2 * e), (e * 1.9, bar + 3 * e)):
                m = int(d * SR)
                v = pad_voice(midi(lead), m, np.full(m, 0.55), rng) * smooth_env(m, int(0.03 * SR), int(0.05 * SR)) * (0.75 + 0.25 * np.sin(2 * np.pi * 6 * np.arange(m) / SR))
                put(v, t0 + at, 0.055 if sect == 1 else 0.075, 0.45)
    for side in (0, 1):
        out[:, side] = reverb(out[:, side], 1.8, 0.2, 4130 + side)
    out *= smooth_env(n, int(0.02 * SR), int(0.8 * SR))[:, None]
    return normalize(out, 0.6)


def mage_music():
    """Тема Безумного мага (п. 4.140): вальс на 3/4, ре минор с пониженной второй ступенью. Расстроенная шарманка-орган
    ведёт хромоногий мотив, бас и щипки — «ум-па-па», третья часть быстрее дышит и сбивается на лишнюю долю."""
    q = 60 / 148
    bar, bars = q * 3, 96
    dur = bar * bars
    n = int(dur * SR)
    out = np.zeros((n, 2))
    rng = np.random.default_rng(4140)
    k = kick(int(0.45 * SR), 0.7)
    cache = {}

    def put(x, at, amp, pan=0.5):
        a = int(at * SR)
        end = min(n, a + len(x))
        if a >= 0 and end > a:
            out[a:end, 0] += x[:end - a] * amp * (1 - pan) * 2
            out[a:end, 1] += x[:end - a] * amp * pan * 2

    def pipe(note, length, bright=6):
        """Труба шарманки: нечётные гармоники, лёгкая расстройка и дрожь мехов."""
        key = (note, round(length, 3), bright)
        if key not in cache:
            m = int(length * SR)
            t = np.arange(m) / SR
            f = midi(note)
            ph = 2 * np.pi * f * t + 0.35 * np.sin(2 * np.pi * 5.1 * t)
            x = sum(np.sin(ph * h) / h ** 1.6 for h in range(1, bright + 1)) + 0.5 * sum(np.sin(ph * 1.007 * h) / h ** 1.6 for h in range(1, bright, 2))
            cache[key] = x * smooth_env(m, int(0.02 * SR), int(0.06 * SR))
        return cache[key]

    def pick(note):
        if note not in cache:
            cache[note] = pluck(midi(note), 0.9, rng, 0.7, 0.32)
        return cache[note]
    # ре минор — ми-бемоль — ре минор — ля: чужая вторая ступень и делает вальс кривым
    prog = [(38, (57, 62, 65)), (39, (58, 63, 67)), (38, (57, 62, 65)), (33, (57, 61, 64)), (43, (58, 62, 67)), (39, (58, 63, 67)), (33, (55, 61, 64)), (38, (57, 62, 65))]
    # мотив: доля в такте, длина, нота
    tune_a = [[(0, 2, 74), (2, 1, 77)], [(0, 1.5, 75), (1.5, 0.5, 74), (2, 1, 70)], [(0, 1, 69), (1, 1, 74), (2, 1, 73)], [(0, 3, 69)],
              [(0, 1, 70), (1, 1, 74), (2, 1, 79)], [(0, 1.5, 78), (1.5, 0.5, 79), (2, 1, 75)], [(0, 1, 73), (1, 1, 76), (2, 1, 73)], [(0, 2.5, 74)]]
    tune_b = [[(0, 0.5, 74), (0.5, 0.5, 77), (1, 0.5, 81), (1.5, 0.5, 77), (2, 1, 74)], [(0, 0.5, 75), (0.5, 0.5, 79), (1, 0.5, 82), (1.5, 0.5, 79), (2, 1, 75)],
              [(0, 1, 81), (1, 0.5, 80), (1.5, 0.5, 81), (2, 1, 77)], [(0, 1, 76), (1, 1, 73), (2, 1, 69)],
              [(0, 0.5, 70), (0.5, 0.5, 74), (1, 0.5, 79), (1.5, 0.5, 74), (2, 1, 70)], [(0, 1.5, 75), (1.5, 1.5, 78)], [(0, 1, 76), (1, 0.5, 79), (1.5, 0.5, 76), (2, 1, 73)], [(0, 2.5, 74)]]
    for b in range(bars):
        sect, t0 = b // 24 % 4, b * bar                              # 0 — тема, 1 — с ударными, 2 — тихая середина, 3 — полный ход
        root, notes = prog[b % 8]
        put(pipe(root, q * (2.6 if sect == 2 else 0.95), 5), t0, 0.15 if sect != 2 else 0.1)
        if sect != 2 and b % 8 in (3, 7):
            put(pipe(root + 7, q * 0.9, 5), t0 + 2 * q, 0.10)
        for i in (1, 2):                                             # «па-па»
            at = t0 + i * q + (0.05 if b % 4 == 2 and i == 2 else 0)  # хромает
            for j, m in enumerate(notes):
                put(pick(m), at + 0.012 * j, 0.10 if sect != 2 else 0.06, 0.3 + 0.2 * j)
        if sect in (1, 3):
            put(k, t0, 0.8)
            put(snare(int(0.2 * SR), 0.2, rng), t0 + q, 0.7, 0.6)
            put(snare(int(0.2 * SR), 0.16, rng), t0 + 2 * q, 0.7, 0.6)
            if b % 8 == 7:
                for i in range(3):
                    put(k, t0 + (1.5 + 0.5 * i) * q, 0.5 + 0.1 * i)
        line = (tune_b if sect == 3 or sect == 1 and b % 16 >= 8 else tune_a)[b % 8]
        for at, length, m in line:
            if sect == 2:
                put(fm_bell(midi(m), 2.0, 1.3, 2.0, 0.8), t0 + at * q, 0.075, 0.62)
            else:
                put(pipe(m, length * q * 0.96, 7), t0 + at * q, 0.062 if sect != 3 else 0.075, 0.44)
                if sect == 3:
                    put(pipe(m - 12, length * q * 0.96, 4), t0 + at * q, 0.05, 0.58)
        if b % 4 == 0:
            chord(out, [x - 12 for x in notes], t0, bar * 4 + 0.4, 0.10 if sect != 2 else 0.17, 4300 + b)
    for side in (0, 1):
        out[:, side] = reverb(out[:, side], 2.2, 0.24, 4150 + side)
    out *= smooth_env(n, int(0.02 * SR), int(0.8 * SR))[:, None]
    return normalize(out, 0.6)


# ---------- Звуки мобов (моно: позиционные звуки Minecraft должны быть моно) ----------


# ---------- Спокойная музыка краёв и пластинки (п. 4.127) ----------

class Score:
    """Стереопартитура: ноты кладутся по времени в секундах, в конце — эхо и зал."""

    def __init__(self, seconds, seed):
        self.n = int(seconds * SR)
        self.out = np.zeros((self.n, 2))
        self.rng = np.random.default_rng(seed)
        self.seed = seed
        self.cache = {}

    def put(self, x, at, amp, pan=0.5):
        s = int(at * SR)
        end = min(self.n, s + len(x))
        if 0 <= s < end:
            self.out[s:end, 0] += x[:end - s] * amp * np.sqrt(1 - pan) * 1.41
            self.out[s:end, 1] += x[:end - s] * amp * np.sqrt(pan) * 1.41

    def play(self, inst, note, at, amp, pan=0.5, *args):
        """Нота инструмента: одинаковые берутся готовыми, громкость и время чуть «дышат», как у живой руки."""
        key = (inst.__name__, note, args)
        if key not in self.cache:
            self.cache[key] = inst(midi(note), self.rng, *args)
        self.put(self.cache[key], at + self.rng.normal(0, 0.006), amp * self.rng.uniform(0.86, 1.06), pan)

    def finish(self, room, wet, echo=None, peak=0.55, fade=5.0):
        if echo:                                          # эхо: каждое следующее тише и с другой стороны
            step, gain, times = echo
            d, dry = int(step * SR), self.out.copy()
            for k in range(1, times + 1):
                self.out[k * d:] += dry[:self.n - k * d, ::-1 if k % 2 else 1] * gain ** k
        for side in (0, 1):
            self.out[:, side] = reverb(self.out[:, side], room, wet, self.seed + 9 + side)
        self.out *= smooth_env(self.n, int(1.5 * SR), int(fade * SR))[:, None]
        return normalize(self.out, peak)


def i_kalimba(f, rng):
    t = tl(1.9)
    return (np.sin(2 * np.pi * f * t) * np.exp(-t * 2.6) + 0.22 * np.sin(2 * np.pi * f * 2.0 * t) * np.exp(-t * 5) + 0.12 * np.sin(2 * np.pi * f * 5.4 * t) * np.exp(-t * 26)) * smooth_env(len(t), 60, 800)


def i_harp(f, rng, dur=2.4, bright=0.62):
    return pluck(f, dur, rng, bright, 0.75) * smooth_env(int(dur * SR), 40, int(0.2 * SR))


def i_flute(f, rng, dur):
    n = int(dur * SR)
    t = np.arange(n) / SR
    vib = 0.006 * np.sin(2 * np.pi * 5.1 * t) * np.clip((t - 0.25) / 0.5, 0, 1)
    ph = 2 * np.pi * np.cumsum(f * (1 + vib - 0.012 * np.exp(-t * 22))) / SR
    air = band(noise(n, rng), f * 1.6, f * 5) * 0.035
    return (np.sin(ph) + 0.26 * np.sin(2 * ph) + 0.10 * np.sin(3 * ph) + 0.03 * np.sin(4 * ph) + air) * smooth_env(n, int(0.07 * SR), int(min(0.35, dur * 0.4) * SR)) * (0.9 + 0.1 * np.sin(2 * np.pi * 5.1 * t))


def i_glass(f, rng):
    t = tl(4.2)
    return sum(a * np.sin(2 * np.pi * f * r * t) * np.exp(-t * d) for r, a, d in ((1, 1, 1.1), (2.003, 0.30, 1.9), (3.01, 0.16, 3.2), (4.17, 0.07, 6))) * smooth_env(len(t), int(0.004 * SR), 4000)


def i_bass(f, rng, dur):
    n = int(dur * SR)
    t = np.arange(n) / SR
    return (np.sin(2 * np.pi * f * t) + 0.35 * np.sin(4 * np.pi * f * t) + 0.10 * np.sin(6 * np.pi * f * t)) * smooth_env(n, int(0.03 * SR), int(0.25 * SR)) * np.exp(-t * 0.7)


def i_lute(f, rng):
    return pluck(f, 1.3, rng, 0.8, 0.38) * smooth_env(int(1.3 * SR), 30, int(0.15 * SR))


def i_drum(f, rng):
    t = tl(0.5)
    return np.sin(2 * np.pi * np.cumsum(f * (1 + 0.9 * np.exp(-t * 34))) / SR) * np.exp(-t * 9) + lowpass(noise(len(t), rng), 900) * np.exp(-t * 60) * 0.3


def i_shake(f, rng):
    n = int(0.09 * SR)
    return band(noise(n, rng), 4500, 11000) * smooth_env(n, int(0.02 * SR), int(0.05 * SR))


def tune(score, inst, scale, root, line, at, beat, amp, pan=0.5, held=False):
    """Мелодия ступенями лада: (ступень или None — пауза, доли). held — инструменту нужна длина ноты."""
    for deg, beats in line:
        if deg is not None:
            note = root + 12 * (deg // len(scale)) + scale[deg % len(scale)]
            if held:
                score.play(inst, note, at, amp, pan, round(beats * beat * 0.96, 3))
            else:
                score.play(inst, note, at, amp, pan)
        at += beats * beat
    return at


MAJOR, LYDIAN, DORIAN, MIXO = (0, 2, 4, 5, 7, 9, 11), (0, 2, 4, 6, 7, 9, 11), (0, 2, 3, 5, 7, 9, 10), (0, 2, 4, 5, 7, 9, 10)
AEOLIAN, PHRYGIAN = (0, 2, 3, 5, 7, 8, 10), (0, 1, 3, 5, 7, 8, 10)


def honey_forest_music():
    """Медовый лес: неспешный вальс в соль миксолидийском — калимба качает аккорд, арфа отвечает, флейта ведёт напев."""
    beat = 60 / 84
    bar, bars = beat * 3, 72
    s = Score(bar * bars + 5, 41270)
    G = 55
    prog = [(0, (0, 4, 7, 11)), (5, (5, 9, 12, 16)), (10, (10, 14, 17, 21)), (0, (0, 4, 7, 14)), (9, (9, 12, 16, 19)), (5, (5, 9, 12, 16)), (2, (2, 5, 9, 14)), (0, (0, 4, 7, 12))]
    prog[0] = (0, (0, 4, 7, 14))
    a = [(4, 2), (5, 1), (4, 1), (2, 2), (1, 2), (2, 1), (4, 3), (5, 2), (7, 1), (6, 1), (5, 2), (4, 1), (2, 1), (1, 1), (0, 3)]
    b = [(7, 2), (8, 1), (9, 2), (7, 1), (6, 1), (5, 1), (4, 1), (5, 3), (4, 2), (5, 1), (7, 2), (5, 1), (4, 1), (2, 1), (1, 1), (2, 3)]
    waltz = ((0, 2, 1), (0, 1, 3), (0, 3, 2), (0, 2, 3))
    for k in range(bars):
        t0, (root, notes) = k * bar, prog[k % 8]
        sect = k // 8                                       # 9 восьмитактов: вступление, А, А, Б, перерыв, А, Б, А, уход
        if k % 2 == 0:
            chord(s.out, [G - 12 + x for x in prog[k % 8][1][:3]], t0, bar * 2 + 3, 0.16, 5100 + k)
        s.play(i_bass, G - 24 + root + (12 if root < 3 else 0), t0, 0.20, 0.5, round(bar * 0.95, 3))
        if sect not in (4,):
            for i, idx in enumerate(waltz[k % 4]):
                s.play(i_kalimba, G + notes[idx], t0 + i * beat, 0.24 if i == 0 else 0.16, 0.38)
                if (k + i) % 3 == 1:
                    s.play(i_kalimba, G + 12 + notes[(idx + 1) % 4], t0 + (i + 0.5) * beat, 0.09, 0.62)
        if sect in (0, 4, 8) or k % 8 == 7:                 # арфа разливается по аккорду
            for i in range(6):
                s.play(i_harp, G + notes[i % 4] + 12 * (i // 4), t0 + i * beat / 2, 0.15, 0.3 + 0.08 * i)
        if sect in (2, 3, 6, 7):
            s.play(i_shake, 60, t0 + beat, 0.045, 0.7)
            s.play(i_shake, 60, t0 + 2 * beat, 0.03, 0.3)
    for sect, line in ((1, a), (2, a), (3, b), (5, a), (6, b), (7, a)):
        tune(s, i_flute, MIXO, G + 12, line, sect * 8 * bar, beat, 0.12 if sect != 2 else 0.10, 0.56, True)
        if sect in (2, 7):                                  # второй голос терцией ниже
            tune(s, i_flute, MIXO, G + 12, [(None if d is None else d - 2, n) for d, n in line], sect * 8 * bar, beat, 0.055, 0.34, True)
        tune(s, i_glass, MIXO, G + 24, [(None, 2 * 3 + 2), (4, 1), (None, 5), (7, 1), (None, 5), (2, 1)], sect * 8 * bar, beat, 0.03, 0.8)
    return s.finish(2.4, 0.26, (beat * 1.5, 0.16, 2))


def isles_music():
    """Острова Изнанки: ре лидийский без счёта — подушка дышит, стеклянные капли, далёкая флейта зовёт и не ждёт ответа."""
    span = 9.0
    prog = [(0, 7, 14, 18), (2, 9, 14, 18), (-3, 4, 12, 18), (-5, 2, 11, 18), (0, 7, 16, 21), (4, 11, 14, 19), (2, 9, 16, 18), (-5, 7, 11, 14)]
    s = Score(span * 18 + 6, 41271)
    D = 50
    for k in range(18):
        c = prog[k % 8]
        chord(s.out, [D + x for x in c], k * span, span + 5.5, 0.30, 5200 + k)
        s.play(i_bass, D - 12 + c[0], k * span + 0.4, 0.15, 0.5, 7.5)
        r = s.rng
        for i in range(int(r.integers(4, 8))):              # капли — только звуки аккорда, высоко
            t = k * span + (i + r.random() * 0.7) * span / 7
            s.play(i_glass, D + 24 + c[int(r.integers(1, 4))] - (12 if r.random() < 0.4 else 0), t, 0.045 + 0.03 * r.random(), 0.15 + 0.7 * r.random())
        if k % 3 == 1:
            for i, x in enumerate((c[0], c[1], c[2], c[3], c[2] + 12)):
                s.play(i_harp, D + 12 + x, k * span + 2 + i * 0.42, 0.11, 0.25 + 0.12 * i, 3.2, 0.5)
    calls = ([(4, 1.5), (7, 1), (6, 3.5)], [(8, 1.5), (7, 0.75), (4, 0.75), (5, 4)], [(2, 1), (4, 1), (7, 4)], [(9, 2), (8, 1), (6, 1), (7, 4)])
    for i, k in enumerate((2, 5, 8, 11, 14)):
        tune(s, i_flute, LYDIAN, D + 12, calls[i % 4], k * span + 1.0, 0.95, 0.075, 0.42 + 0.16 * (i % 2), True)
    return s.finish(4.2, 0.42, (0.62, 0.32, 3))


def spires_music():
    """Кристальные шпили: ми эолийский, стекло перекликается фигурой из семи нот на фоне четырёх — узор всё время новый."""
    beat = 60 / 72 / 2
    bars = 34
    bar = beat * 8
    s = Score(bar * bars + 6, 41272)
    E = 52
    prog = [(0, (0, 7, 12, 15)), (-4, (-4, 3, 8, 15)), (3, (3, 10, 15, 19)), (-2, (-2, 5, 10, 14))]
    figure = (0, 4, 7, 9, 7, 4, 2)                         # ступени: семь нот против восьми долей
    penta = (0, 3, 5, 7, 10)
    for k in range(bars):
        root, c = prog[k // 2 % 4]
        if k % 2 == 0:
            chord(s.out, [E + x for x in c[:3]], k * bar, bar * 2 + 4, 0.22, 5300 + k)
            s.play(i_bass, E - 12 + root, k * bar, 0.15, 0.5, round(bar * 1.8, 3))
        loud = 0.35 + 0.65 * np.sin(np.pi * k / bars) ** 0.8
        for i in range(8):
            j = k * 8 + i
            d = figure[j % 7]
            if (j * 5) % 11 in (3, 8) and k % 8 < 6:
                continue
            note = E + 12 + 12 * (d // 5) + penta[d % 5]
            s.play(i_glass, note, (j) * beat, 0.085 * loud, 0.5 + 0.35 * np.sin(j * 0.45))
        if k % 4 == 3:
            for i, x in enumerate(c):
                s.play(i_glass, E + 24 + x, k * bar + i * beat * 1.5, 0.05, 0.2 + 0.2 * i)
    line = [(4, 4), (6, 2), (7, 2), (4, 8), (3, 4), (2, 2), (4, 2), (2, 8)]
    for k in (8, 16, 24):
        tune(s, i_flute, AEOLIAN, E + 12, line, k * bar, beat, 0.075, 0.5, True)
    return s.finish(3.6, 0.38, (beat * 3, 0.36, 3))


def ash_music():
    """Пепельная пустошь: до фригийский, гул земли, редкий барабан, лютня вспоминает марш и забывает конец."""
    beat = 60 / 54
    bar, bars = beat * 4, 30
    s = Score(bar * bars + 6, 41273)
    C = 48
    prog = [(0, (0, 7, 12)), (1, (1, 8, 13)), (0, (0, 7, 15)), (-4, (-4, 3, 8)), (-2, (-2, 5, 10)), (1, (1, 5, 8))]
    n = s.n
    tt = np.arange(n) / SR
    wind = band(noise(n, s.rng), 180, 900) * (0.4 + 0.35 * np.sin(2 * np.pi * tt / 23) + 0.25 * np.sin(2 * np.pi * tt / 9.7))
    s.out += np.stack([wind, np.roll(wind, SR // 3)], 1) * 0.030
    for k in range(bars):
        root, c = prog[k // 2 % 6]
        if k % 2 == 0:
            chord(s.out, [C + x for x in c], k * bar, bar * 2 + 4, 0.26, 5400 + k)
            s.play(i_bass, C - 12 + root, k * bar, 0.24, 0.5, round(bar * 1.6, 3))
        if k >= 4 and k % 8 < 6:
            s.play(i_drum, 34, k * bar, 0.30, 0.45)
            s.play(i_drum, 34, k * bar + beat * 0.5, 0.13, 0.55)
            if k % 4 == 3:
                s.play(i_drum, 38, k * bar + beat * 3, 0.16, 0.6)
        if k % 5 == 2:
            s.play(i_glass, C + 24 + c[2], k * bar + beat * 2.5, 0.04, 0.8)
    march = [(4, 1), (4, 0.5), (3, 0.5), (4, 2), (5, 1), (4, 1), (3, 1), (1, 1), (0, 4)]
    lost = [(4, 1), (4, 0.5), (3, 0.5), (4, 2), (5, 1), (7, 3)]
    for k, line in ((4, march), (12, march), (20, lost), (24, march)):
        tune(s, i_lute, PHRYGIAN, C, line, k * bar, beat, 0.24, 0.4)
        tune(s, i_flute, PHRYGIAN, C, line, (k + 3) * bar, beat, 0.055, 0.66, True)
    return s.finish(3.4, 0.36, (beat * 0.75, 0.22, 2))


def wanderer_music():
    """Песня странника (только на пластинке): дорожный напев на 6/8 — лютня, бубен, флейта; куплет, припев, проигрыш."""
    e = 60 / 112 / 1.5 * 1.5 / 2
    bar, bars = e * 6, 80
    s = Score(bar * bars + 4, 41274)
    A = 57
    verse = [(0, (0, 3, 7)), (-2, (-2, 2, 5)), (3, (3, 7, 10)), (-5, (-5, -1, 2)), (0, (0, 3, 7)), (5, (5, 8, 12)), (-5, (-5, -1, 2)), (0, (0, 3, 7))]
    verse[3] = verse[6] = (-5, (-5, -2, 2))
    chorus_ = [(3, (3, 7, 10)), (-2, (-2, 2, 5)), (0, (0, 3, 7)), (-4, (-4, 0, 3)), (3, (3, 7, 10)), (-2, (-2, 2, 5)), (-5, (-5, -2, 2)), (0, (0, 3, 7))]
    v = [(4, 2), (4, 1), (6, 2), (4, 1), (3, 2), (2, 1), (1, 3), (2, 2), (2, 1), (4, 2), (3, 1), (1, 6),
         (4, 2), (4, 1), (6, 2), (7, 1), (5, 2), (4, 1), (3, 3), (1, 1), (2, 1), (3, 1), (1, 2), (-1, 1), (0, 6)]
    c = [(9, 3), (8, 1), (7, 1), (6, 1), (6, 2), (5, 1), (4, 3), (7, 2), (7, 1), (6, 1), (5, 1), (4, 1), (5, 6),
         (9, 3), (8, 1), (7, 1), (6, 1), (8, 2), (6, 1), (4, 3), (4, 1), (5, 1), (6, 1), (4, 1), (3, 1), (1, 1), (0, 6)]
    form = "ivvccpvccv"                                    # по 8 тактов
    pick = (0, 1, 2, 3, 2, 1)
    for k in range(bars):
        part, t0 = form[k // 8], k * bar
        root, ch = (chorus_ if part == "c" else verse)[k % 8]
        tones = (*ch, ch[0] + 12)
        s.play(i_bass, A - 12 + root, t0, 0.20, 0.5, round(e * 2.7, 3))
        s.play(i_bass, A - 12 + root + (7 if k % 2 else 0), t0 + 3 * e, 0.15, 0.5, round(e * 2.7, 3))
        for i in range(6):
            s.play(i_lute, A + tones[pick[i]], t0 + i * e, 0.20 if i % 3 == 0 else 0.13, 0.32)
        if part != "i":
            s.play(i_drum, 62, t0, 0.17, 0.55)
            s.play(i_shake, 60, t0 + 2 * e, 0.05, 0.7)
            s.play(i_drum, 88, t0 + 3 * e, 0.09, 0.6)
            s.play(i_shake, 60, t0 + 5 * e, 0.06, 0.7)
        if k % 4 == 0 and part in "cp":
            chord(s.out, [A - 12 + x for x in ch], t0, bar * 4 + 1, 0.10, 5500 + k)
    for i, part in enumerate(form):
        at = i * 8 * bar
        if part == "v":
            tune(s, i_lute, AEOLIAN, A + 12, v, at, e, 0.24, 0.6)
            if i > 3:
                tune(s, i_flute, AEOLIAN, A + 12, v, at, e, 0.07, 0.4, True)
        if part == "c":
            tune(s, i_flute, AEOLIAN, A, c, at, e, 0.12, 0.55, True)
            tune(s, i_lute, AEOLIAN, A, [(d - 2, b) for d, b in c], at, e, 0.12, 0.7)
        if part == "p":
            tune(s, i_harp, AEOLIAN, A + 12, c, at, e, 0.20, 0.45)
    return s.finish(1.3, 0.18, None, 0.6, 3.0)


SONGS = {"honey_forest": honey_forest_music, "underside_isles": isles_music, "underside_spires": spires_music, "underside_ash": ash_music, "wanderer": wanderer_music}


def songs(ffmpeg, names=SONGS):
    for name in names:
        data = SONGS[name]()
        if name != "wanderer":  # её в мире не слышно — только с пластинки
            encode(ffmpeg, data, OUT / "music" / f"{name}.ogg", MUSIC_Q)
        # пластинка — моно: стереозвук игра не ослабляет с расстоянием от проигрывателя
        encode(ffmpeg, normalize(np.stack([data.mean(1)] * 2, 1), 0.6)[:, 0], OUT / "records" / f"{name}.ogg", MUSIC_Q)


def whisper(seed):
    """Шёпот (п. 4.129): дыхание сквозь форманты гласных, 4–7 «слогов» с мягкими согласными — слова, которых не разобрать."""
    rng = np.random.default_rng(seed)
    parts, at = [], 0.05
    for _ in range(int(rng.integers(4, 8))):
        d = rng.uniform(0.12, 0.26)
        n = int(d * SR)
        a, b = rng.choice(list("aoue"), 2)
        air = lowpass(noise(n, rng), 1600) + 0.25 * band(noise(n, rng), 1600, 3600)
        x = normalize(formant_filter(air, vowel_tracks(n, [(0, a), (1, b)], 1.12), floor=0.03), 1)
        parts.append((x * curve(n, [(0, 0), (0.35, 1), (1, 0)]), at, rng.uniform(0.5, 1.0)))
        if rng.random() < 0.6:
            parts.append((breath_noise(0.08, rng, 1300, 3600, [(0, 0), (0.4, 1), (1, 0)]), max(0.0, at - 0.05), 0.16))
        at += d + rng.uniform(0.02, 0.13)
    x = np.concatenate([mix(*parts), np.zeros(int(0.4 * SR))])
    return normalize(reverb(x, 0.9, 0.35, seed + 1), 0.6)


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
    index = index * min(1.0, (900.0 / freq) ** 0.8)  # п. 4.129: у высоких нот меньше боковых полос — звон, а не скрежет
    mod = np.sin(2 * np.pi * freq * ratio * t) * index * env
    return np.sin(2 * np.pi * freq * t + mod) * env


def noise(n, rng):
    return rng.standard_normal(n)


def band(x, lo, hi):
    """Полоса с мягкими склонами (п. 4.129): отвесный срез звенел на краях «цифровым» призвуком."""
    return fft_filter(x, lambda f: 1 / np.sqrt((1 + (lo / np.maximum(f, 1e-3)) ** 10) * (1 + (f / hi) ** 10)))


def calm(f):
    """Вес призвука по высоте (п. 4.129): выше ~2,5 кГц ухо чувствительнее всего — там призвуки тише."""
    return 1 / (1 + (f / 2600.0) ** 2)


def gentle(f, knee=1000.0, k=0.7):
    """Высота, прижатая над knee: 2600 Гц → 1950, 4200 → 2730. Порядок «выше — ниже» сохраняется."""
    return f if f <= knee else knee * (f / knee) ** k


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
        out += calm(freq * r) * np.sin(2 * np.pi * freq * r * t + rng.random() * 6) * np.exp(-t / (decay_s / (1 + k * 0.8))) / (1 + k)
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


# ---------- Мастеринг (п. 4.129): ни один звук не режет слух ----------

# Потолки, дБА в самом громком месте: вся громкость, полоса 2–6,5 кГц, шипение выше 6,5 кГц, отдельный свист; пик ВЧ-щелчка
CEILING = {"quiet": (-24, -34, -44, -37, 0.05), "calm": (-19.5, -29, -40, -32, 0.08),
           "fight": (-16.5, -25, -36, -28, 0.14), "big": (-13.5, -23, -34, -26, 0.18)}
QUIET = (".step", ".wade", ".hum", ".drip", "lectern.whisper", ".bubble", ".graze", ".sniff", ".climb", ".doze", ".smoke", ".sleep", ".lick", ".purr", "ui.",
         "weave.place", "corruption.spread", "mirror.turn", "weapon.", ".loop", "carpet.wind", "rod.reel")
CALM = (".ambient", ".content", ".yes", ".no", ".page", ".buzz", "familiar.", "monocle", "warp.", "whisperer.whisper", "tumor.pulse", ".takeoff",
        ".fish", ".bless", ".shear", "research.", "weave.", ".veil", ".snort", ".charge", "elixir", "staff.", ".rune", ".travel", "fx.impact",
        "crucible", "flask.throw", "relic.", "fate.sew", "fate.glance", "fate.snap", "event.starfall", "storm_bottle.fill", "fallen_star",
        "abyss.turn", "abyss.home", "abyss.thread", "abyss.gate_open", "abyss.boon", "abyss.fall", "carpet.", "rod.")
BIG = (".arise", "threshold_guardian.death", "mother_of_slime.death", "world_weaver.death", "hive_queen.death", "mad_mage.death", "fx.boss_death", ".roar", "fx.slam", ".wail",
       ".collapse", "tower_heart.wake", "corruption.breach", ".storm", ".gale", "ether_storm.bolt", "starfall.impact", "crimson_horn.blow", "abyss.hatch", "abyss.seal_break")


def kind(name):
    for k, marks in (("quiet", QUIET), ("big", BIG), ("calm", CALM)):
        if any(name.endswith(m) if m[0] == "." else m in name for m in marks):
            return k
    return "fight"


def a_weight(f):
    f2 = np.maximum(f, 1.0) ** 2
    return 1.2589 * 12194 ** 2 * f2 ** 2 / ((f2 + 20.6 ** 2) * np.sqrt((f2 + 107.7 ** 2) * (f2 + 737.9 ** 2)) * (f2 + 12194 ** 2))


def loudness(x, n=2048, hop=512):
    """Громкость самого громкого места (окно ~70 мс), дБА."""
    y = np.concatenate([np.zeros(n // 2), x, np.zeros(n)])
    win = np.hanning(n)
    sp = np.abs(np.fft.rfft(np.lib.stride_tricks.sliding_window_view(y, n)[::hop] * win, axis=1)) * a_weight(np.fft.rfftfreq(n, 1 / SR))
    e = (sp ** 2).sum(axis=1) * 2 / (n * n * np.mean(win ** 2))
    k = min(6, len(e))
    return 10 * np.log10(max(1e-12, np.convolve(e, np.ones(k) / k, "valid").max()))


def master(x, name, strength=0.85):
    """
    Последний шаг для каждого звука: свистящие линии и вся полоса 2–6,5 кГц (к ней ухо чувствительнее всего) прижимаются
    к потолку своего рода, верх мягко скатывается, щелчки сглаживаются, общая громкость — не выше потолка. Тихое не
    поднимается. Потолки взяты по замеру 700 звуков самой игры (их медиана — 90 %).
    """
    loud, harsh, hiss, tone, click = CEILING[kind(name)]
    n, hop = 2048, 512
    win = np.sqrt(np.hanning(n + 1)[:n])
    f = np.fft.rfftfreq(n, 1 / SR)
    aw = a_weight(f)
    scale = 2 / (n * n * np.mean(win ** 2))
    for _ in range(2):  # со второго прохода потолок держится точно
        pad = np.concatenate([np.zeros(n), x, np.zeros(n)])
        starts = np.arange(0, len(pad) - n + 1, hop)
        spec = np.fft.rfft(np.stack([pad[s:s + n] for s in starts]) * win, axis=1)
        pw = np.abs(spec) ** 2 * aw ** 2 * scale
        gain = np.ones_like(pw)
        # свист: узкая линия намного выше соседей
        line = pw.copy()
        line[:, 1:-1] = pw[:, :-2] + pw[:, 1:-1] + pw[:, 2:]
        around = np.stack([np.roll(pw, d, axis=1) for d in (-28, -20, -13, -8, 8, 13, 20, 28)])
        tonal = (line > 12 * np.median(around, axis=0)) & (f > 1400)
        over = np.maximum(0, 10 * np.log10(line + 1e-14) - tone) * tonal
        over = np.max(np.stack([np.roll(over, d, axis=1) for d in (-2, -1, 0, 1, 2)]), axis=0)
        gain *= 10 ** (-over * strength / 20)
        for lo, hi, top in ((1800, 6500, harsh), (6500, 23000, hiss)):
            m = (f >= lo) & (f < hi)
            lvl = 10 * np.log10((pw[:, m] * gain[:, m] ** 2).sum(axis=1) + 1e-14)
            lvl = np.convolve(np.pad(lvl, 1, mode="edge"), (0.25, 0.5, 0.25), "valid")
            cut = np.maximum(0, lvl - top)[:, None] * strength
            skirt = 1 / (1 + (lo * 0.85 / np.maximum(f, 1)) ** 8) / (1 + (f / (hi * 1.1)) ** 8)
            gain *= 10 ** (-cut * skirt / 20)
        gain *= 1 / np.sqrt(1 + (f / 9000) ** 4)
        out = np.fft.irfft(spec * gain, n, axis=1) * win
        y = np.zeros(len(pad))
        for i, s in enumerate(starts):
            y[s:s + n] += out[i]
        x = y[n:n + len(x)] / (np.sum(win ** 2) / hop)
    # щелчки: пик верхов за 3 мс
    hi = highpass(x, 1800)
    w = int(0.003 * SR)
    env = np.lib.stride_tricks.sliding_window_view(np.pad(np.abs(hi), (w, w)), 2 * w + 1).max(axis=1)
    g = np.minimum(1, (click / np.maximum(env, 1e-6)) ** 0.85)
    g = np.convolve(np.pad(g, (w, w), mode="edge"), np.hanning(2 * w + 1) / np.hanning(2 * w + 1).sum(), "valid")
    x = x - hi + hi * g
    x = x * smooth_env(len(x), int(0.002 * SR), int(0.02 * SR))
    x = x * 10 ** (min(0.0, loud - loudness(x)) / 20)
    return x * min(1.0, 0.92 / max(1e-9, np.max(np.abs(x))))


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
    place(buf, tone_sweep(0.28, 420, 760) * smooth_env(int(0.28 * SR), 2500, 5000) * 0.35, 0)
    place(buf, glass(midi(81), 0.7, rng, 0.35, 0.5) * 0.4, 0.2)
    place(buf, glass(midi(88), 0.6, rng, 0.25, 0.3) * 0.2, 0.28)
    return finish(buf, 0.5, 0.3)


@sfx("research.unlock")
def s_unlock(rng):
    """Запись открыта: перо чиркнуло по бумаге и три тёплые ноты."""
    parts = []
    for k in range(4):
        d = rng.uniform(0.05, 0.09)
        parts.append((breath_noise(d, rng, 900, 3200, [(0, 0), (0.4, 1), (1, 0)]), k * 0.085, 0.16))
    for i, n in enumerate((67, 74, 79)):
        parts.append((fm_bell(midi(n), 1.6, 1.0, 2.0, 0.55), 0.35 + i * 0.12, 0.45 - i * 0.07))
    return finish(mix(*parts), 0.7, 0.4, room=1.2)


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
    """Каст (п. 4.55, п. 4.129): мягкий толчок, вжух вверх и тёплое арпеджио октавой ниже прежнего — звучит чаще всех,
    поэтому без верхов. У каждого варианта своя тоника."""
    d = rng.uniform(0.4, 0.5)
    root = int(rng.integers(60, 66))
    parts = [(thud(0.18, 165, 62), 0, 0.6), (whoosh(d, rng, rng.uniform(320, 460), rng.uniform(2000, 2600), 1.0, ((0, 0), (0.35, 1), (1, 0))), 0.01, 0.75),
             (fm_bell(midi(root), 0.7, 1.2, 2.0, 0.26), 0.02, 0.32)]
    for i, step in enumerate((7, 12, 16, 19)):
        parts.append((glass(midi(root + step), 0.6, rng, 0.24, 0.9), 0.06 + i * 0.05, 0.2 - i * 0.025))
    return finish(mix(*parts), 0.7, 0.26, room=0.8)


@sfx("staff.fizzle")
def s_fizzle(rng):
    """Осечка: заряд оседает — глухой «пуф» и пара искр."""
    puff = normalize(lowpass(noise(int(0.35 * SR), rng), 900), 1) * curve(int(0.35 * SR), [(0, 0), (0.08, 1), (1, 0)])
    return finish(mix((thud(0.18, 210, 85), 0, 0.6), (puff, 0.01, 0.5), (tone_sweep(0.3, 330, 170) * decay(int(0.3 * SR), 0.1), 0.02, 0.25),
                      (crackle(0.4, rng, 9, 900, 3000, 0.2), 0.05, 0.25)), 0.55, 0.12)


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
    """Голем просыпается: тёплый гул набирает силу, внутри проворачивается камень, в конце — ясная нота ядра."""
    d = 1.2
    n = int(d * SR)
    hum = tone_sweep(d, 65, 196) + 0.4 * tone_sweep(d, 130, 392) + 0.15 * tone_sweep(d, 196, 588)
    return finish(mix((hum * curve(n, [(0, 0), (0.6, 1), (1, 0)]), 0, 0.5), (stone_grind(0.9, rng, 70, 500), 0.1, 0.25), (thud(0.3, 130, 55), 1.0, 0.7),
                      (fm_bell(midi(69), 0.9, 1.0, 2.0, 0.4), 1.0, 0.35), (glass(midi(76), 0.8, rng, 0.35, 0.4), 1.06, 0.15)), 0.7, 0.24)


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
    x = lowpass(noise(len(t), rng), 1200) * (0.6 + 0.4 * np.sin(2 * np.pi * 22 * t))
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
    lo, hi = gentle(lo, 700, 0.75), gentle(hi, 1500, 0.7)  # п. 4.129: 1200–6000 → 1050–3950 Гц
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
    """Клинок попал (п. 4.129): плотный удар, короткий срез и тихий тёплый звон — слышно в каждом бою, верхов почти нет."""
    n = int(rng.integers(69, 75))
    return finish(mix((thud(0.15, rng.uniform(165, 200), 68), 0, 0.9), (breath_noise(0.09, rng, 700, 2600, [(0, 0), (0.12, 1), (1, 0)]), 0, 0.4),
                      (whoosh(0.16, rng, 2000, 700, 0.7, ((0, 0), (0.15, 1), (1, 0))), 0.004, 0.25),
                      (glass(midi(n), 0.5, rng, 0.14, 0.5), 0.012, 0.16)), 0.72, 0.14, room=0.5)


@sfx("fx.impact_heavy", 3)
def s_impact_heavy(rng):
    """Тяжёлое оружие попало: низкий глухой удар, хруст и короткий гул металла."""
    f = rng.uniform(105, 130)
    return finish(mix((thud(0.32, f, 40), 0, 1.0), (squelch(0.12, rng, 250, 1600, 0.3), 0, 0.45), (metal(f * 2.1, 0.5, rng, 0.2), 0.004, 0.2),
                      (breath_noise(0.12, rng, 500, 2400, [(0, 0), (0.08, 1), (1, 0)]), 0, 0.45), (crackle(0.3, rng, 14, 700, 3200, 0.12), 0.02, 0.6)), 0.85, 0.18, room=0.7)


@sfx("fx.impact_pierce", 3)
def s_impact_pierce(rng):
    """Укол попал: сухое короткое «ток» и вязкий след."""
    f = rng.uniform(300, 380)
    return finish(mix((thud(0.07, f, 120), 0, 0.9), (breath_noise(0.045, rng, 900, 2800, [(0, 0), (0.15, 1), (1, 0)]), 0, 0.4),
                      (squelch(0.12, rng, 250, 1200, 0.4), 0.015, 0.35)), 0.65, 0.1, room=0.4)


@sfx("weapon.swing", 3)
def s_swing(rng):
    """Взмах клинком: мягкий воздух, у каждого варианта своя высота."""
    f = rng.uniform(420, 560)
    return finish(whoosh(rng.uniform(0.2, 0.26), rng, f, f * 2.1, 0.9, ((0, 0), (0.45, 1), (1, 0))), 0.4, 0.06, room=0.3)


@sfx("weapon.swing_heavy", 3)
def s_swing_heavy(rng):
    """Взмах тяжёлым оружием: низкий долгий гул воздуха."""
    f = rng.uniform(190, 240)
    return finish(mix((whoosh(rng.uniform(0.42, 0.5), rng, f, f * 3.4, 1.0, ((0, 0), (0.6, 1), (1, 0))), 0, 1.0),
                      (tone_sweep(0.4, 70, 110) * curve(int(0.4 * SR), [(0, 0), (0.6, 1), (1, 0)]), 0, 0.25)), 0.55, 0.08, room=0.4)


@sfx("weapon.swing_pierce", 3)
def s_swing_pierce(rng):
    """Выпад: короткий сухой вдох воздуха."""
    f = rng.uniform(700, 850)
    return finish(whoosh(rng.uniform(0.12, 0.15), rng, f, f * 1.7, 0.7, ((0, 0), (0.3, 1), (1, 0))), 0.36, 0.05, room=0.25)


@sfx("weapon.whip", 2)
def s_whip(rng):
    """Студенистый хлыст: свист вверх, мокрый шлепок на конце."""
    return finish(mix((whoosh(0.24, rng, 300, 1500, 0.8, ((0, 0), (0.8, 1), (1, 0))), 0, 0.7), (squelch(0.14, rng, 260, 1300, 0.7), 0.2, 0.6),
                      (thud(0.08, 260, 110), 0.2, 0.4)), 0.5, 0.08, room=0.35)


@sfx("weapon.chain", 2)
def s_chain(rng):
    """Кистень раскручен: звенья цепи и низкий гул колокола на ходу."""
    return finish(mix((chain_rattle(0.45, rng, 7), 0, 0.35), (whoosh(0.5, rng, 160, 460, 1.0, ((0, 0), (0.65, 1), (1, 0))), 0, 0.8),
                      (metal(196, 0.6, rng, 0.3), 0.1, 0.1)), 0.5, 0.1, room=0.5)


@sfx("fx.blast", 3)
def s_blast(rng):
    """Взрыв заклинания или удара босса (п. 4.129): вместо ванильного — глухая волна, гул и осыпь, без треска."""
    f = rng.uniform(78, 95)
    boom = normalize(lowpass(noise(int(1.1 * SR), rng), 420), 1) * curve(int(1.1 * SR), [(0, 0), (0.02, 1), (0.25, 0.45), (1, 0)])
    return finish(mix((thud(0.7, f, 28), 0, 1.0), (boom, 0, 0.7), (breath_noise(0.35, rng, 500, 2200, [(0, 0), (0.06, 1), (1, 0)]), 0.005, 0.28),
                      (crackle(0.8, rng, 22, 600, 2600, 0.35), 0.05, 0.4)), 0.88, 0.25, room=1.2)


@sfx("fx.shatter", 3)
def s_fx_shatter(rng):
    """Хрупкое разбилось: хруст, россыпь глухих осколков, низкий звон."""
    return finish(mix((thud(0.12, 240, 110), 0, 0.5), (shatter(0.7, rng, 14, 900, 3000), 0, 0.7),
                      (glass(midi(int(rng.integers(69, 75))), 0.8, rng, 0.3, 0.5), 0.02, 0.16)), 0.72, 0.2, room=0.7)


@sfx("fx.clang", 3)
def s_clang(rng):
    """Тяжёлый металл или щит принял удар: низкий тёплый гул, без визга наковальни."""
    f = rng.uniform(170, 215)
    return finish(mix((thud(0.2, 150, 58), 0, 0.9), (metal(f, 1.0, rng, 0.45), 0.002, 0.45), (metal(f * 1.51, 0.8, rng, 0.3), 0.004, 0.2),
                      (breath_noise(0.06, rng, 500, 2000, [(0, 0), (0.1, 1), (1, 0)]), 0, 0.3)), 0.78, 0.22, room=0.8)


@sfx("fx.chain", 3)
def s_fx_chain(rng):
    """Цепь: звенья пробежали и натянулись."""
    return finish(mix((chain_rattle(0.5, rng, 11), 0, 0.5), (metal(rng.uniform(300, 380), 0.5, rng, 0.18), 0.4, 0.35), (thud(0.14, 190, 80), 0.4, 0.5)), 0.62, 0.15, room=0.6)


@sfx("fx.goo", 3)
def s_goo(rng):
    """Большая масса студня (п. 4.155): низкое чавканье, долгий хлюп и пузыри, что лопаются следом."""
    f = rng.uniform(70, 88)
    return finish(mix((thud(0.34, f * 1.9, f), 0, 0.8), (squelch(0.42, rng, 130, 900, 1.0) * curve(int(0.42 * SR), [(0, 0), (0.12, 1), (0.5, 0.6), (1, 0)]), 0, 0.75),
                      (squelch(0.26, rng, 180, 1100, 0.6) * curve(int(0.26 * SR), [(0, 0), (0.4, 1), (1, 0)]), 0.2, 0.4),
                      (bubbles(0.55, rng, 7, 150, 420, (0.05, 0.12), (0.3, 0.8)), 0.12, 0.4)), 0.78, 0.14, room=0.7)


@sfx("fx.goo_small", 3)
def s_goo_small(rng):
    """Капля студня: короткий мокрый шлепок и один-два пузырька."""
    return finish(mix((thud(0.11, rng.uniform(210, 260), 95), 0, 0.6), (squelch(0.16, rng, 220, 1300, 0.7) * curve(int(0.16 * SR), [(0, 0), (0.15, 1), (1, 0)]), 0, 0.7),
                      (bubbles(0.2, rng, 2, 260, 560, (0.04, 0.08), (0.3, 0.7)), 0.05, 0.45)), 0.6, 0.1, room=0.4)


@sfx("fx.chime", 3)
def s_fx_chime(rng):
    """Кристалл отозвался: мягкий низкий звон двух тонов, без иглы аметиста."""
    m = 64 + int(rng.integers(0, 3)) * 2
    return finish(mix((glass(midi(m), 1.5, rng, 0.55, 0.4), 0, 0.6), (glass(midi(m + 7), 1.3, rng, 0.4, 0.3), 0.05, 0.3),
                      (breath_noise(0.5, rng, 500, 1800, [(0, 0), (0.2, 1), (1, 0)]), 0, 0.05)), 0.6, 0.28, room=1.1)


@sfx("fx.toll", 2)
def s_toll(rng):
    """Большой колокол: низкий удар, медные призвуки с биением и долгий гул."""
    f = rng.uniform(146, 156)
    t = tl(3.4)
    hum = sum(a * np.sin(2 * np.pi * f * r * d * t + rng.random() * 6) * np.exp(-t / s)
              for r, a, s in ((0.5, 0.5, 1.5), (1.0, 1.0, 1.1), (1.19, 0.5, 0.8), (1.5, 0.45, 0.8), (2.0, 0.8, 0.8), (2.74, 0.45, 0.5), (4.1, 0.24, 0.28))
              for d in (1.0, 1.003))
    return finish(mix((normalize(hum, 1), 0, 0.8), (thud(0.2, 170, 70), 0, 0.5), (breath_noise(0.09, rng, 400, 1600, [(0, 0), (0.1, 1), (1, 0)]), 0, 0.25)), 0.82, 0.3, seed=5, room=1.8)


@sfx("fx.wail", 2)
def s_wail(rng):
    """Вой Хора: несколько голосов сползают на полтона вниз — тревожно, но без визга."""
    m = int(rng.integers(55, 60))
    v = None
    for k in (0, 1, 7):
        f = midi(m + k)
        x = voice(1.3, rng, [(0, f * 0.9), (0.25, f * 1.12), (1, f * 0.8)], [(0, "u"), (0.35, "a"), (1, "u")], size=1.0, oq=0.62, breath=0.4,
                  jitter=0.01, vib=(5.0, 0.02), env=[(0, 0), (0.2, 1), (0.6, 0.7), (1, 0)])
        v = x if v is None else v + x
    return finish(normalize(v, 1), 0.75, 0.4, room=1.8)


@sfx("fx.rush", 2)
def s_rush(rng):
    """Порыв: воздух закручивается и срывается вперёд."""
    return finish(mix((whoosh(0.7, rng, 240, 1500, 1.0, ((0, 0), (0.55, 1), (1, 0))), 0, 0.9), (whoosh(0.5, rng, 120, 420, 1.0), 0.05, 0.5)), 0.6, 0.18, room=0.7)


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
        place(buf, band(noise(n, rng), 700, 3000) * np.exp(-np.arange(n) / SR / 0.004) * rng.uniform(0.15, 0.35), rng.uniform(0.1, d - 0.1))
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
        place(buf, band(noise(int(0.01 * SR), rng), 700, 3000) * 0.25, min(at, d - 0.012))
    return finish(buf, 0.6, 0.12)


@sfx("entity.storm_wisp.zap", 2)
def s_wisp_zap(rng):
    buf = np.zeros(int(1.2 * SR))
    crack = band(noise(int(0.09 * SR), rng), 350, 3200) * np.exp(-np.arange(int(0.09 * SR)) / SR / 0.02)
    place(buf, crack * 0.9, 0)  # хлёсткий щелчок
    place(buf, lowpass(noise(int(0.9 * SR), rng), 260) * np.exp(-tl(0.9) / 0.3) * 0.9, 0.02)  # раскат
    place(buf, thud(0.3, 90, 40) * 0.5, 0.01)
    return finish(buf, 0.85, 0.3, room=1.2)


@sfx("entity.storm_wisp.hurt", 2)
def s_wisp_hurt(rng):
    buf = np.zeros(int(0.4 * SR))
    place(buf, band(noise(int(0.07 * SR), rng), 500, 3000) * np.exp(-tl(0.07) / 0.02) * 0.5, 0)
    place(buf, lowpass(noise(int(0.3 * SR), rng), 300) * np.exp(-tl(0.3) / 0.1) * 0.6, 0.01)
    return finish(buf, 0.65, 0.12)


@sfx("entity.storm_wisp.death")
def s_wisp_death(rng):
    buf = np.zeros(int(1.8 * SR))
    for i in range(5):  # разряд во все стороны
        place(buf, band(noise(int(0.07 * SR), rng), 400, 3000) * 0.6 * np.exp(-tl(0.07) / 0.016), i * 0.06)
    place(buf, lowpass(noise(int(1.4 * SR), rng), 200) * np.exp(-tl(1.4) / 0.5) * 0.8, 0.05)
    place(buf, sweep_noise(1.0, 3000, 400, rng) * smooth_env(int(1.0 * SR), 2000, int(0.5 * SR)) * 0.3, 0.1)
    return finish(buf, 0.8, 0.35, room=1.5)


@sfx("entity.grove_keeper.snare")
def s_keeper_snare(rng):
    d = 0.9
    buf = np.zeros(int(d * SR))
    place(buf, thud(0.3, 110, 45) * 0.6, 0)
    for i in range(8):  # корни рвут землю
        place(buf, band(noise(int(0.05 * SR), rng), 300, 2500) * 0.4, 0.05 + i * 0.07 + rng.uniform(0, 0.03))
    return finish(buf, 0.7, 0.15)


@sfx("entity.void_ray.dive")
def s_ray_dive(rng):
    d = 1.0
    t = tl(d)
    x = sweep_noise(d, 400, 2600, rng) * smooth_env(len(t), int(0.2 * SR), int(0.3 * SR)) * 0.6  # нарастающий свист
    x += tone_sweep(d, 180, 120) * smooth_env(len(t), int(0.1 * SR), int(0.4 * SR)) * 0.25
    return finish(x, 0.6, 0.25)


# ---------- Голоса существ (п. 4.101): «источник — фильтр», как у живого горла ----------
# Связки дают поток импульсов (с дрожанием высоты и громкости, удвоением периода для хрипа и рыка), рот и горло —
# подвижные форманты (гласные плывут: «у→о→а»). Размер зверя опускает форманты: большой мычит, мелкий пищит.
# Плюс материалы: пузыри, стекло, латы, цепь, огонь, хлюпанье. Всё на numpy, фильтры — в частотной области.

VOWELS = {"a": (800, 1150, 2900, 3900), "o": (480, 820, 2830, 3800), "u": (330, 700, 2500, 3500),
          "e": (420, 1700, 2600, 3400), "i": (300, 2000, 2900, 3500), "y": (380, 1300, 2400, 3300),
          "r": (450, 1000, 1900, 3000)}  # «r» — рычащее горло
FORMANT_BW = (90, 120, 180, 260)
FORMANT_GAIN = (1.0, 0.65, 0.3, 0.16)


def curve(n, pts):
    """Кривая длины n по точкам [(доля 0…1, значение)], между точками — косинусный переход."""
    t = np.linspace(0, 1, n)
    out = np.full(n, float(pts[-1][1]))
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        m = (t >= x0) & (t <= x1)
        u = (t[m] - x0) / max(1e-9, x1 - x0)
        out[m] = y0 + (y1 - y0) * (0.5 - 0.5 * np.cos(np.pi * u))
    out[t < pts[0][0]] = pts[0][1]
    return out


def drift(n, rng, rate, depth):
    """1 + медленный случайный дрейф (rate точек в секунду, глубина depth) — живое «плавание» высоты."""
    k = max(2, int(n / SR * rate) + 2)
    return 1 + depth * np.interp(np.linspace(0, k - 1, n), np.arange(k), rng.standard_normal(k))


def glottal(f0, rng, oq=0.6, jitter=0.01, shimmer=0.08, sub=0.0, growl=0.0):
    """Импульсы связок (Розенберг): oq — доля открытой фазы (меньше — ярче, «медь»), jitter/shimmer — дрожание
    высоты/громкости по периодам, sub — удвоение периода (хрип), growl — рваная амплитуда 25–70 Гц (рык)."""
    n = len(f0)
    f = f0 * drift(n, rng, 40, jitter)
    ph = np.cumsum(f) / SR
    frac, cyc = ph % 1, np.floor(ph).astype(int)
    a = oq * 0.7
    g = np.where(frac < a, 0.5 - 0.5 * np.cos(np.pi * frac / a),
                 np.where(frac < oq, np.cos(0.5 * np.pi * (frac - a) / max(1e-6, oq - a)), 0.0))
    amp = 1 + shimmer * rng.standard_normal(cyc.max() + 2)[cyc]
    if sub:
        amp = amp * np.where(cyc % 2 == 0, 1.0, 1 - sub)
    x = np.diff(g * amp, prepend=0.0) / np.maximum(f, 20) * 200
    if growl:
        rough = band(noise(n, rng), 25, 70)
        x *= 1 + growl * normalize(rough, 1)
    return x, g


def formant_filter(x, tracks, n_fft=2048, hop=256, floor=0.015):
    """Подвижные форманты: tracks — [(частота по отсчётам | число, полоса, усиление)]; кадры Ханна 8× перекрытие."""
    n = len(x)
    pad = np.concatenate([np.zeros(n_fft), x, np.zeros(n_fft)])
    win = np.hanning(n_fft)
    starts = np.arange(0, len(pad) - n_fft + 1, hop)
    frames = np.stack([pad[s:s + n_fft] for s in starts]) * win
    spec = np.fft.rfft(frames, axis=1)
    freqs = np.fft.rfftfreq(n_fft, 1 / SR)[None, :]
    centers = np.clip(starts + n_fft // 2 - n_fft, 0, n - 1)
    H = np.full((len(starts), freqs.shape[1]), floor)
    for F, bw, gain in tracks:
        Fc = (F[centers] if np.ndim(F) else np.full(len(starts), float(F)))[:, None]
        H += gain / (1 + ((freqs - Fc) / (bw / 2)) ** 2)
    out = np.fft.irfft(spec * H, n_fft, axis=1) * win
    y = np.zeros(len(pad))
    for i, s in enumerate(starts):
        y[s:s + n_fft] += out[i]
    return y[n_fft:n_fft + n] / (np.sum(win ** 2) / hop)


def vowel_tracks(n, path, size):
    """Форманты гласных по пути [(доля, гласная)]; size > 1 — зверь крупнее (ниже форманты, шире полосы)."""
    return [(curve(n, [(p, VOWELS[v][k] / size) for p, v in path]), FORMANT_BW[k] / size ** 0.5, FORMANT_GAIN[k])
            for k in range(4)]


def voice(dur, rng, f0, vowels, size=1.0, oq=0.6, jitter=0.012, shimmer=0.08, sub=0.0, growl=0.0, breath=0.12,
          vib=(5.5, 0.0), env=None, nasal=0.0):
    """Голос: f0 и env — точки curve(), vowels — путь гласных; nasal — носовой гул 250 Гц (мычание, кваканье)."""
    n = int(dur * SR)
    f = curve(n, f0)
    f = np.where(f > 520, 520 * (np.maximum(f, 520) / 520) ** 0.68, f)  # п. 4.129: визг прижат — 1250 Гц → 940
    if vib[1]:
        f = f * (1 + vib[1] * np.sin(2 * np.pi * vib[0] * np.arange(n) / SR + rng.random() * 6))
    src, g = glottal(f, rng, oq, jitter, shimmer, sub, growl)
    src = normalize(src, 1)
    asp = normalize(band(noise(n, rng), 350, 4200), 1) * (0.35 + 0.65 * g)
    tracks = vowel_tracks(n, vowels, size)
    if nasal:
        tracks.append((250.0 / size ** 0.3, 80, nasal))
    y = formant_filter(src + breath * asp, tracks)
    e = curve(n, env) if env else smooth_env(n, int(0.03 * SR), int(0.12 * SR))
    return normalize(y * e, 1)


def breath_noise(dur, rng, lo, hi, env):
    n = int(dur * SR)
    return normalize(band(noise(n, rng), lo, hi), 1) * curve(n, env)


def bubble(freq, dur, rise=0.5, rng=None):
    """Пузырь (резонанс Миннарта): синус с поднимающимся тоном и быстрым затуханием."""
    t = tl(dur)
    f = freq * (1 + rise * t / dur)
    return np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / (dur * 0.35)) * smooth_env(len(t), int(0.002 * SR), 0)


def bubbles(dur, rng, count, lo, hi, size=(0.03, 0.09), rise=(0.3, 0.9)):
    buf = np.zeros(int(dur * SR) + int(0.2 * SR))
    for _ in range(count):
        place(buf, bubble(rng.uniform(lo, hi), rng.uniform(*size), rng.uniform(*rise)) * rng.uniform(0.4, 1.0), rng.uniform(0, dur))
    return buf[:int(dur * SR)]


def glass(freq, dur, rng, decay_s=0.8, bright=1.0, raw=False):
    """Стекло: негармоничные призвуки колокольчика-бокала, каждый — парой с биением."""
    while freq > 1500 and not raw:  # п. 4.129: звон выше 1,5 кГц — октавой ниже, нота та же
        freq /= 2
    t = tl(dur)
    out = np.zeros_like(t)
    for k, (r, a) in enumerate(((1.0, 1.0), (2.32, 0.55 * bright), (4.25, 0.35 * bright), (6.63, 0.2 * bright), (9.38, 0.1 * bright))):
        a *= calm(freq * r)
        for det in (1.0, 1.0 + rng.uniform(0.0015, 0.004)):
            out += a * np.sin(2 * np.pi * freq * r * det * t + rng.random() * 6) * np.exp(-t / (decay_s / (1 + 0.9 * k)))
    return out * smooth_env(len(t), int(0.003 * SR), 0)


def shatter(dur, rng, count, lo, hi):
    """Осколки (п. 4.129): хруст шумом и короткие глухие «дзинь» вперемежку — россыпь, а не свист."""
    buf = np.zeros(int(dur * SR))
    for _ in range(count):
        at = dur * rng.random() ** 2.2 * 0.8
        f = gentle(rng.uniform(lo, hi), 900, 0.6)
        n = int(0.05 * SR)
        place(buf, glass(f, 0.3, rng, rng.uniform(0.04, 0.12), 0.7, raw=True) * rng.uniform(0.2, 0.6), at)
        place(buf, normalize(band(noise(n, rng), f * 0.5, f * 1.6), 1) * decay(n, rng.uniform(0.005, 0.014)) * rng.uniform(0.15, 0.45), at)
    return buf


def clank(freq, rng, dur=0.6, decay_s=0.35):
    """Удар по латам: металл плюс короткий щелчок-всплеск в верхах."""
    n = int(dur * SR)
    x = metal(freq, dur, rng, decay_s)
    x += normalize(band(noise(n, rng), 1400, 4200), 1) * decay(n, 0.014) * 0.45
    return x


def chain_rattle(dur, rng, count):
    buf = np.zeros(int(dur * SR))
    for _ in range(count):
        place(buf, metal(rng.uniform(1100, 2100), 0.12, rng, 0.04) * rng.uniform(0.3, 1.0), rng.uniform(0, dur - 0.12))
    return buf


def whoosh(dur, rng, f0, f1, width=0.9, env=((0, 0), (0.45, 1), (1, 0))):
    n = int(dur * SR)
    return normalize(sweep_noise(dur, f0, f1, rng, width), 1) * curve(n, list(env))


def fire(dur, rng, roar=1.0, crack=20):
    """Огонь: низкий гул-рокот с рваной амплитудой и треск угольков."""
    n = int(dur * SR)
    rumble = normalize(lowpass(noise(n, rng), 380), 1) * (0.7 + 0.3 * normalize(band(noise(n, rng), 3, 12), 1))
    hiss = normalize(band(noise(n, rng), 1000, 3600), 1) * 0.2
    return roar * rumble + hiss + crackle(dur, rng, crack, tail=dur) * 0.6


def squelch(dur, rng, lo=180, hi=1400, wet=1.0):
    """Хлюп: шум в полосе с рваной амплитудой + пара пузырей — мокрая вязкая масса."""
    n = int(dur * SR)
    body = normalize(band(noise(n, rng), lo, hi), 1)
    am = np.clip(normalize(band(noise(n, rng), 8, 35), 1), 0, 1)
    out = body * (0.3 + 0.7 * am)
    out += bubbles(dur, rng, int(4 * wet * dur / 0.3) + 1, lo * 1.2, hi * 0.8) * wet * 0.6
    return out


def echo_tube(x, delay_ms, gain=0.55, taps=6):
    """Пустота шлема/трубы: затухающие отражения через delay_ms (гребенчатый фильтр без обратной связи)."""
    d = int(delay_ms * SR / 1000)
    out = np.concatenate([x, np.zeros(d * taps)])
    for k in range(1, taps + 1):
        out[d * k:d * k + len(x)] += x * gain ** k
    return out[:len(x) + d * 2]


def mix(*parts):
    """Сложить куски разной длины: [(звук, время начала, громкость)]."""
    end = max(int(at * SR) + len(x) for x, at, _ in parts)
    buf = np.zeros(end + 10)
    for x, at, g in parts:
        place(buf, x * g, at)
    return buf


# --- Мохоспин: мирный травоядный великан с хоботком ---

@sfx("entity.mossback.ambient", 4)
def s_mossback_ambient(rng):
    d = rng.uniform(1.0, 1.6)
    hum = voice(d, rng, [(0, 95), (0.4, rng.uniform(105, 125)), (1, 85)], [(0, "u"), (0.5, "o"), (1, "u")], size=1.9,
                oq=0.7, sub=0.15, breath=0.2, nasal=0.6, env=[(0, 0), (0.15, 1), (0.7, 0.8), (1, 0)])
    snort = breath_noise(0.25, rng, 300, 2400, [(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((hum, 0, 0.9), (snort, d * rng.uniform(0.6, 0.85), 0.35 * rng.random())), 0.6, 0.2, room=0.9)


@sfx("entity.mossback.hurt", 3)
def s_mossback_hurt(rng):
    d = 0.45
    x = voice(d, rng, [(0, 170), (0.3, rng.uniform(250, 290)), (1, 150)], [(0, "o"), (0.3, "a"), (1, "o")], size=1.6,
              oq=0.55, jitter=0.03, sub=0.25, breath=0.25, env=[(0, 0), (0.08, 1), (0.6, 0.6), (1, 0)])
    return finish(x, 0.75, 0.15)


@sfx("entity.mossback.death")
def s_mossback_death(rng):
    d = 2.0
    moan = voice(d, rng, [(0, 210), (0.25, 160), (1, 60)], [(0, "a"), (0.4, "o"), (1, "u")], size=1.8, oq=0.65,
                 jitter=0.04, sub=0.35, breath=0.3, env=[(0, 0), (0.06, 1), (0.6, 0.6), (1, 0)])
    exhale = breath_noise(1.0, rng, 200, 1800, [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((moan, 0, 1.0), (exhale, 1.4, 0.35), (thud(0.4, 90, 40), 1.6, 0.5)), 0.8, 0.3, room=1.2)


@sfx("entity.mossback.bellow", 2)
def s_mossback_bellow(rng):
    """Трубный зов хоботком: яркие импульсы (узкая открытая фаза) — медный тембр, тон взлетает и опадает."""
    d = 1.5
    hi = rng.uniform(330, 380)
    x = voice(d, rng, [(0, 180), (0.18, hi), (0.7, hi * 0.92), (1, 190)], [(0, "o"), (0.2, "a"), (0.8, "a"), (1, "o")],
              size=1.3, oq=0.32, jitter=0.008, shimmer=0.05, breath=0.08, vib=(6.0, 0.012),
              env=[(0, 0), (0.12, 1), (0.75, 0.9), (1, 0)])
    rasp = voice(d, rng, [(0, 90), (0.18, hi / 2), (1, 95)], [(0, "r"), (1, "r")], size=1.6, oq=0.5, growl=0.6, sub=0.4,
                 env=[(0, 0), (0.15, 1), (0.6, 0.4), (1, 0)])
    return finish(mix((x, 0, 1.0), (rasp, 0, 0.3)), 0.85, 0.4, room=1.8)


@sfx("entity.mossback.graze", 2)
def s_mossback_graze(rng):
    """Срывает мох и жуёт: рвущиеся волокна (шорох с рывками) и глухое чавканье."""
    parts = []
    t = 0.05
    for _ in range(3):
        tear = normalize(band(noise(int(0.16 * SR), rng), 1200, 6000), 1) * curve(int(0.16 * SR), [(0, 0), (0.1, 1), (0.4, 0.5), (1, 0)])
        tear *= 0.5 + 0.5 * (rng.random(int(0.16 * SR)) > 0.7)
        parts.append((tear, t, 0.5))
        parts.append((thud(0.12, 160, 90) + squelch(0.12, rng, 300, 1200, 0.3) * 0.4, t + 0.2, 0.6))
        t += rng.uniform(0.38, 0.5)
    return finish(mix(*parts), 0.55, 0.1)


@sfx("entity.mossback.shear")
def s_mossback_shear(rng):
    snip = lambda: metal(rng.uniform(1500, 1900), 0.12, rng, 0.03) + normalize(band(noise(int(0.12 * SR), rng), 1500, 4500), 1) * decay(int(0.12 * SR), 0.01)
    rustle = normalize(band(noise(int(0.6 * SR), rng), 800, 5000), 1) * curve(int(0.6 * SR), [(0, 0), (0.15, 1), (1, 0)])
    return finish(mix((snip(), 0, 0.7), (snip(), 0.16, 0.7), (rustle, 0.08, 0.4)), 0.6, 0.1)


@sfx("entity.mossback.step", 4)
def s_mossback_step(rng):
    leaves = normalize(band(noise(int(0.2 * SR), rng), 900, 4500), 1) * curve(int(0.2 * SR), [(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((thud(0.25, rng.uniform(85, 110), 45), 0, 1.0), (leaves, 0.01, 0.25)), 0.55, 0.05)


# --- Вуалевый ловчий: вниз головой под кронами, щёлкает и шипит ---

@sfx("entity.veil_stalker.ambient", 4)
def s_stalker_ambient(rng):
    """Стрекот (частые щелчки сквозь узкую форманту) и шипящий выдох."""
    d = rng.uniform(0.7, 1.1)
    n = int(d * SR)
    clicks = np.zeros(n)
    rate = rng.uniform(18, 30)
    for k in range(int(d * rate * rng.uniform(0.5, 0.8))):
        at = k / rate + rng.uniform(0, 0.01)
        place(clicks, normalize(band(noise(int(0.008 * SR), rng), 1500, 7000), 1) * decay(int(0.008 * SR), 0.002), at)
    clicks = formant_filter(clicks, [(rng.uniform(1800, 2600), 500, 1.0), (4200.0, 900, 0.5)])
    clicks *= curve(n, [(0, 0.3), (0.4, 1), (1, 0.2)])
    hiss = breath_noise(0.6, rng, 2500, 8000, [(0, 0), (0.3, 1), (1, 0)])
    return finish(mix((normalize(clicks, 1), 0, 0.7), (hiss, d * 0.55, 0.35)), 0.5, 0.35, room=1.1)


@sfx("entity.veil_stalker.hurt", 3)
def s_stalker_hurt(rng):
    """Боль: сиплый вскрик с воздухом — без визга."""
    x = voice(0.42, rng, [(0, 360), (0.25, rng.uniform(470, 560)), (1, 290)], [(0, "e"), (0.4, "a"), (1, "o")], size=0.92,
              oq=0.6, jitter=0.03, shimmer=0.15, sub=0.25, breath=0.7, env=[(0, 0), (0.08, 1), (0.5, 0.5), (1, 0)])
    return finish(x, 0.65, 0.3, room=0.9)


@sfx("entity.veil_stalker.death")
def s_stalker_death(rng):
    d = 1.6
    wheeze = voice(d, rng, [(0, 900), (0.2, 700), (1, 220)], [(0, "i"), (0.5, "e"), (1, "a")], size=0.8, oq=0.5,
                   jitter=0.08, shimmer=0.25, sub=0.4, breath=0.9, env=[(0, 0), (0.05, 1), (0.6, 0.5), (1, 0)])
    flutter = normalize(band(noise(int(1.2 * SR), rng), 300, 3000), 1) * (0.5 + 0.5 * np.sin(2 * np.pi * 22 * tl(1.2))) \
        * curve(int(1.2 * SR), [(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((wheeze, 0, 1.0), (flutter, 0.4, 0.3)), 0.7, 0.4, room=1.3)


@sfx("entity.veil_stalker.climb", 3)
def s_stalker_climb(rng):
    """Цепкие когти по коре: неровные щелчки-царапки."""
    parts = []
    for k in range(rng.integers(4, 7)):
        n = int(0.05 * SR)
        scrape = normalize(band(noise(n, rng), 2000, 7000), 1) * curve(n, [(0, 0), (0.1, 1), (1, 0)])
        parts.append((scrape + metal(rng.uniform(900, 1400), 0.05, rng, 0.01) * 0.3, k * rng.uniform(0.07, 0.11), rng.uniform(0.4, 0.9)))
    return finish(mix(*parts), 0.45, 0.1)


@sfx("entity.veil_stalker.drop", 2)
def s_stalker_drop(rng):
    """Срыв с нити: гул падения, хлопок вуалей и сиплый выкрик."""
    fall = whoosh(0.5, rng, 260, 1100, env=((0, 0), (0.7, 1), (1, 0.3)))
    snap = normalize(band(noise(int(0.15 * SR), rng), 200, 1400), 1) * decay(int(0.15 * SR), 0.035)
    shriek = voice(0.5, rng, [(0, 330), (0.3, 520), (1, 250)], [(0, "o"), (0.3, "e"), (1, "o")], size=0.95, oq=0.6,
                   jitter=0.03, sub=0.25, growl=0.2, breath=0.6, env=[(0, 0), (0.12, 1), (1, 0)])
    return finish(mix((fall, 0, 0.7), (snap, 0.42, 0.8), (shriek, 0.12, 0.5)), 0.7, 0.2)


@sfx("entity.veil_stalker.veil")
def s_stalker_veil(rng):
    """Растворяется в вуалях: шелест ткани и мерцающий поднимающийся звон, тающий в тишину."""
    d = 1.4
    swish = whoosh(0.6, rng, 500, 3000, env=((0, 0), (0.4, 1), (1, 0)))
    shimmer = np.zeros(int(d * SR))
    for k in range(9):
        place(shimmer, fm_bell(midi(84 + k * 2 + rng.integers(0, 2)), 0.5, 0.8, 2.0, 0.25) * (1 - k / 11), 0.15 + k * 0.1)
    return finish(mix((swish, 0, 0.7), (shimmer, 0.1, 0.25)), 0.55, 0.5, room=1.6)


# --- Призмовая медуза: стеклянный колокол ---

PRISM_NOTES = (76, 79, 81, 83, 86, 88)  # пентатоника: звенят вразнобой, но не фальшиво


@sfx("entity.prism_jelly.ambient", 4)
def s_prism_ambient(rng):
    d = 2.2
    notes = rng.choice(PRISM_NOTES, 3, replace=False)
    parts = [(glass(midi(int(m)), 1.6, rng, 0.9, 0.7), k * rng.uniform(0.25, 0.45), 0.5 - k * 0.1) for k, m in enumerate(notes)]
    hum = np.sin(2 * np.pi * midi(int(notes[0]) - 24) * tl(d)) * curve(int(d * SR), [(0, 0), (0.4, 1), (1, 0)])
    return finish(mix(*parts, (hum, 0, 0.12)), 0.45, 0.45, room=1.8)


@sfx("entity.prism_jelly.hurt", 3)
def s_prism_hurt(rng):
    m = int(rng.choice(PRISM_NOTES))
    crack = normalize(band(noise(int(0.05 * SR), rng), 1200, 4200), 1) * decay(int(0.05 * SR), 0.008)
    ding = glass(midi(m), 0.7, rng, 0.35) + glass(midi(m) * 1.06, 0.7, rng, 0.3) * 0.7  # полутон — «больно» звенит
    return finish(mix((crack, 0, 0.6), (ding, 0.005, 0.8)), 0.65, 0.3, room=1.0)


@sfx("entity.prism_jelly.death")
def s_prism_death(rng):
    crack = normalize(band(noise(int(0.12 * SR), rng), 1500, 10000), 1) * decay(int(0.12 * SR), 0.02)
    body = glass(midi(64), 1.5, rng, 0.6) * 0.6
    tinkle = shatter(1.6, rng, 40, 2200, 6500)
    sigh = tone_sweep(1.2, 700, 180) * curve(int(1.2 * SR), [(0, 0), (0.1, 1), (1, 0)]) * 0.2
    return finish(mix((crack, 0, 0.8), (body, 0, 0.6), (tinkle, 0.03, 0.8), (sigh, 0.1, 1.0)), 0.8, 0.45, room=1.6)


@sfx("entity.prism_jelly.charge", 2)
def s_prism_charge(rng):
    """Накопление: быстрая восходящая стеклянная арпеджио и растущий дрожащий гул."""
    d = 1.2
    parts = []
    for k in range(10):
        m = PRISM_NOTES[k % len(PRISM_NOTES)] + 12 * (k // len(PRISM_NOTES))
        parts.append((glass(midi(m), 0.5, rng, 0.25, 0.6), k * 0.1, 0.25 + 0.05 * k))
    n = int(d * SR)
    hum = tone_sweep(d, 220, 440) * (0.6 + 0.4 * np.sin(2 * np.pi * curve(n, [(0, 6), (1, 22)]).cumsum() / SR)) * curve(n, [(0, 0), (1, 1)])
    return finish(mix(*parts, (hum, 0, 0.3)), 0.6, 0.3, room=1.2)


@sfx("entity.prism_jelly.shoot", 2)
def s_prism_shoot(rng):
    """Три осколка веером: мягкие стеклянные «пью» вниз."""
    parts = []
    for k in range(3):
        d = 0.32
        f = rng.uniform(1000, 1250)
        parts.append((tone_sweep(d, f, f * 0.42) * np.exp(-tl(d) / 0.08) * smooth_env(int(d * SR), int(0.004 * SR), 0), k * 0.055, 0.45))
        parts.append((glass(midi(int(rng.choice((76, 79, 81)))), 0.5, rng, 0.16, 0.5), k * 0.055, 0.25))
        parts.append((whoosh(0.2, rng, 1500, 500, 0.8, ((0, 0), (0.2, 1), (1, 0))), k * 0.055, 0.2))
    return finish(mix(*parts), 0.55, 0.25)


@sfx("entity.prism_jelly.pulse")
def s_prism_pulse(rng):
    """Резонанс: низкий стеклянный «вомм» с волной и звенящий хвост."""
    d = 1.8
    n = int(d * SR)
    womm = glass(midi(43), d, rng, 0.9, 0.5) * (1 + 0.3 * np.sin(2 * np.pi * 7 * tl(d)))
    sweep = tone_sweep(0.5, 120, 45) * np.exp(-tl(0.5) / 0.15)
    ring = glass(midi(79), d, rng, 1.2, 1.2) * 0.4
    return finish(mix((womm, 0, 0.8), (sweep, 0, 0.6), (ring, 0.05, 0.6), (whoosh(0.6, rng, 300, 2000), 0, 0.25)), 0.85, 0.5, room=1.8)


# --- Пепельный ревенант: пустые латы с пламенем душ ---

def helmet_voice(dur, rng, f0, vowels, growl=0.5, env=None, breath=0.4):
    """Голос из шлема: рычащее горло + гулкие отражения в металле."""
    x = voice(dur, rng, f0, vowels, size=1.5, oq=0.55, jitter=0.03, shimmer=0.15, sub=0.4, growl=growl, breath=breath,
              env=env)
    return echo_tube(x, rng.uniform(3.5, 5.0), 0.5, 5)


@sfx("entity.ash_revenant.ambient", 4)
def s_revenant_ambient(rng):
    d = rng.uniform(1.4, 2.0)
    breath_in = helmet_voice(d, rng, [(0, 70), (0.5, rng.uniform(80, 95)), (1, 65)], [(0, "u"), (0.5, "o"), (1, "u")],
                             growl=0.4, breath=0.9, env=[(0, 0), (0.3, 1), (0.8, 0.7), (1, 0)])
    embers = crackle(d, rng, 12, tail=d)
    creak = metal(rng.uniform(300, 420), 0.4, rng, 0.2) * curve(int(0.4 * SR), [(0, 0), (0.3, 1), (1, 0)])
    return finish(mix((breath_in, 0, 0.8), (embers, 0, 0.25), (creak, d * rng.uniform(0.3, 0.6), 0.25)), 0.55, 0.3, room=1.2)


@sfx("entity.ash_revenant.hurt", 3)
def s_revenant_hurt(rng):
    grunt = helmet_voice(0.4, rng, [(0, 140), (0.3, 120), (1, 80)], [(0, "a"), (1, "o")], growl=0.6,
                         env=[(0, 0), (0.08, 1), (1, 0)])
    return finish(mix((clank(rng.uniform(420, 560), rng), 0, 0.8), (grunt, 0.02, 0.7), (crackle(0.4, rng, 8), 0, 0.3)), 0.75, 0.2)


@sfx("entity.ash_revenant.death")
def s_revenant_death(rng):
    """Окончательная гибель: долгий стон из шлема, латы рассыпаются, пламя гаснет с шипением."""
    moan = helmet_voice(1.8, rng, [(0, 130), (0.3, 110), (1, 45)], [(0, "a"), (0.5, "o"), (1, "u")], growl=0.7,
                        env=[(0, 0), (0.05, 1), (0.7, 0.5), (1, 0)])
    parts = [(moan, 0, 0.8), (whoosh(1.2, rng, 3000, 300, env=((0, 1), (1, 0))), 0.6, 0.3)]
    for k in range(7):
        parts.append((clank(rng.uniform(250, 700), rng, 0.5, 0.2), 0.9 + k * rng.uniform(0.06, 0.12), rng.uniform(0.3, 0.6)))
    return finish(mix(*parts), 0.85, 0.35, room=1.4)


@sfx("entity.ash_revenant.collapse")
def s_revenant_collapse(rng):
    """Первая гибель: латы со звоном оседают грудой, пламя опадает в пепел — но угли ещё тлеют."""
    parts = [(whoosh(0.8, rng, 2400, 250, env=((0, 1), (1, 0))), 0, 0.4), (thud(0.5, 110, 50), 0.25, 0.7)]
    for k in range(9):
        parts.append((clank(rng.uniform(260, 820), rng, 0.45, 0.18), 0.05 + k * rng.uniform(0.04, 0.09), rng.uniform(0.3, 0.7)))
    parts.append((crackle(1.6, rng, 20, tail=0.8), 0.3, 0.35))
    return finish(mix(*parts), 0.85, 0.3, room=1.2)


@sfx("entity.ash_revenant.reform")
def s_revenant_reform(rng):
    """Встаёт из пепла: вихрь пламени нарастает, латы со звоном собираются, рёв из шлема."""
    rise = fire(1.4, rng, 1.0, 25) * curve(int(1.4 * SR), [(0, 0), (0.8, 1), (1, 0.6)])
    swirl = whoosh(1.2, rng, 250, 2600, env=((0, 0), (0.85, 1), (1, 0)))
    parts = [(rise, 0, 0.5), (swirl, 0, 0.5)]
    for k in range(6):
        parts.append((clank(rng.uniform(380, 900), rng, 0.4, 0.15), 0.55 + k * 0.08, 0.45))
    roar = helmet_voice(1.3, rng, [(0, 90), (0.25, 170), (0.7, 150), (1, 80)], [(0, "o"), (0.25, "a"), (1, "o")], growl=0.9,
                        env=[(0, 0), (0.15, 1), (0.7, 0.8), (1, 0)])
    parts.append((roar, 1.0, 0.9))
    parts.append((thud(0.6, 70, 30), 1.0, 0.8))
    return finish(mix(*parts), 0.9, 0.4, room=1.6)


@sfx("entity.ash_revenant.swing", 2)
def s_revenant_swing(rng):
    return finish(mix((whoosh(0.45, rng, 300, 1400), 0, 0.8), (fire(0.45, rng, 0.4, 4), 0, 0.3)), 0.6, 0.1)


@sfx("entity.ash_revenant.slash", 2)
def s_revenant_slash(rng):
    """Широкий взмах пламенным клинком: свист, шипение огня, звон стали."""
    hiss = normalize(band(noise(int(0.5 * SR), rng), 2500, 9000), 1) * curve(int(0.5 * SR), [(0, 0), (0.3, 1), (1, 0)])
    return finish(mix((whoosh(0.5, rng, 400, 2200), 0, 0.8), (hiss, 0.05, 0.35), (fire(0.6, rng, 0.6, 8), 0.1, 0.4),
                      (metal(rng.uniform(1900, 2300), 0.4, rng, 0.25), 0.18, 0.2)), 0.75, 0.2)


@sfx("entity.ash_revenant.cleave")
def s_revenant_cleave(rng):
    """Удар сверху: клинок врезается в землю, трещина с огненным рёвом бежит вперёд."""
    impact = thud(0.8, 90, 28) + normalize(band(noise(int(0.8 * SR), rng), 80, 900), 1) * decay(int(0.8 * SR), 0.12) * 0.7
    crack = crackle(0.9, rng, 35, 600, 4000, 0.15)
    roar = fire(1.3, rng, 1.2, 25) * curve(int(1.3 * SR), [(0, 0), (0.15, 1), (1, 0)])
    return finish(mix((whoosh(0.3, rng, 300, 1200), 0, 0.5), (impact, 0.25, 1.0), (crack, 0.3, 0.6),
                      (clank(1400, rng, 0.6, 0.3), 0.25, 0.35), (roar, 0.32, 0.7)), 0.9, 0.3, room=1.4)


@sfx("entity.ash_revenant.step", 4)
def s_revenant_step(rng):
    return finish(mix((thud(0.25, rng.uniform(75, 95), 40), 0, 1.0), (clank(rng.uniform(600, 900), rng, 0.3, 0.08), 0.01, 0.25),
                      (chain_rattle(0.2, rng, 3), 0.03, 0.15)), 0.55, 0.06)


# --- Тинник: зарытый в ил хищник с приманкой ---

@sfx("entity.mire_lurker.ambient", 4)
def s_lurker_ambient(rng):
    """Низкое кваканье: горловой мешок (носовой гул), удвоение периода, пара «ква» подряд."""
    parts = []
    t = 0.0
    for _ in range(rng.integers(2, 4)):
        d = rng.uniform(0.22, 0.32)
        f = rng.uniform(70, 90)
        x = voice(d, rng, [(0, f * 1.2), (0.3, f), (1, f * 0.85)], [(0, "o"), (0.4, "a"), (1, "u")], size=2.2, oq=0.6,
                  jitter=0.03, sub=0.5, growl=0.3, breath=0.1, nasal=1.2, env=[(0, 0), (0.12, 1), (0.6, 0.8), (1, 0)])
        parts.append((x, t, 1.0))
        t += d + rng.uniform(0.05, 0.12)
    return finish(mix(*parts, (bubbles(t, rng, 4, 200, 500), 0.05, 0.3)), 0.6, 0.25, room=1.0)


@sfx("entity.mire_lurker.hurt", 3)
def s_lurker_hurt(rng):
    x = voice(0.4, rng, [(0, 220), (0.25, 300), (1, 140)], [(0, "a"), (0.3, "e"), (1, "o")], size=1.8, oq=0.5, jitter=0.05,
              sub=0.5, growl=0.4, breath=0.3, nasal=0.6, env=[(0, 0), (0.08, 1), (0.6, 0.5), (1, 0)])
    return finish(mix((x, 0, 1.0), (squelch(0.3, rng, 200, 1200, 0.6), 0, 0.4)), 0.75, 0.15)


@sfx("entity.mire_lurker.death")
def s_lurker_death(rng):
    gurgle = voice(1.6, rng, [(0, 160), (0.3, 110), (1, 40)], [(0, "a"), (0.5, "o"), (1, "u")], size=2.0, oq=0.6, jitter=0.08,
                   sub=0.6, growl=0.8, breath=0.4, nasal=0.8, env=[(0, 0), (0.05, 1), (0.6, 0.5), (1, 0)])
    return finish(mix((gurgle, 0, 0.9), (bubbles(1.8, rng, 22, 120, 420, (0.05, 0.14)), 0.4, 0.6),
                      (squelch(0.8, rng, 150, 900, 1.0), 1.0, 0.4)), 0.8, 0.3, room=1.2)


@sfx("entity.mire_lurker.bubble", 3)
def s_lurker_bubble(rng):
    """Под илом: редкие тяжёлые «блюп» из глубины."""
    return finish(bubbles(1.2, rng, rng.integers(3, 6), 110, 320, (0.08, 0.18), (0.4, 1.2)), 0.5, 0.25, room=0.8)


@sfx("entity.mire_lurker.submerge", 2)
def s_lurker_submerge(rng):
    """Зарывается: вязкое засасывание, тон хлюпа опускается, пара пузырей сверху."""
    d = 0.9
    slurp = squelch(d, rng, 150, 1100, 0.6) * curve(int(d * SR), [(0, 0), (0.2, 1), (1, 0)])
    suck = tone_sweep(0.5, 420, 120) * curve(int(0.5 * SR), [(0, 0), (0.3, 1), (1, 0)]) * 0.4
    return finish(mix((slurp, 0, 0.8), (suck, 0.1, 1.0), (bubbles(0.5, rng, 5, 180, 400), 0.55, 0.5)), 0.65, 0.2)


@sfx("entity.mire_lurker.emerge", 2)
def s_lurker_emerge(rng):
    """Выскакивает из ила: взрыв брызг, шлепок и кваканье-рык."""
    burst = squelch(0.6, rng, 200, 2500, 1.2) * curve(int(0.6 * SR), [(0, 0), (0.05, 1), (1, 0)])
    splash = normalize(band(noise(int(0.5 * SR), rng), 1500, 7000), 1) * decay(int(0.5 * SR), 0.12)
    croak = voice(0.5, rng, [(0, 110), (0.3, 150), (1, 90)], [(0, "o"), (0.3, "a"), (1, "o")], size=2.0, oq=0.55, sub=0.5,
                  growl=0.6, nasal=1.0, env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((burst, 0, 0.8), (splash, 0.02, 0.4), (thud(0.4, 120, 50), 0, 0.6), (croak, 0.18, 0.8)), 0.85, 0.25)


@sfx("entity.mire_lurker.tongue", 2)
def s_lurker_tongue(rng):
    """Язык-лассо: влажный упругий «фьють» туда и шлепок."""
    out = whoosh(0.22, rng, 700, 3200, env=((0, 0), (0.6, 1), (1, 0)))
    elastic = tone_sweep(0.2, 900, 300) * np.exp(-tl(0.2) / 0.07)
    slap = squelch(0.15, rng, 400, 3000, 0.4) * decay(int(0.15 * SR), 0.03)
    return finish(mix((out, 0, 0.6), (elastic, 0.02, 0.4), (slap, 0.2, 0.8)), 0.7, 0.1)


@sfx("entity.mire_lurker.bite", 2)
def s_lurker_bite(rng):
    """Захлопывает пасть: глухой хлопок челюстей и хлюп."""
    clap = thud(0.15, 260, 120) + normalize(band(noise(int(0.15 * SR), rng), 600, 3500), 1) * decay(int(0.15 * SR), 0.015)
    return finish(mix((clap, 0, 1.0), (squelch(0.3, rng, 250, 1500, 0.8), 0.03, 0.5)), 0.75, 0.1)


@sfx("entity.mire_lurker.spit", 2)
def s_lurker_spit(rng):
    """Харкает слизью: горловой «кх», вязкий выстрел."""
    hawk = voice(0.25, rng, [(0, 140), (1, 110)], [(0, "r"), (1, "a")], size=1.8, oq=0.5, sub=0.6, growl=0.8, breath=0.9,
                 env=[(0, 0), (0.3, 1), (1, 0)])
    shot = whoosh(0.3, rng, 1500, 500, env=((0, 0), (0.15, 1), (1, 0)))
    return finish(mix((hawk, 0, 0.7), (shot, 0.2, 0.6), (squelch(0.2, rng, 300, 1800, 0.6), 0.2, 0.5)), 0.7, 0.15)


@sfx("entity.mire_lurker.splat", 2)
def s_lurker_splat(rng):
    return finish(mix((squelch(0.35, rng, 200, 2200, 1.2) * decay(int(0.35 * SR), 0.1), 0, 1.0), (thud(0.2, 180, 80), 0, 0.5)), 0.7, 0.12)


@sfx("entity.mire_lurker.step", 4)
def s_lurker_step(rng):
    return finish(mix((squelch(0.22, rng, 200, 1300, 0.5) * curve(int(0.22 * SR), [(0, 0), (0.1, 1), (1, 0)]), 0, 0.8),
                      (thud(0.15, 140, 70), 0, 0.4)), 0.45, 0.05)


# ---------- Звери дальних земель (п. 4.102) ----------

def wing_buzz(dur, rng, f0, env, rough=0.3):
    """Жужжание надкрыльев: узкие импульсы (зубья пилы) с дрожью частоты, сквозь две жёсткие форманты хитина."""
    n = int(dur * SR)
    f = curve(n, f0) * (1 + 0.02 * normalize(band(noise(n, rng), 3, 18), 1))
    ph = np.cumsum(f) / SR
    saw = 2 * (ph % 1) - 1
    x = formant_filter(saw, [(rng.uniform(900, 1300), 400, 1.0), (rng.uniform(2000, 2600), 900, 0.35)])
    x = normalize(x, 1) * (1 + rough * normalize(band(noise(n, rng), 20, 60), 1))
    return x * curve(n, env)


def chitin(freq, rng, dur=0.08):
    """Щелчок хитина: короткий сухой треск-«ток» с полым призвуком."""
    n = int(dur * SR)
    return (normalize(band(noise(n, rng), freq * 0.6, freq * 2.5), 1) * decay(n, dur * 0.18)
            + metal(freq, dur, rng, dur * 0.3) * 0.5)


def snow_crunch(dur, rng, grains=26):
    """Хруст наста: плотная осыпь щелчков в средних частотах поверх сжатого шороха."""
    n = int(dur * SR)
    body = normalize(band(noise(n, rng), 600, 4500), 1) * curve(n, [(0, 0), (0.08, 1), (0.5, 0.6), (1, 0)])
    return body * 0.5 + crackle(dur, rng, grains, 900, 5000, dur * 0.6) * 0.8


def splash(dur, rng, lo=500, hi=5000, drops=6):
    n = int(dur * SR)
    burst = normalize(band(noise(n, rng), lo, hi), 1) * curve(n, [(0, 0), (0.04, 1), (0.3, 0.4), (1, 0)])
    return burst + bubbles(dur, rng, drops, 300, 900, (0.02, 0.06)) * 0.5


def flaps(count, rng, period, lo=180, hi=1600):
    """Мах больших крыльев: глухие воздушные толчки с коротким «фф» на взмахе."""
    parts = []
    for k in range(count):
        d = period * 0.85
        push = normalize(band(noise(int(d * SR), rng), lo, hi), 1) * curve(int(d * SR), [(0, 0), (0.25, 1), (1, 0)])
        parts.append((push + thud(d, 110, 60) * 0.4, k * period * rng.uniform(0.95, 1.05), 1 - 0.1 * k))
    return mix(*parts)


def purr(dur, rng, f=26, rate=1.6, size=1.3):
    """Мурлыканье: очень низкое дрожащее горло, громче на вдохе и выдохе (раз в ~0,6 с)."""
    n = int(dur * SR)
    x = voice(dur, rng, [(0, f), (1, f * 0.95)], [(0, "u"), (0.5, "o"), (1, "u")], size=size, oq=0.3, jitter=0.06,
              shimmer=0.2, breath=0.5, env=[(0, 0), (0.08, 1), (0.9, 1), (1, 0)])
    am = 0.35 + 0.65 * np.abs(np.sin(np.pi * rate * np.arange(n) / SR + rng.random()))
    return x * am


def hiss_noise(dur, rng, env=((0, 0), (0.06, 1), (0.6, 0.8), (1, 0))):
    n = int(dur * SR)
    return normalize(band(noise(n, rng), 1100, 4600), 1) * curve(n, list(env))


# --- Медовик: большой мирный зверь медового леса ---

@sfx("entity.honey_bruin.ambient", 4)
def s_bruin_ambient(rng):
    """Добродушное ворчание с закрытым ртом и пара шумных вдохов носом."""
    d = rng.uniform(0.9, 1.4)
    hum = voice(d, rng, [(0, 85), (0.4, rng.uniform(100, 118)), (1, 80)], [(0, "u"), (0.5, "o"), (1, "u")], size=2.1,
                oq=0.6, jitter=0.025, sub=0.25, growl=0.2, breath=0.2, nasal=0.8, env=[(0, 0), (0.15, 1), (0.7, 0.8), (1, 0)])
    sniffs = [(breath_noise(0.09, rng, 900, 5000, [(0, 0), (0.2, 1), (1, 0)]), d + 0.08 + k * 0.16, 0.3) for k in range(rng.integers(0, 3))]
    return finish(mix((hum, 0, 0.9), *sniffs), 0.6, 0.2, room=0.9)


@sfx("entity.honey_bruin.hurt", 3)
def s_bruin_hurt(rng):
    x = voice(0.45, rng, [(0, 180), (0.25, rng.uniform(240, 280)), (1, 130)], [(0, "o"), (0.3, "a"), (1, "o")], size=1.9,
              oq=0.5, jitter=0.04, sub=0.35, growl=0.5, breath=0.3, env=[(0, 0), (0.07, 1), (0.6, 0.5), (1, 0)])
    return finish(x, 0.78, 0.15)


@sfx("entity.honey_bruin.death")
def s_bruin_death(rng):
    moan = voice(2.0, rng, [(0, 200), (0.25, 150), (1, 50)], [(0, "a"), (0.4, "o"), (1, "u")], size=2.0, oq=0.6,
                 jitter=0.05, sub=0.4, growl=0.5, breath=0.35, env=[(0, 0), (0.05, 1), (0.6, 0.55), (1, 0)])
    exhale = breath_noise(1.0, rng, 200, 1600, [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((moan, 0, 1.0), (exhale, 1.5, 0.35), (thud(0.5, 85, 35), 1.7, 0.7)), 0.82, 0.3, room=1.2)


@sfx("entity.honey_bruin.step", 4)
def s_bruin_step(rng):
    rustle = normalize(band(noise(int(0.2 * SR), rng), 1500, 6000), 1) * curve(int(0.2 * SR), [(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((thud(0.28, rng.uniform(70, 85), 38), 0, 1.0), (rustle, 0.01, 0.12)), 0.5, 0.05)


@sfx("entity.honey_bruin.roar", 2)
def s_bruin_roar(rng):
    """Встаёт на дыбы и ревёт: рык в два горла (второе — октавой ниже), тон взлетает и опадает, гулкая поляна."""
    d = rng.uniform(1.5, 1.8)
    pts = [(0, 110), (0.2, rng.uniform(185, 205)), (0.7, 170), (1, 85)]
    path = [(0, "r"), (0.15, "a"), (0.75, "a"), (1, "o")]
    env = [(0, 0), (0.12, 1), (0.75, 0.85), (1, 0)]
    a = voice(d, rng, pts, path, size=2.2, oq=0.45, jitter=0.03, shimmer=0.12, sub=0.4, growl=0.9, breath=0.35, env=env)
    b = voice(d, rng, [(t, v / 2) for t, v in pts], path, size=2.6, oq=0.5, sub=0.5, growl=1.0, breath=0.2, env=env)
    return finish(mix((a, 0, 1.0), (b, 0.02, 0.55)), 0.92, 0.4, room=1.8)


@sfx("entity.honey_bruin.growl", 2)
def s_bruin_growl(rng):
    """Низкое предупреждающее рычание: хрип с рваной амплитудой."""
    d = rng.uniform(1.0, 1.4)
    x = voice(d, rng, [(0, 70), (0.5, rng.uniform(80, 90)), (1, 68)], [(0, "r"), (0.5, "o"), (1, "r")], size=2.3, oq=0.5,
              jitter=0.05, shimmer=0.2, sub=0.5, growl=1.0, breath=0.3, env=[(0, 0), (0.2, 1), (0.8, 0.9), (1, 0)])
    return finish(x, 0.75, 0.2)


@sfx("entity.honey_bruin.swipe", 2)
def s_bruin_swipe(rng):
    grunt = voice(0.3, rng, [(0, 160), (1, 120)], [(0, "a"), (1, "o")], size=2.0, oq=0.5, sub=0.4, growl=0.6,
                  env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((whoosh(0.4, rng, 280, 1500), 0, 0.8), (grunt, 0.02, 0.6)), 0.7, 0.12)


@sfx("entity.honey_bruin.throw", 2)
def s_bruin_throw(rng):
    """Зачерпнул мёд и швырнул: вязкий отрыв, натужное «хх» и свист кома."""
    heave = voice(0.4, rng, [(0, 120), (0.4, 170), (1, 110)], [(0, "o"), (0.4, "a"), (1, "a")], size=2.0, oq=0.5, sub=0.4,
                  growl=0.7, breath=0.5, env=[(0, 0), (0.3, 1), (1, 0)])
    tear = squelch(0.3, rng, 150, 1200, 0.8) * curve(int(0.3 * SR), [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((tear, 0, 0.6), (heave, 0.1, 0.8), (whoosh(0.45, rng, 1200, 400), 0.3, 0.6)), 0.75, 0.15)


@sfx("entity.honey_bruin.splat", 2)
def s_bruin_splat(rng):
    """Ком мёда разбивается: густой липкий шлепок с тянущимся хвостом."""
    n = int(0.6 * SR)
    goo = squelch(0.6, rng, 120, 1500, 1.0) * curve(n, [(0, 0), (0.03, 1), (0.3, 0.45), (1, 0)])
    return finish(mix((goo, 0, 1.0), (thud(0.25, 150, 70), 0, 0.6)), 0.72, 0.12)


@sfx("entity.honey_bruin.sniff", 3)
def s_bruin_sniff(rng):
    """Принюхивается: три-пять коротких втягиваний носом."""
    parts = []
    t = 0.0
    for _ in range(rng.integers(3, 6)):
        d = rng.uniform(0.07, 0.11)
        parts.append((breath_noise(d, rng, 700, 4500, [(0, 0), (0.3, 1), (1, 0)]), t, rng.uniform(0.6, 1.0)))
        t += d + rng.uniform(0.04, 0.09)
    return finish(mix(*parts), 0.5, 0.1)


@sfx("entity.honey_bruin.lick", 2)
def s_bruin_lick(rng):
    """Лакомится мёдом из гнезда: влажные причмокивания и довольное «ммм»."""
    parts = [(squelch(0.14, rng, 400, 2500, 0.5) * decay(int(0.14 * SR), 0.05), k * rng.uniform(0.22, 0.3), 0.7) for k in range(3)]
    mm = voice(0.6, rng, [(0, 120), (0.5, 135), (1, 110)], [(0, "u"), (1, "u")], size=2.0, oq=0.65, nasal=1.2, breath=0.1,
               env=[(0, 0), (0.2, 1), (1, 0)])
    return finish(mix(*parts, (mm, 0.8, 0.6)), 0.6, 0.15)


@sfx("entity.honey_bruin.content", 2)
def s_bruin_content(rng):
    """Сытое урчание и долгий выдох — подобрел."""
    d = 1.4
    rumble = voice(d, rng, [(0, 95), (0.3, 118), (0.7, 108), (1, 88)], [(0, "o"), (0.5, "u"), (1, "u")], size=2.1, oq=0.7,
                   jitter=0.02, sub=0.2, nasal=1.0, breath=0.15, vib=(4.5, 0.02), env=[(0, 0), (0.2, 1), (0.8, 0.8), (1, 0)])
    sigh = breath_noise(0.8, rng, 250, 2000, [(0, 0), (0.15, 1), (1, 0)])
    return finish(mix((rumble, 0, 0.9), (sigh, d - 0.3, 0.3)), 0.6, 0.25, room=1.0)


# --- Солнечный скарабей: катает сияющий шар ---

@sfx("entity.sun_scarab.ambient", 4)
def s_scarab_ambient(rng):
    """Сухой стрекот жвал и короткое жужжание надкрыльев."""
    d = rng.uniform(0.5, 0.8)
    clicks = [(chitin(rng.uniform(2200, 3400), rng, 0.04), k / rng.uniform(16, 24), rng.uniform(0.4, 0.9))
              for k in range(int(d * 14))]
    bz = wing_buzz(0.35, rng, [(0, 170), (1, 190)], [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix(*clicks, (bz, d * rng.uniform(0.3, 0.8), 0.35 * rng.random())), 0.45, 0.15)


@sfx("entity.sun_scarab.hurt", 3)
def s_scarab_hurt(rng):
    crack = chitin(rng.uniform(1300, 1800), rng, 0.12)
    squeak = voice(0.22, rng, [(0, 650), (0.3, 820), (1, 520)], [(0, "e"), (1, "i")], size=0.6, oq=0.4, jitter=0.04,
                   breath=0.4, env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((crack, 0, 0.9), (squeak, 0.03, 0.6), (crackle(0.25, rng, 8, 2000, 7000, 0.1), 0, 0.4)), 0.7, 0.12)


@sfx("entity.sun_scarab.death")
def s_scarab_death(rng):
    """Жужжание глохнет и падает, хитин трескается, шар гаснет с шипением."""
    bz = wing_buzz(1.2, rng, [(0, 200), (1, 60)], [(0, 1), (0.6, 0.6), (1, 0)], rough=0.6)
    fade = whoosh(1.0, rng, 4000, 600, env=((0, 0.8), (1, 0)))
    return finish(mix((bz, 0, 0.7), (chitin(1500, rng, 0.15), 0.1, 0.8), (chitin(1100, rng, 0.15), 0.35, 0.6),
                      (fade, 0.4, 0.35), (thud(0.3, 140, 60), 1.0, 0.6)), 0.78, 0.25)


@sfx("entity.sun_scarab.step", 4)
def s_scarab_step(rng):
    taps = [(chitin(rng.uniform(2500, 3800), rng, 0.03), k * rng.uniform(0.045, 0.07), rng.uniform(0.4, 1.0)) for k in range(3)]
    return finish(mix(*taps), 0.3, 0.03)


@sfx("entity.sun_scarab.sleep", 2)
def s_scarab_sleep(rng):
    """Спит: медленное сонное гудение, то тише, то громче."""
    d = 2.0
    bz = wing_buzz(d, rng, [(0, 70), (1, 64)], [(0, 0), (0.3, 0.8), (0.5, 0.4), (0.8, 0.8), (1, 0)], rough=0.1)
    return finish(lowpass(bz, 1400), 0.25, 0.2)


@sfx("entity.sun_scarab.buzz", 3)
def s_scarab_buzz(rng):
    """Раскрывает надкрылья: жужжание набирает тон."""
    d = rng.uniform(0.7, 1.0)
    bz = wing_buzz(d, rng, [(0, 150), (0.3, rng.uniform(210, 240)), (1, 220)], [(0, 0), (0.15, 1), (0.85, 0.9), (1, 0)])
    return finish(mix((bz, 0, 1.0), (chitin(2600, rng, 0.05), 0, 0.5)), 0.6, 0.15)


@sfx("entity.sun_scarab.flare", 2)
def s_scarab_flare(rng):
    """Шар вспыхивает: нарастающий солнечный гул, звонкий удар света и огненный хвост."""
    d = 1.6
    swell = whoosh(0.7, rng, 300, 5000, env=((0, 0), (0.9, 1), (1, 0.6)))
    chime = mix((glass(midi(84), d, rng, 0.9, 1.2), 0, 0.7), (glass(midi(91), d, rng, 0.7, 1.0), 0.01, 0.45),
                (fm_bell(midi(72), d, 3.0, 1.41, 0.5), 0, 0.5))
    burn = fire(1.0, rng, 0.8, 18) * curve(int(1.0 * SR), [(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((swell, 0, 0.6), (chime, 0.6, 0.9), (burn, 0.62, 0.5), (thud(0.4, 160, 60), 0.6, 0.5)), 0.88, 0.45, room=1.6)


@sfx("entity.sun_scarab.ram", 2)
def s_scarab_ram(rng):
    """Разгоняется: жужжание взлетает, лапки скребут землю."""
    bz = wing_buzz(0.9, rng, [(0, 140), (1, 320)], [(0, 0), (0.3, 1), (1, 0.8)], rough=0.4)
    scrape = normalize(band(noise(int(0.6 * SR), rng), 1200, 5000), 1) * curve(int(0.6 * SR), [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((bz, 0, 0.9), (scrape, 0.05, 0.35), (crackle(0.6, rng, 12, 1500, 6000, 0.4), 0, 0.4)), 0.75, 0.15)


@sfx("entity.sun_scarab.ram_hit", 2)
def s_scarab_ram_hit(rng):
    return finish(mix((chitin(rng.uniform(900, 1200), rng, 0.2), 0, 1.0), (thud(0.4, 170, 55), 0, 0.9),
                      (crackle(0.4, rng, 10, 1500, 6000, 0.15), 0.01, 0.5)), 0.85, 0.2)


# --- Инеевый олень: снежные равнины, морозное дыхание ---

@sfx("entity.frost_stag.ambient", 4)
def s_stag_ambient(rng):
    """Тихий низкий зов и выдох паром."""
    d = rng.uniform(0.5, 0.8)
    call = voice(d, rng, [(0, 150), (0.3, rng.uniform(190, 215)), (1, 140)], [(0, "o"), (0.4, "e"), (1, "o")], size=1.5,
                 oq=0.55, jitter=0.02, sub=0.15, breath=0.3, nasal=0.4, env=[(0, 0), (0.15, 1), (0.6, 0.8), (1, 0)])
    puff = breath_noise(0.4, rng, 1200, 7000, [(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((call, 0, 0.85), (puff, d + 0.05, 0.25)), 0.55, 0.25, room=1.2)


@sfx("entity.frost_stag.hurt", 3)
def s_stag_hurt(rng):
    x = voice(0.4, rng, [(0, 330), (0.2, rng.uniform(430, 480)), (1, 260)], [(0, "a"), (0.3, "e"), (1, "o")], size=1.3,
              oq=0.45, jitter=0.04, sub=0.2, breath=0.4, env=[(0, 0), (0.06, 1), (0.6, 0.5), (1, 0)])
    return finish(x, 0.75, 0.15)


@sfx("entity.frost_stag.death")
def s_stag_death(rng):
    cry = voice(1.6, rng, [(0, 420), (0.2, 360), (1, 120)], [(0, "a"), (0.4, "e"), (1, "o")], size=1.4, oq=0.5, jitter=0.05,
                sub=0.3, breath=0.4, env=[(0, 0), (0.05, 1), (0.6, 0.5), (1, 0)])
    exhale = breath_noise(1.2, rng, 1500, 8000, [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((cry, 0, 1.0), (exhale, 1.0, 0.35), (thud(0.4, 100, 45), 1.3, 0.6),
                      (shatter(0.8, rng, 8, 2500, 5000), 1.35, 0.25)), 0.8, 0.35, room=1.4)


@sfx("entity.frost_stag.step", 4)
def s_stag_step(rng):
    return finish(mix((snow_crunch(0.22, rng), 0, 0.8), (thud(0.15, rng.uniform(140, 170), 80), 0, 0.5)), 0.42, 0.04)


@sfx("entity.frost_stag.snort", 3)
def s_stag_snort(rng):
    """Фыркает: два резких выдоха носом, второй слабее."""
    a = breath_noise(0.22, rng, 400, 3500, [(0, 0), (0.05, 1), (1, 0)])
    b = breath_noise(0.16, rng, 500, 3500, [(0, 0), (0.05, 1), (1, 0)])
    flap = voice(0.15, rng, [(0, 90), (1, 80)], [(0, "u"), (1, "u")], size=1.6, oq=0.3, jitter=0.1, breath=0.8,
                 env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((a, 0, 0.9), (flap, 0, 0.4), (b, 0.3, 0.6)), 0.6, 0.12)


@sfx("entity.frost_stag.breath", 2)
def s_stag_breath(rng):
    """Морозное дыхание: долгий шипящий выдох и хрустальный звон замерзающего воздуха."""
    d = 1.6
    gust = breath_noise(d, rng, 600, 3400, [(0, 0), (0.12, 1), (0.7, 0.8), (1, 0)])
    low = breath_noise(d, rng, 200, 1200, [(0, 0), (0.1, 1), (1, 0)])
    parts = [(gust, 0, 0.8), (low, 0, 0.35)]
    for k in range(10):
        parts.append((glass(rng.uniform(2400, 4200), 0.5, rng, 0.12, 0.6), 0.2 + k * rng.uniform(0.1, 0.14), rng.uniform(0.1, 0.25)))
    return finish(mix(*parts), 0.72, 0.4, room=1.4)


@sfx("entity.frost_stag.ram", 2)
def s_stag_ram(rng):
    """Бросается: фырк, частый стук копыт по насту, рассечённый воздух."""
    parts = [(breath_noise(0.2, rng, 400, 3500, [(0, 0), (0.05, 1), (1, 0)]), 0, 0.7)]
    for k in range(5):
        parts.append((mix((snow_crunch(0.14, rng, 10), 0, 0.6), (thud(0.12, 150, 70), 0, 1.0)), 0.15 + k * 0.13, 0.7))
    parts.append((whoosh(0.6, rng, 300, 1600), 0.35, 0.5))
    return finish(mix(*parts), 0.75, 0.15)


@sfx("entity.frost_stag.ram_hit", 2)
def s_stag_ram_hit(rng):
    """Удар рогами: глухой костяной стук и осыпь инея."""
    knock = thud(0.3, 240, 90) + normalize(band(noise(int(0.3 * SR), rng), 700, 3200), 1) * decay(int(0.3 * SR), 0.03)
    return finish(mix((knock, 0, 1.0), (thud(0.4, 110, 45), 0, 0.7), (shatter(0.5, rng, 10, 2500, 5500), 0.02, 0.35)), 0.85, 0.2)


# --- Туманная цапля: реки и болота ---

@sfx("entity.mist_heron.ambient", 4)
def s_heron_ambient(rng):
    """Хриплое «фрак» — короткий гортанный крик, иногда два."""
    parts = []
    t = 0.0
    for _ in range(rng.integers(1, 3)):
        d = rng.uniform(0.25, 0.4)
        f = rng.uniform(170, 210)
        x = voice(d, rng, [(0, f * 1.15), (0.3, f), (1, f * 0.8)], [(0, "r"), (0.25, "a"), (1, "a")], size=1.1, oq=0.4,
                  jitter=0.05, shimmer=0.15, sub=0.3, growl=0.7, breath=0.45, env=[(0, 0), (0.08, 1), (0.6, 0.7), (1, 0)])
        parts.append((x, t, 1.0))
        t += d + rng.uniform(0.15, 0.3)
    return finish(mix(*parts), 0.55, 0.3, room=1.4)


@sfx("entity.mist_heron.hurt", 3)
def s_heron_hurt(rng):
    x = voice(0.3, rng, [(0, 380), (0.2, rng.uniform(470, 520)), (1, 300)], [(0, "a"), (1, "e")], size=0.9, oq=0.4,
              jitter=0.06, sub=0.3, growl=0.6, breath=0.5, env=[(0, 0), (0.06, 1), (1, 0)])
    return finish(mix((x, 0, 1.0), (flutter(0.3, rng, 20, 400, 2000), 0.05, 0.3)), 0.72, 0.15)


@sfx("entity.mist_heron.death")
def s_heron_death(rng):
    cry = voice(1.3, rng, [(0, 420), (0.2, 340), (1, 110)], [(0, "a"), (0.5, "a"), (1, "o")], size=1.0, oq=0.45,
                jitter=0.06, sub=0.35, growl=0.6, breath=0.5, env=[(0, 0), (0.05, 1), (0.6, 0.5), (1, 0)])
    return finish(mix((cry, 0, 1.0), (flutter(0.9, rng, 14, 250, 1800), 0.4, 0.4), (splash(0.5, rng), 1.1, 0.4)), 0.78, 0.35, room=1.4)


@sfx("entity.mist_heron.step", 4)
def s_heron_step(rng):
    rustle = normalize(band(noise(int(0.12 * SR), rng), 1500, 6000), 1) * decay(int(0.12 * SR), 0.03)
    return finish(mix((thud(0.1, rng.uniform(260, 320), 140), 0, 0.6), (rustle, 0, 0.2)), 0.3, 0.03)


@sfx("entity.mist_heron.wade", 4)
def s_heron_wade(rng):
    """Шаг по воде: лапа выходит со стекающими каплями и тихо входит обратно."""
    return finish(mix((splash(0.35, rng, 600, 4000, 4), 0, 0.6), (bubbles(0.3, rng, 3, 400, 900), 0.1, 0.3)), 0.38, 0.12)


@sfx("entity.mist_heron.takeoff", 2)
def s_heron_takeoff(rng):
    """Взлетает: крик, первые тяжёлые махи (вода срывается с перьев) и уходящий шум крыльев."""
    cry = voice(0.35, rng, [(0, 230), (0.3, 260), (1, 180)], [(0, "r"), (0.3, "a"), (1, "a")], size=1.1, oq=0.4, sub=0.3,
                growl=0.7, breath=0.45, env=[(0, 0), (0.1, 1), (1, 0)])
    w = flaps(5, rng, rng.uniform(0.26, 0.32))
    return finish(mix((cry, 0, 0.8), (splash(0.4, rng), 0.05, 0.5), (w, 0.1, 0.9)), 0.78, 0.3, room=1.3)


@sfx("entity.mist_heron.fish", 2)
def s_heron_fish(rng):
    """Удар клювом в воду: быстрый взмах шеи, всплеск и щелчок клюва."""
    snap = chitin(rng.uniform(1800, 2400), rng, 0.05)
    return finish(mix((whoosh(0.2, rng, 800, 2600), 0, 0.5), (splash(0.45, rng, 700, 6000, 5), 0.15, 0.9),
                      (snap, 0.5, 0.6)), 0.7, 0.2)


@sfx("entity.mist_heron.content", 2)
def s_heron_content(rng):
    """Довольно: мягкое воркующее курлыканье с дрожью."""
    d = 0.9
    x = voice(d, rng, [(0, 260), (0.4, 300), (1, 240)], [(0, "u"), (0.5, "o"), (1, "u")], size=1.0, oq=0.6, jitter=0.02,
              breath=0.25, vib=(11.0, 0.05), env=[(0, 0), (0.2, 1), (0.8, 0.8), (1, 0)])
    return finish(x, 0.5, 0.3, room=1.2)


@sfx("entity.mist_heron.bless", 2)
def s_heron_bless(rng):
    """Благословение: туманный вздох и чистые колокольцы воды вверх по ладу."""
    d = 2.0
    mist = breath_noise(d, rng, 600, 5000, [(0, 0), (0.3, 1), (1, 0)])
    parts = [(mist, 0, 0.4)]
    for k, m in enumerate((72, 76, 79, 84)):
        parts.append((glass(midi(m), 1.4, rng, 0.8, 0.8), 0.2 + k * 0.16, 0.5))
    parts.append((bubbles(1.0, rng, 8, 500, 1200, (0.03, 0.07), (0.6, 1.4)), 0.3, 0.3))
    return finish(mix(*parts), 0.7, 0.5, room=2.0)


# --- Лунная рысь: ночная охотница из тени ---

@sfx("entity.moon_lynx.ambient", 4)
def s_lynx_ambient(rng):
    """Низкое мурлыканье в темноте, иногда — короткое «мрр» с подъёмом."""
    d = rng.uniform(1.2, 1.8)
    parts = [(purr(d, rng, rng.uniform(24, 30)), 0, 0.8)]
    if rng.random() < 0.5:
        parts.append((voice(0.35, rng, [(0, 280), (0.6, 380), (1, 330)], [(0, "u"), (0.5, "r"), (1, "a")], size=1.0, oq=0.5,
                            jitter=0.03, growl=0.4, breath=0.3, env=[(0, 0), (0.2, 1), (1, 0)]), d * 0.6, 0.45))
    return finish(mix(*parts), 0.45, 0.25, room=1.0)


@sfx("entity.moon_lynx.hurt", 3)
def s_lynx_hurt(rng):
    x = voice(0.35, rng, [(0, 450), (0.2, rng.uniform(650, 720)), (1, 400)], [(0, "a"), (0.4, "o"), (1, "u")], size=0.9,
              oq=0.45, jitter=0.05, growl=0.5, breath=0.4, env=[(0, 0), (0.05, 1), (0.6, 0.5), (1, 0)])
    return finish(mix((x, 0, 1.0), (hiss_noise(0.2, rng), 0, 0.3)), 0.72, 0.15)


@sfx("entity.moon_lynx.death")
def s_lynx_death(rng):
    """Долгий падающий вой, растворяется в тени."""
    howl = voice(1.6, rng, [(0, 600), (0.25, 520), (1, 150)], [(0, "a"), (0.4, "o"), (1, "u")], size=1.0, oq=0.5,
                 jitter=0.05, growl=0.5, breath=0.4, vib=(6.0, 0.02), env=[(0, 0), (0.05, 1), (0.6, 0.5), (1, 0)])
    fade = whoosh(1.0, rng, 3000, 300, env=((0, 0.6), (1, 0)))
    return finish(mix((howl, 0, 1.0), (fade, 0.9, 0.35)), 0.8, 0.45, room=1.8)


@sfx("entity.moon_lynx.step", 4)
def s_lynx_step(rng):
    pad = thud(0.08, rng.uniform(120, 160), 70)
    rustle = normalize(band(noise(int(0.1 * SR), rng), 1200, 5000), 1) * decay(int(0.1 * SR), 0.025)
    return finish(mix((pad, 0, 0.6), (rustle, 0, 0.12)), 0.18, 0.02)


@sfx("entity.moon_lynx.veil", 2)
def s_lynx_veil(rng):
    """Растворяется во тьме: тихий обратный звон (нарастает к обрыву) и выдох, уходящий вниз."""
    d = 1.2
    ring = glass(midi(rng.choice([79, 81])), d, rng, 0.6, 0.8)[::-1] * curve(int(d * SR), [(0, 0), (0.85, 1), (1, 0)])
    breath = whoosh(1.0, rng, 2400, 400, env=((0, 0), (0.3, 1), (1, 0)))
    return finish(mix((ring, 0, 0.5), (breath, 0.4, 0.4)), 0.4, 0.45, room=1.6)


@sfx("entity.moon_lynx.hiss", 3)
def s_lynx_hiss(rng):
    """Шипение на свету: резкий выдох сквозь зубы с рыком под ним."""
    d = rng.uniform(0.6, 0.8)
    growl = voice(d, rng, [(0, 110), (1, 95)], [(0, "r"), (1, "r")], size=1.2, oq=0.4, jitter=0.06, growl=1.0, sub=0.4,
                  breath=0.6, env=[(0, 0), (0.1, 1), (0.7, 0.8), (1, 0)])
    return finish(mix((hiss_noise(d, rng), 0, 0.9), (growl, 0, 0.45)), 0.72, 0.15)


@sfx("entity.moon_lynx.pounce", 2)
def s_lynx_pounce(rng):
    """Прыжок из засады: сдавленный рык, свист и мягкий тяжёлый удар лап."""
    snarl = voice(0.35, rng, [(0, 200), (0.3, 320), (1, 180)], [(0, "r"), (0.3, "a"), (1, "o")], size=1.1, oq=0.45,
                  growl=0.9, sub=0.3, breath=0.5, env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((snarl, 0, 0.9), (whoosh(0.4, rng, 400, 2200), 0.1, 0.6), (thud(0.25, 140, 60), 0.45, 0.8)), 0.8, 0.15)


@sfx("entity.moon_lynx.swipe", 2)
def s_lynx_swipe(rng):
    """Удар лапой: короткий свист и скрежет когтей."""
    scratch = crackle(0.25, rng, 18, 3000, 9000, 0.08)
    return finish(mix((whoosh(0.28, rng, 900, 3200), 0, 0.7), (scratch, 0.1, 0.6)), 0.65, 0.1)


@sfx("entity.moon_lynx.purr", 2)
def s_lynx_purr(rng):
    """Довольное урчание у ног хозяина: ровное, тёплое, с тихим «мр-р» на вдохе."""
    d = rng.uniform(1.6, 2.0)
    chirp = voice(0.3, rng, [(0, 300), (0.5, 430), (1, 380)], [(0, "u"), (0.5, "r"), (1, "e")], size=0.9, oq=0.55,
                  jitter=0.02, growl=0.3, breath=0.3, env=[(0, 0), (0.25, 1), (1, 0)])
    return finish(mix((purr(d, rng, rng.uniform(25, 28), 1.3), 0, 0.9), (chirp, 0.08, 0.4)), 0.5, 0.2, room=0.8)


# --- Фамильяры (п. 4.121): Узы — тёплый лад вверх, приказ — короткий щелчок-звон, кулон — вдох и выдох стекла ---

@sfx("familiar.bond")
def s_familiar_bond(rng):
    """Узы заключены: струны и стекло сходятся в мажор, под ними — тёплый вздох."""
    parts = [(breath_noise(2.0, rng, 300, 2600, [(0, 0), (0.35, 1), (1, 0)]), 0, 0.22)]
    for k, m in enumerate((62, 66, 69, 74, 78)):
        parts.append((pluck(midi(m), 1.8, rng, 0.7, 1.0), 0.1 * k, 0.5))
        parts.append((glass(midi(m + 12), 1.6, rng, 0.7, 0.8), 0.1 * k + 0.35, 0.28))
    return finish(mix(*parts), 0.72, 0.5, room=1.8)


@sfx("familiar.level")
def s_familiar_level(rng):
    """Узы крепнут: две быстрые ступени вверх и долгий звон."""
    parts = [(glass(midi(m), 1.6, rng, 0.8, 0.9), t, a) for m, t, a in ((74, 0, 0.5), (81, 0.12, 0.6), (86, 0.24, 0.7))]
    parts.append((pluck(midi(62), 1.2, rng, 0.6, 0.9), 0, 0.5))
    return finish(mix(*parts), 0.68, 0.45, room=1.6)


@sfx("familiar.order", 2)
def s_familiar_order(rng):
    """Приказ: тихий щелчок языком и короткая нота кулона."""
    click = normalize(band(noise(int(0.05 * SR), rng), 1500, 6000), 1) * decay(int(0.05 * SR), 0.012)
    return finish(mix((click, 0, 0.35), (glass(midi(rng.choice([81, 83])), 0.5, rng, 0.6, 0.6), 0.02, 0.5)), 0.4, 0.2, room=0.8)


@sfx("familiar.store")
def s_familiar_store(rng):
    """Зверь уходит в кулон: звон задом наперёд, воздух втягивается и защёлкивается."""
    d = 0.8
    ring = glass(midi(79), d, rng, 0.8, 0.7)[::-1] * curve(int(d * SR), [(0, 0), (0.85, 1), (1, 0)])
    return finish(mix((ring, 0, 0.6), (whoosh(0.8, rng, 400, 3600, env=((0, 0), (0.9, 1), (1, 0))), 0, 0.45),
                      (glass(midi(91), 0.6, rng, 0.9, 0.5), 0.78, 0.5)), 0.62, 0.35, room=1.2)


@sfx("familiar.release")
def s_familiar_release(rng):
    """Зверь выходит из кулона: хлопок света и звон вверх."""
    return finish(mix((glass(midi(91), 0.5, rng, 0.9, 0.5), 0, 0.45), (whoosh(0.7, rng, 3200, 500, env=((0, 0.8), (0.2, 1), (1, 0))), 0.03, 0.5),
                      (glass(midi(74), 1.2, rng, 0.7, 0.9), 0.08, 0.5), (glass(midi(81), 1.2, rng, 0.7, 0.9), 0.18, 0.45)), 0.62, 0.4, room=1.4)


# ---------- Голоса боссов (п. 4.101): раньше — ванильные голем, аллей, иссушитель, варден ----------

def pluck(freq, dur, rng, bright=1.0, tail=0.8, inharm=0.0008):
    """Щипок струны: гармоники гаснут тем быстрее, чем выше; лёгкая негармоничность — живая нить."""
    t = tl(dur)
    out = np.zeros_like(t)
    for k in range(1, 14):
        f = freq * k * (1 + inharm * k * k)
        if f > 12000:
            break
        out += np.sin(2 * np.pi * f * t + rng.random() * 6) * np.exp(-t * (1 + 0.55 * k) / tail) * bright ** (k - 1) / k ** 1.1
    return out * smooth_env(len(t), int(0.0015 * SR), 0)


def chorus(dur, rng, notes, vowels, size=1.0, vib=(5.2, 0.012), env=None, breath=0.1, oq=0.55, spread=0.006):
    """Хор: несколько голосов на нотах (midi) — каждый со своим дрожанием и чуть расстроенный."""
    out = None
    for m in notes:
        f = midi(m) * (1 + rng.uniform(-spread, spread))
        v = voice(dur, rng, [(0, f), (1, f)], vowels, size=size, oq=oq, jitter=0.006, shimmer=0.05, breath=breath,
                  vib=(vib[0] * rng.uniform(0.9, 1.1), vib[1]), env=env)
        out = v if out is None else out + v
    return normalize(out, 1)


def melody(notes, holds):
    """Точки curve() для мелодии legato: notes — midi, holds — доли длины на ноту (сумма 1)."""
    pts, t = [], 0.0
    for m, h in zip(notes, holds):
        pts += [(t + h * 0.12, midi(m)), (t + h * 0.9, midi(m))]
        t += h
    return [(0, midi(notes[0]))] + pts + [(1, midi(notes[-1]))]


def stone_grind(dur, rng, lo=60, hi=700):
    n = int(dur * SR)
    g = normalize(band(noise(n, rng), lo, hi), 1) * (0.55 + 0.45 * normalize(band(noise(n, rng), 2, 9), 1))
    return g + crackle(dur, rng, int(dur * 25), 900, 5000, tail=dur) * 0.5


# --- Страж Порога: каменный колосс, ядро в груди ---

def colossus_voice(dur, rng, f0, vowels, growl=0.7, env=None):
    """Голос колосса: очень низко, рык и удвоение периода, отражения в каменном теле (полость ~11 мс)."""
    x = voice(dur, rng, f0, vowels, size=3.0, oq=0.55, jitter=0.03, shimmer=0.15, sub=0.5, growl=growl, breath=0.35, env=env)
    return echo_tube(x, 11.0, 0.5, 5)


@sfx("entity.threshold_guardian.ambient", 3)
def s_guardian_ambient(rng):
    d = rng.uniform(2.2, 3.0)
    n = int(d * SR)
    core = (np.sin(2 * np.pi * 55 * tl(d)) + 0.5 * np.sin(2 * np.pi * 110.7 * tl(d)) + 0.25 * np.sin(2 * np.pi * 166 * tl(d)))
    core *= (0.7 + 0.3 * np.sin(2 * np.pi * rng.uniform(0.6, 1.2) * tl(d))) * curve(n, [(0, 0), (0.3, 1), (0.8, 0.8), (1, 0)])
    grind = stone_grind(d, rng) * curve(n, [(0, 0), (0.2, 0.6), (0.5, 1), (1, 0)])
    return finish(mix((core, 0, 0.6), (grind, 0, 0.35)), 0.6, 0.35, room=1.6)


@sfx("entity.threshold_guardian.hurt", 3)
def s_guardian_hurt(rng):
    crack = normalize(band(noise(int(0.25 * SR), rng), 600, 6000), 1) * decay(int(0.25 * SR), 0.04)
    groan = colossus_voice(0.7, rng, [(0, 70), (0.3, 85), (1, 50)], [(0, "a"), (0.4, "o"), (1, "u")], growl=0.7,
                           env=[(0, 0), (0.1, 1), (0.6, 0.6), (1, 0)])
    return finish(mix((crack, 0, 0.7), (crackle(0.6, rng, 18, 900, 5000, 0.3), 0, 0.5), (groan, 0.03, 0.9)), 0.85, 0.3, room=1.4)


@sfx("entity.threshold_guardian.death")
def s_guardian_death(rng):
    """Колосс падает: долгий стон, ядро гаснет с воем, камни осыпаются, удар о землю."""
    d = 3.2
    groan = colossus_voice(2.4, rng, [(0, 80), (0.3, 70), (1, 32)], [(0, "a"), (0.5, "o"), (1, "u")], growl=0.9,
                           env=[(0, 0), (0.05, 1), (0.7, 0.6), (1, 0)])
    whine = tone_sweep(2.0, 880, 110) * (0.6 + 0.4 * np.sin(2 * np.pi * 9 * tl(2.0))) * curve(int(2.0 * SR), [(0, 0), (0.1, 1), (1, 0)])
    parts = [(groan, 0, 0.9), (whine, 0.2, 0.25), (stone_grind(d, rng, 50, 500), 0.5, 0.5)]
    for k in range(10):
        parts.append((thud(0.4, rng.uniform(60, 130), 35), 0.8 + k * rng.uniform(0.12, 0.22), rng.uniform(0.3, 0.7)))
    parts.append((thud(1.0, 55, 22), 2.6, 1.2))
    return finish(mix(*parts), 0.95, 0.35, room=2.0)


@sfx("entity.threshold_guardian.roar", 2)
def s_guardian_roar(rng):
    """Рёв: горло из камня — низкий рык, скрежет плит, ядро вспыхивает звоном."""
    d = 2.2
    roar = colossus_voice(d, rng, [(0, 55), (0.15, 95), (0.65, 88), (1, 45)], [(0, "o"), (0.15, "a"), (0.8, "a"), (1, "o")], growl=1.0,
                          env=[(0, 0), (0.1, 1), (0.75, 0.85), (1, 0)])
    upper = voice(d, rng, [(0, 110), (0.15, 190), (0.65, 176), (1, 90)], [(0, "o"), (0.15, "a"), (1, "o")], size=2.2, oq=0.45,
                  growl=0.8, sub=0.4, breath=0.5, env=[(0, 0), (0.12, 1), (0.7, 0.7), (1, 0)])
    ring = metal(220, 1.6, rng, 0.8) * curve(int(1.6 * SR), [(0, 0), (0.05, 1), (1, 0)])
    return finish(mix((roar, 0, 1.0), (upper, 0, 0.45), (stone_grind(d, rng), 0, 0.4), (ring, 0.25, 0.15)), 0.95, 0.4, room=2.2)


@sfx("entity.threshold_guardian.step", 3)
def s_guardian_step(rng):
    return finish(mix((thud(0.5, rng.uniform(55, 70), 28), 0, 1.0), (crackle(0.4, rng, 10, 700, 4000, 0.2), 0.01, 0.4)), 0.75, 0.1)


@sfx("entity.threshold_sentinel.hurt", 2)
def s_sentinel_hurt(rng):
    grunt = colossus_voice(0.4, rng, [(0, 120), (1, 90)], [(0, "a"), (1, "o")], growl=0.5, env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((clank(rng.uniform(500, 700), rng, 0.5, 0.25), 0, 0.7), (crackle(0.3, rng, 10, 900, 5000, 0.2), 0, 0.4),
                      (grunt, 0.02, 0.5)), 0.75, 0.2)


@sfx("entity.threshold_sentinel.death")
def s_sentinel_death(rng):
    parts = [(stone_grind(1.2, rng), 0, 0.5), (thud(0.6, 100, 40), 0.5, 0.8)]
    for k in range(5):
        parts.append((clank(rng.uniform(300, 800), rng, 0.4, 0.2), 0.1 + k * 0.13, 0.4))
    return finish(mix(*parts), 0.8, 0.3, room=1.2)


# --- Матерь Слизи и дочери: дева из студня — колыбельная сквозь пузыри ---

LULLABIES = ((64, 67, 69, 67, 64), (69, 67, 64, 62, 64), (62, 64, 67, 64, 60), (67, 69, 71, 69, 67))


def jelly_voice(dur, rng, f0, vowels, size=0.82, env=None, breath=0.18, vib=(5.0, 0.012), nasal=0.4, jitter=0.01):
    """Женский голос сквозь студень: высокие форманты, носовой гул, лёгкое бульканье поверх."""
    v = voice(dur, rng, f0, vowels, size=size, oq=0.62, jitter=jitter, shimmer=0.06, breath=breath, vib=vib, env=env, nasal=nasal)
    wet = bubbles(dur, rng, int(dur * 5), 250, 700, (0.04, 0.1)) * 0.25
    return v + wet


@sfx("entity.mother_of_slime.ambient", 4)
def s_mother_ambient(rng):
    """Колыбельная без слов: пять нот legato на «у-о», тихо, с пузырями."""
    i = int(rng.integers(0, len(LULLABIES)))
    notes = LULLABIES[i]
    d = 2.6
    hum = jelly_voice(d, rng, melody(notes, [0.2, 0.18, 0.24, 0.16, 0.22]), [(0, "u"), (0.4, "o"), (0.7, "u"), (1, "u")],
                      env=[(0, 0), (0.08, 1), (0.85, 0.8), (1, 0)])
    return finish(hum, 0.5, 0.45, room=2.0)


@sfx("entity.mother_of_slime.hurt", 3)
def s_mother_hurt(rng):
    d = 0.5
    gasp = jelly_voice(d, rng, [(0, 520), (0.25, 600), (1, 380)], [(0, "a"), (0.4, "a"), (1, "o")], breath=0.6, jitter=0.04,
                       vib=(5, 0), env=[(0, 0), (0.06, 1), (0.5, 0.5), (1, 0)])
    return finish(mix((gasp, 0, 0.9), (squelch(0.35, rng, 200, 1500, 0.8), 0, 0.4)), 0.75, 0.25, room=1.2)


@sfx("entity.mother_of_slime.death")
def s_mother_death(rng):
    """Тает: долгий плач, голос тонет в бульканье, студень оседает."""
    d = 3.4
    wail = jelly_voice(d, rng, [(0, 560), (0.15, 660), (0.5, 440), (1, 150)], [(0, "a"), (0.3, "a"), (0.7, "o"), (1, "u")],
                       breath=0.4, vib=(5.5, 0.03), jitter=0.03, env=[(0, 0), (0.05, 1), (0.6, 0.7), (1, 0)])
    gurgle = bubbles(2.4, rng, 40, 120, 500, (0.05, 0.16)) * curve(int(2.4 * SR), [(0, 0), (0.3, 1), (1, 0.3)])
    return finish(mix((wail, 0, 1.0), (gurgle, 1.0, 0.6), (squelch(1.4, rng, 100, 900, 1.0), 1.6, 0.5), (thud(0.6, 90, 40), 2.6, 0.6)),
                  0.9, 0.45, room=2.2)


@sfx("entity.mother_of_slime.call", 2)
def s_mother_call(rng):
    """Зов: протяжный голос сирены на два голоса в терцию, эхо под сводом."""
    d = 2.4
    base = rng.choice((69, 71))
    env = [(0, 0), (0.2, 1), (0.8, 0.9), (1, 0)]
    a = jelly_voice(d, rng, [(0, midi(base) * 0.94), (0.2, midi(base)), (0.6, midi(base + 2)), (1, midi(base))],
                    [(0, "o"), (0.3, "a"), (1, "o")], vib=(5.5, 0.02), nasal=0.2, env=env)
    b = jelly_voice(d, rng, [(0, midi(base + 4) * 0.94), (0.2, midi(base + 4)), (0.6, midi(base + 5)), (1, midi(base + 4))],
                    [(0, "o"), (0.3, "a"), (1, "o")], vib=(5.2, 0.02), nasal=0.2, env=env)
    return finish(mix((a, 0, 0.7), (b, 0.08, 0.5)), 0.7, 0.55, room=2.6)


@sfx("entity.mother_of_slime.wail")
def s_mother_wail(rng):
    """Смена фазы: крик-всхлип, переходящий в низкий булькающий рык."""
    d = 1.8
    cry = jelly_voice(d, rng, [(0, 500), (0.12, 820), (0.5, 700), (1, 260)], [(0, "a"), (0.2, "e"), (0.6, "a"), (1, "o")],
                      breath=0.5, vib=(6.5, 0.03), jitter=0.05, env=[(0, 0), (0.08, 1), (0.7, 0.7), (1, 0)])
    growl = voice(d, rng, [(0, 120), (0.5, 140), (1, 80)], [(0, "o"), (1, "u")], size=1.4, oq=0.55, sub=0.6, growl=0.9, breath=0.4,
                  env=[(0, 0), (0.4, 0.2), (0.7, 1), (1, 0)])
    return finish(mix((cry, 0, 0.9), (growl, 0.1, 0.6), (bubbles(d, rng, 20, 150, 450), 0.6, 0.5)), 0.9, 0.4, room=2.0)


@sfx("entity.slime_daughter.ambient", 3)
def s_daughter_ambient(rng):
    """Дочь: короткое озорное «хм-хм» с пузырём."""
    parts = []
    t = 0.0
    for _ in range(int(rng.integers(2, 4))):
        d = rng.uniform(0.16, 0.24)
        f = rng.uniform(560, 700)
        h = jelly_voice(d, rng, [(0, f), (0.5, f * 1.12), (1, f * 0.95)], [(0, "u"), (1, "u")], size=0.72, nasal=0.7,
                        env=[(0, 0), (0.2, 1), (1, 0)])
        parts.append((h, t, 0.8))
        t += d + rng.uniform(0.05, 0.1)
    parts.append((bubble(rng.uniform(400, 600), 0.1, 0.8), t, 0.5))
    return finish(mix(*parts), 0.5, 0.3, room=1.2)


@sfx("entity.slime_daughter.hurt", 2)
def s_daughter_hurt(rng):
    yelp = jelly_voice(0.35, rng, [(0, 760), (0.3, 900), (1, 600)], [(0, "e"), (0.3, "a"), (1, "o")], size=0.72, breath=0.5,
                       jitter=0.05, vib=(5, 0), env=[(0, 0), (0.08, 1), (1, 0)])
    return finish(mix((yelp, 0, 0.9), (squelch(0.25, rng, 250, 1800, 0.6), 0, 0.4)), 0.7, 0.2)


@sfx("entity.slime_daughter.death")
def s_daughter_death(rng):
    wail = jelly_voice(1.6, rng, [(0, 700), (0.2, 820), (1, 240)], [(0, "a"), (0.6, "o"), (1, "u")], size=0.72, breath=0.4,
                       vib=(6, 0.03), env=[(0, 0), (0.05, 1), (1, 0)])
    return finish(mix((wail, 0, 1.0), (bubbles(1.4, rng, 25, 160, 550), 0.6, 0.6), (squelch(0.6, rng, 150, 1200, 1.0), 1.1, 0.5)),
                  0.85, 0.4, room=1.6)


# --- Безмолвный Хор: бессловесное пение под сводом ---

CHOIR_CHORDS = ((57, 64, 69, 72), (55, 62, 67, 71), (53, 60, 65, 69), (52, 59, 64, 67))


@sfx("entity.choir_singer.ambient", 3)
def s_choir_ambient(rng):
    """Хорал без слов: четыре голоса, аккорд плавно вырастает и тает в соборном эхе."""
    d = 2.8
    chord = CHOIR_CHORDS[int(rng.integers(0, len(CHOIR_CHORDS)))]
    c = chorus(d, rng, chord, [(0, "o"), (0.5, "a"), (1, "o")], size=0.92, env=[(0, 0), (0.35, 1), (0.7, 0.8), (1, 0)])
    return finish(c, 0.5, 0.6, room=3.0)


@sfx("entity.choir_singer.hurt", 3)
def s_choir_hurt(rng):
    """Удар по голосу: резкий диссонанс (полутон), обрывающийся вскриком."""
    m = int(rng.integers(64, 70))
    stab = chorus(0.6, rng, (m, m + 1, m + 6), [(0, "a"), (1, "e")], size=0.9, vib=(6.5, 0.02), breath=0.3,
                  env=[(0, 0), (0.05, 1), (0.4, 0.5), (1, 0)])
    ping = glass(midi(m + 24), 0.6, rng, 0.25) * 0.4
    return finish(mix((stab, 0, 1.0), (ping, 0, 0.5)), 0.75, 0.45, room=2.2)


@sfx("entity.choir_singer.death")
def s_choir_death(rng):
    """Голос гаснет: хор сползает вниз, голоса выпадают по одному, напоследок — удар колокола."""
    d = 3.2
    n = int(d * SR)
    parts = []
    for k, m in enumerate((69, 64, 60, 57)):
        stop = 0.55 + 0.12 * k
        v = voice(d, rng, [(0, midi(m)), (stop, midi(m - 5)), (1, midi(m - 7))], [(0, "a"), (0.6, "o"), (1, "u")], size=0.92,
                  oq=0.55, jitter=0.01, breath=0.15, vib=(5.0, 0.015), env=[(0, 0), (0.08, 1), (stop, 0.7), (min(1, stop + 0.2), 0), (1, 0)])
        parts.append((v, 0, 0.5))
    bell = fm_bell(midi(45), 3.0, 2.0, 1.41, 1.5)
    return finish(mix(*parts, (bell, 1.8, 0.5)), 0.85, 0.6, room=3.2)


# --- Ткач Миров: гул звёздной пряжи и щипки нитей ---

@sfx("entity.world_weaver.ambient", 3)
def s_weaver_ambient(rng):
    """Низкий гул из-под маски и редкие щипки нитей станка — то в лад, то мимо."""
    d = 3.0
    n = int(d * SR)
    drone = voice(d, rng, [(0, 62), (0.5, 66), (1, 60)], [(0, "u"), (0.5, "o"), (1, "u")], size=2.4, oq=0.65, jitter=0.01,
                  breath=0.3, nasal=0.6, env=[(0, 0), (0.3, 1), (0.8, 0.8), (1, 0)])
    parts = [(drone, 0, 0.6)]
    scale = (62, 65, 69, 74, 77, 81)
    for k in range(int(rng.integers(3, 6))):
        m = int(rng.choice(scale)) + (1 if rng.random() < 0.15 else 0)
        parts.append((pluck(midi(m), 1.6, rng, 0.8, 0.7), rng.uniform(0.2, 2.2), rng.uniform(0.2, 0.4)))
    return finish(mix(*parts), 0.55, 0.5, room=2.4)


@sfx("entity.world_weaver.hurt", 3)
def s_weaver_hurt(rng):
    """Рвётся нить: высокий щипок с обрывом тона, хлёст и короткий стон."""
    f = midi(int(rng.integers(64, 72)))
    snap = pluck(f, 0.5, rng, 1.0, 0.25) * np.exp(-tl(0.5) / 0.12)
    drop = tone_sweep(0.3, f, f * 0.5) * np.exp(-tl(0.3) / 0.08) * 0.4
    whip = normalize(band(noise(int(0.12 * SR), rng), 900, 4000), 1) * decay(int(0.12 * SR), 0.025)
    groan = voice(0.6, rng, [(0, 95), (0.3, 120), (1, 70)], [(0, "a"), (1, "o")], size=2.2, oq=0.55, sub=0.4, growl=0.5,
                  breath=0.4, env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((whip, 0, 0.6), (snap, 0, 0.8), (drop, 0.02, 1.0), (groan, 0.05, 0.6)), 0.8, 0.35, room=1.8)


@sfx("entity.world_weaver.death")
def s_weaver_death(rng):
    """Распускается: нити рвутся одна за другой всё ниже, гул проваливается, обратный вихрь и глухой удар."""
    d = 4.0
    parts = []
    for k in range(14):
        m = 86 - k * 2 - int(rng.integers(0, 2))
        parts.append((pluck(midi(m), 0.8, rng, 1.0, 0.3), 0.1 + k * 0.17 + rng.uniform(0, 0.05), 0.35))
    drone = voice(3.2, rng, [(0, 70), (0.4, 60), (1, 28)], [(0, "a"), (0.5, "o"), (1, "u")], size=2.6, oq=0.6, sub=0.5,
                  growl=0.6, breath=0.4, env=[(0, 0), (0.05, 1), (0.7, 0.7), (1, 0)])
    swirl = whoosh(2.0, rng, 200, 5000, env=((0, 0), (0.9, 1), (1, 0)))
    parts += [(drone, 0, 0.8), (swirl, 1.6, 0.35), (thud(1.0, 60, 22), 3.5, 1.0)]
    return finish(mix(*parts), 0.95, 0.5, room=2.6)


@sfx("entity.world_weaver.roar", 2)
def s_weaver_roar(rng):
    """Рёв: голос из трёх голосов в квинту из-под маски, нити станка дрожат тремоло."""
    d = 2.2
    env = [(0, 0), (0.12, 1), (0.7, 0.85), (1, 0)]
    parts = []
    for k, (f, sz) in enumerate(((65, 2.6), (98, 2.0), (131, 1.6))):
        v = voice(d, rng, [(0, f * 0.8), (0.15, f * 1.25), (0.7, f * 1.15), (1, f * 0.75)], [(0, "o"), (0.15, "a"), (1, "o")],
                  size=sz, oq=0.5, sub=0.4, growl=0.7, breath=0.35, env=env)
        parts.append((v, 0.02 * k, 0.6 - 0.12 * k))
    trem = np.zeros(int(d * SR))
    for k in range(int(d * 14)):
        place(trem, pluck(midi(int(rng.choice((62, 69, 74)))), 0.3, rng, 0.9, 0.2), k / 14)
    parts.append((trem * curve(len(trem), env), 0, 0.15))
    return finish(mix(*parts), 0.95, 0.45, room=2.4)


# ---------- Появление боссов (п. 4.118): по кадрам сцены «arise» (tools/boss_stages.py), рёв и зов — отдельно, из кода ----------

@sfx("entity.threshold_guardian.arise")
def s_guardian_arise(rng):
    """Груда камней гудит, ядро вспыхивает (0.55), девять камней щёлкают в арку, портал раскрывается, встаёт — топот (2.4)."""
    n = int(0.75 * SR)
    hum = (tone_sweep(0.75, 38, 110) + 0.4 * tone_sweep(0.75, 76, 221)) * curve(n, [(0, 0), (0.7, 1), (0.8, 1), (1, 0)])
    parts = [(hum, 0, 0.6), (fm_bell(110, 2.4, 2.2, 1.5, 0.9), 0.55, 0.45), (thud(0.6, 90, 34), 0.55, 0.8),
             (stone_grind(1.5, rng, 80, 900) * curve(int(1.5 * SR), [(0, 0), (0.2, 1), (0.8, 0.8), (1, 0)]), 0.55, 0.25)]
    for k in range(9):  # камень встал на место: стук и чуть выше тоном, замковый — звоном
        t = 0.98 + 0.125 * k
        parts += [(thud(0.35, 120 + 9 * k, 55), t, 0.55), (crackle(0.2, rng, 5, 900, 4500, 0.1), t, 0.35)]
    parts += [(glass(330, 1.6, rng, 0.7), 1.98, 0.3), (whoosh(0.9, rng, 180, 2600), 1.5, 0.3),
              (stone_grind(0.8, rng, 50, 500) * curve(int(0.8 * SR), [(0, 0), (0.4, 1), (1, 0)]), 1.7, 0.6), (thud(0.9, 62, 24), 2.4, 1.3),
              (crackle(0.6, rng, 16, 700, 4000, 0.3), 2.41, 0.5)]
    return finish(mix(*parts), 0.95, 0.35, room=2.0)


@sfx("entity.mother_of_slime.arise")
def s_mother_arise(rng):
    """Лужа закипает, бьёт столбом (0.5), столб оседает в тело и юбку (1.2) — и тихая колыбельная, пока открываются глаза."""
    boil = bubbles(0.7, rng, 16, 140, 480, (0.04, 0.12))
    boil = boil * curve(len(boil), [(0, 0.2), (0.8, 1), (1, 0.6)])
    hum = jelly_voice(1.3, rng, melody((60, 64, 67, 69), [0.25, 0.25, 0.25, 0.25]), [(0, "u"), (0.6, "o"), (1, "a")],
                      env=[(0, 0), (0.2, 0.7), (0.8, 1), (1, 0)])
    return finish(mix((boil, 0, 0.6), (whoosh(0.9, rng, 160, 1800, env=((0, 0), (0.25, 1), (1, 0))), 0.42, 0.55), (thud(0.6, 110, 42), 0.5, 0.7),
                      (squelch(0.6, rng, 160, 1500, 1.0), 0.5, 0.5), (squelch(0.7, rng, 110, 1000, 1.0), 1.12, 0.7), (thud(0.5, 80, 36), 1.2, 0.8),
                      (bubbles(1.2, rng, 14, 220, 700), 1.3, 0.35), (hum, 1.25, 0.6)), 0.9, 0.42, room=2.2)


@sfx("entity.slime_daughter.arise")
def s_daughter_arise(rng):
    """Выныривает из лужи: бульк, хлопок, капли — и озорной смешок."""
    parts = [(bubbles(0.4, rng, 9, 260, 700), 0, 0.5), (bubble(210, 0.22, 1.6), 0.3, 0.9), (squelch(0.4, rng, 220, 1900, 1.0), 0.33, 0.7),
             (bubbles(0.6, rng, 8, 500, 1200, (0.02, 0.05)), 0.5, 0.35)]
    for k, f in enumerate((700, 780, 700)):
        parts.append((jelly_voice(0.15, rng, [(0, f), (0.4, f * 1.15), (1, f * 0.92)], [(0, "e"), (1, "a")], size=0.72, breath=0.3,
                                  env=[(0, 0), (0.2, 1), (1, 0)]), 1.08 + 0.16 * k, 0.6))
    return finish(mix(*parts), 0.8, 0.32, room=1.4)


@sfx("entity.choir_singer.arise")
def s_choir_arise(rng):
    """Свет сходит с высоты тонкой нотой, вырастающей в аккорд; крылья распахиваются (1.1), предмет вспыхивает звоном (1.65)."""
    thin = chorus(1.25, rng, (81, 88), [(0, "u"), (1, "o")], size=0.85, env=[(0, 0), (0.6, 0.5), (0.95, 1), (1, 0)])
    full = chorus(1.7, rng, (57, 64, 69, 73, 76), [(0, "o"), (0.2, "a"), (1, "o")], size=0.92, env=[(0, 0), (0.12, 1), (0.6, 0.7), (1, 0)])
    flap = mix((whoosh(0.35, rng, 300, 1400), 0, 1.0), (whoosh(0.5, rng, 900, 260), 0.16, 0.7))
    return finish(mix((thin, 0, 0.5), (flap, 0.95, 0.5), (full, 1.05, 0.8), (glass(1320, 1.2, rng, 0.5), 1.65, 0.3)), 0.8, 0.6, room=3.0)


@sfx("entity.world_weaver.arise")
def s_weaver_arise(rng):
    """Нить падает с неба и свивается: щипки всё чаще и ниже — удар (1.3); станок раскатывается трещоткой, струны встают
    арпеджио, веретёна нимба звенят (2.8)."""
    parts = [(whoosh(1.4, rng, 4000, 300, env=((0, 0), (0.85, 1), (1, 0))), 0, 0.45)]
    t, k = 0.0, 0
    while t < 1.25:
        parts.append((pluck(midi(93 - 2 * k), 0.5, rng, 0.9, 0.2), t, 0.22 + 0.012 * k))
        t += max(0.045, 0.16 * 0.9 ** k)
        k += 1
    parts += [(thud(0.9, 70, 26), 1.3, 1.1), (fm_bell(midi(38), 2.4, 2.0, 1.41, 1.0), 1.3, 0.45)]
    for i in range(9):  # трещотка станка
        parts.append((clank(520 + 25 * i, rng, 0.12, 0.05), 1.58 + 0.05 * i, 0.22))
    for i, m in enumerate((50, 57, 62, 65, 69, 74, 77, 81)):  # струны основы
        parts.append((pluck(midi(m), 1.5, rng, 0.8, 0.6), 2.0 + 0.055 * i, 0.32))
    for i in range(5):
        parts.append((glass(midi(86 + (0, 3, 7, 3, 0)[i]), 1.0, rng, 0.5), 2.62 + 0.06 * i, 0.16))
    drone = voice(1.6, rng, [(0, 48), (1, 66)], [(0, "u"), (1, "o")], size=2.5, oq=0.62, breath=0.3, nasal=0.5, env=[(0, 0), (0.7, 1), (1, 0)])
    parts.append((drone, 1.35, 0.4))
    return finish(mix(*parts), 0.92, 0.48, room=2.4)


# ---------- Голоса прежних существ (п. 4.101): те же события, но живое горло вместо пилы с фильтром ----------

def flutter(dur, rng, rate=28, lo=900, hi=3200):
    """Трепет крыльев: частые сухие хлопки шума, затихающие к концу."""
    buf = np.zeros(int(dur * SR) + 1)
    n = int(0.022 * SR)
    count = int(dur * rate)
    for k in range(count):
        g = 1 - k / max(1, count)
        place(buf, normalize(band(noise(n, rng), lo, hi), 1) * np.exp(-np.arange(n) / SR / 0.007) * g, k / rate + rng.uniform(0, 0.004))
    return buf


def creak(dur, rng, f0=(40, 55), size=3.2):
    """Скрип дерева: «голос» на очень низкой частоте с сильным дрожанием (как хрип-фрай) и резонансами ствола."""
    a, b = f0
    return voice(dur, rng, [(0, a), (0.5, b), (1, a * 0.9)], [(0, "o"), (1, "u")], size=size, oq=0.25, jitter=0.12, shimmer=0.35,
                 breath=0.05, env=[(0, 0), (0.2, 1), (0.8, 1), (1, 0)])


# --- Порченый зверь: рык в два голоса (порча двоит горло), мокрое клокотание ---

@sfx("entity.corrupted_beast.ambient", 3)
def s_beast_ambient(rng):
    d = rng.uniform(1.0, 1.4)
    f = rng.uniform(80, 100)
    env = [(0, 0), (0.15, 1), (0.7, 0.8), (1, 0)]
    path = [(0, "u"), (0.3, "a"), (0.8, "o"), (1, "u")]
    a = voice(d, rng, [(0, f * 0.9), (0.3, f * 1.15), (1, f * 0.85)], path, size=1.5, oq=0.5, jitter=0.04, shimmer=0.2, sub=0.5,
              growl=0.9, breath=0.4, env=env)
    k = 1.06
    b = voice(d, rng, [(0, f * 0.9 * k), (0.3, f * 1.15 * k), (1, f * 0.85 * k)], path, size=1.3, oq=0.45, jitter=0.05, growl=0.6,
              breath=0.3, env=env)
    return finish(mix((a, 0, 0.9), (b, 0.03, 0.35), (squelch(d * 0.8, rng, 150, 900, 0.8), 0.2, 0.25)), 0.7, 0.2)


@sfx("entity.corrupted_beast.hurt", 2)
def s_beast_hurt(rng):
    f = rng.uniform(230, 280)
    y = voice(0.45, rng, [(0, f), (0.2, f * 1.2), (1, f * 0.6)], [(0, "a"), (0.4, "e"), (1, "o")], size=1.3, oq=0.45, jitter=0.05,
              shimmer=0.2, growl=0.7, sub=0.3, breath=0.5, env=[(0, 0), (0.08, 1), (0.5, 0.6), (1, 0)])
    return finish(y, 0.75, 0.15)


@sfx("entity.corrupted_beast.death")
def s_beast_death(rng):
    w = voice(1.8, rng, [(0, 240), (0.15, 280), (0.6, 150), (1, 60)], [(0, "a"), (0.4, "o"), (1, "u")], size=1.4, oq=0.5, jitter=0.05,
              shimmer=0.2, growl=0.8, sub=0.4, breath=0.5, env=[(0, 0), (0.05, 1), (0.6, 0.6), (1, 0)])
    gurgle = bubbles(1.0, rng, 18, 120, 420, (0.05, 0.14))
    exhale = breath_noise(1.0, rng, 300, 2500, [(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((w, 0, 1.0), (gurgle, 1.0, 0.5), (exhale, 1.5, 0.3)), 0.8, 0.25)


# --- Шептун: шёпот — голос, где почти один выдох; гибель — хор шёпотов, тающий вверх ---

@sfx("entity.whisperer.hurt", 2)
def s_whisper_hurt(rng):
    hiss = voice(0.6, rng, [(0, 420), (0.3, 520), (1, 300)], [(0, "e"), (0.3, "i"), (1, "e")], size=0.9, oq=0.5, jitter=0.03, breath=2.5,
                 env=[(0, 0), (0.06, 1), (0.5, 0.5), (1, 0)])
    return finish(echo_tube(hiss, 23.0, 0.4, 4), 0.6, 0.45, room=1.4)


@sfx("entity.whisperer.death")
def s_whisper_death(rng):
    parts = []
    for k in range(5):
        d = rng.uniform(1.0, 1.6)
        f = rng.uniform(250, 500)
        v = voice(d, rng, [(0, f), (1, f * 0.6)], [(0, str(rng.choice(["a", "o", "e"]))), (0.5, "i"), (1, "u")], size=rng.uniform(0.8, 1.1),
                  oq=0.5, breath=3.0, env=[(0, 0), (0.2, 1), (1, 0)])
        parts.append((v, k * 0.18, 0.5 - k * 0.06))
    sigh = voice(1.6, rng, [(0, 330), (1, 180)], [(0, "a"), (1, "u")], size=0.95, oq=0.6, breath=0.6, vib=(5, 0.02),
                 env=[(0, 0), (0.15, 1), (1, 0)])
    parts.append((sigh, 0.3, 0.5))
    return finish(mix(*parts), 0.65, 0.55, room=2.0)


# --- Опухоль: мокрый хлюп и глухой стон изнутри ---

@sfx("entity.tumor.hurt", 2)
def s_tumor_hurt(rng):
    moan = voice(0.5, rng, [(0, 140), (0.3, 170), (1, 110)], [(0, "u"), (1, "o")], size=2.2, oq=0.55, nasal=0.9, breath=0.3, jitter=0.03,
                 env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((squelch(0.35, rng, 200, 1500, 1.0), 0, 0.8), (moan, 0.03, 0.5)), 0.7, 0.12)


@sfx("entity.tumor.death")
def s_tumor_death(rng):
    parts = [(squelch(0.5, rng, 150, 900, 1.0), 0, 0.6), (thud(0.6, 120, 40), 0.45, 0.8), (crackle(0.6, rng, 26, 600, 4000, 0.25), 0.46, 0.6)]
    groan = voice(1.0, rng, [(0, 160), (1, 55)], [(0, "o"), (1, "u")], size=2.4, oq=0.5, nasal=0.7, growl=0.4, breath=0.4,
                  env=[(0, 0), (0.1, 1), (1, 0)])
    parts += [(groan, 0.55, 0.5), (bubbles(0.8, rng, 14, 150, 500), 0.6, 0.4)]
    return finish(mix(*parts), 0.8, 0.2)


# --- Эфирная моль: трепет крыльев, тонкий писк, стеклянная пыльца ---

@sfx("entity.ether_moth.hurt", 2)
def s_moth_hurt(rng):
    """Задели мотылька: частый трепет и короткий мягкий писк."""
    f = rng.uniform(620, 720)
    chirp = tone_sweep(0.14, f, f * 1.35) * curve(int(0.14 * SR), [(0, 0), (0.25, 1), (1, 0)])
    return finish(mix((flutter(0.32, rng, 30, 500, 1900), 0, 0.6), (chirp, 0.02, 0.3), (glass(midi(76), 0.4, rng, 0.18, 0.5), 0.04, 0.15)), 0.45, 0.15)


@sfx("entity.ether_moth.death")
def s_moth_death(rng):
    """Мотылёк гаснет: крылья трепещут всё тише, четыре ноты вниз, выдох пыльцы."""
    parts = [(flutter(0.9, rng, 22, 500, 1900), 0, 0.5)]
    for k, m in enumerate((83, 79, 76, 71)):
        parts.append((glass(midi(m), 0.9, rng, 0.4, 0.5), 0.15 + k * 0.15, 0.2))
    parts.append((breath_noise(0.8, rng, 700, 2800, [(0, 0), (0.3, 1), (1, 0)]), 0.3, 0.12))
    return finish(mix(*parts), 0.45, 0.35, room=1.2)


# --- Осколкоспин: сопит и хрюкает, друза на спине позвякивает ---

@sfx("entity.shardback.ambient", 3)
def s_shardback_ambient(rng):
    parts, t = [], 0.0
    for _ in range(int(rng.integers(2, 4))):
        d = rng.uniform(0.14, 0.24)
        f = rng.uniform(110, 150)
        g = voice(d, rng, [(0, f), (1, f * 0.85)], [(0, "u"), (1, "o")], size=1.1, oq=0.5, nasal=0.8, growl=0.3, breath=0.5,
                  env=[(0, 0), (0.2, 1), (1, 0)])
        parts.append((g, t, 0.7))
        t += d + rng.uniform(0.06, 0.14)
    parts.append((breath_noise(0.25, rng, 1500, 6000, [(0, 0), (0.5, 1), (1, 0)]), t, 0.3))
    for k in range(3):
        parts.append((glass(midi(int(rng.integers(84, 96))), 0.7, rng, 0.3), 0.2 + k * 0.15 + rng.uniform(0, 0.05), 0.12))
    return finish(mix(*parts), 0.55, 0.2)


@sfx("entity.shardback.hurt", 2)
def s_shardback_hurt(rng):
    squeal = voice(0.3, rng, [(0, 380), (0.3, 460), (1, 300)], [(0, "e"), (0.4, "a"), (1, "o")], size=1.0, oq=0.45, growl=0.4, breath=0.4,
                   jitter=0.04, env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((squeal, 0, 0.7), (shatter(0.4, rng, 6, 2500, 7000), 0, 0.3), (thud(0.15, 200, 90), 0, 0.4)), 0.7, 0.12)


@sfx("entity.shardback.death")
def s_shardback_death(rng):
    whine = voice(1.0, rng, [(0, 360), (0.2, 400), (1, 140)], [(0, "e"), (0.4, "o"), (1, "u")], size=1.0, oq=0.5, growl=0.3, breath=0.4,
                  vib=(6, 0.02), env=[(0, 0), (0.08, 1), (1, 0)])
    return finish(mix((whine, 0, 0.7), (shatter(1.2, rng, 16, 1800, 7000), 0.5, 0.5), (thud(0.4, 120, 50), 0.6, 0.6)), 0.75, 0.25)


# --- Хранитель рощи: низкий гул из ствола, скрип древесины, шелест кроны ---

@sfx("entity.grove_keeper.ambient", 3)
def s_keeper_ambient(rng):
    d = 2.2
    n = int(d * SR)
    hum = voice(d, rng, [(0, 58), (0.5, 66), (1, 55)], [(0, "o"), (0.5, "u"), (1, "o")], size=2.8, oq=0.6, jitter=0.01, nasal=0.6,
                breath=0.2, env=[(0, 0), (0.3, 1), (0.8, 0.8), (1, 0)])
    leaves = breath_noise(d, rng, 2500, 8000, [(0, 0), (0.4, 1), (1, 0)]) * (0.6 + 0.4 * normalize(band(noise(n, rng), 3, 10), 1))
    return finish(mix((hum, 0, 0.6), (creak(1.0, rng), rng.uniform(0.3, 1.0), 0.4), (leaves, 0, 0.12)), 0.6, 0.35, room=1.4)


@sfx("entity.grove_keeper.hurt", 2)
def s_keeper_hurt(rng):
    crack = normalize(band(noise(int(0.06 * SR), rng), 500, 4000), 1) * decay(int(0.06 * SR), 0.015)
    groan = voice(0.7, rng, [(0, 90), (0.25, 110), (1, 70)], [(0, "a"), (1, "o")], size=2.6, oq=0.55, growl=0.5, sub=0.3, breath=0.3,
                  env=[(0, 0), (0.1, 1), (1, 0)])
    return finish(mix((crack, 0, 0.7), (groan, 0.03, 0.7), (creak(0.4, rng, (60, 80)), 0.05, 0.3)), 0.75, 0.2)


@sfx("entity.grove_keeper.death")
def s_keeper_death(rng):
    groan = voice(1.8, rng, [(0, 95), (0.3, 80), (1, 40)], [(0, "a"), (0.5, "o"), (1, "u")], size=2.8, oq=0.55, growl=0.6, sub=0.4,
                  breath=0.3, env=[(0, 0), (0.08, 1), (0.7, 0.6), (1, 0)])
    parts = [(groan, 0, 0.8), (creak(1.4, rng, (35, 50)), 0.1, 0.45)]
    for k in range(6):
        snap = normalize(band(noise(int(0.04 * SR), rng), 400, 3500), 1) * decay(int(0.04 * SR), 0.012)
        parts.append((snap, 0.4 + k * 0.17 + rng.uniform(0, 0.05), 0.4))
    parts += [(thud(0.8, 80, 28), 1.6, 1.0), (breath_noise(0.9, rng, 2000, 8000, [(0, 1), (1, 0)]), 1.6, 0.2)]
    return finish(mix(*parts), 0.85, 0.3)


# --- Скат пустоты: песнь глиссандо, как у китов, и эхо огромного пространства ---

@sfx("entity.void_ray.ambient", 3)
def s_ray_ambient(rng):
    d = rng.uniform(2.6, 3.4)
    f = rng.uniform(160, 210)
    shape = [(0, f), (0.25, f * rng.uniform(1.8, 2.3)), (0.45, f * 1.6), (0.6, f * 1.9), (1, f * 0.8)]
    song = voice(d, rng, shape, [(0, "u"), (0.3, "o"), (0.6, "a"), (1, "u")], size=1.9, oq=0.7, jitter=0.004, shimmer=0.03, breath=0.08,
                 vib=(4.0, 0.015), env=[(0, 0), (0.15, 1), (0.8, 0.8), (1, 0)])
    return finish(echo_tube(song, 140.0, 0.35, 3), 0.55, 0.6, room=3.0)


@sfx("entity.void_ray.hurt", 2)
def s_ray_hurt(rng):
    f = rng.uniform(380, 440)
    cry = voice(0.7, rng, [(0, f), (0.2, f * 1.3), (1, f * 0.6)], [(0, "o"), (0.3, "a"), (1, "u")], size=1.7, oq=0.6, jitter=0.02, breath=0.3,
                env=[(0, 0), (0.08, 1), (1, 0)])
    return finish(cry, 0.65, 0.45, room=2.0)


@sfx("entity.void_ray.death")
def s_ray_death(rng):
    song = voice(3.0, rng, [(0, 300), (0.2, 360), (0.5, 220), (1, 70)], [(0, "a"), (0.4, "o"), (1, "u")], size=1.9, oq=0.65, jitter=0.01,
                 breath=0.2, vib=(4.5, 0.03), env=[(0, 0), (0.06, 1), (0.7, 0.6), (1, 0)])
    sink = whoosh(2.2, rng, 1500, 200, env=((0, 0), (0.3, 1), (1, 0)))
    return finish(mix((echo_tube(song, 160.0, 0.35, 3), 0, 1.0), (sink, 0.6, 0.25)), 0.7, 0.6, room=3.0)


# ---------- Новые приёмы мобов (п. 4.101): прыжок и вой зверя, шаг за спину и проклятие шептуна, хлыст и споры
#            опухоли, осколки осколкоспина, разряд грозовика, корни хранителя, волна ската ----------

@sfx("entity.corrupted_beast.pounce", 2)
def s_beast_pounce(rng):
    f = rng.uniform(150, 190)
    bark = voice(0.42, rng, [(0, f), (0.2, f * 1.5), (1, f * 0.8)], [(0, "a"), (0.5, "a"), (1, "o")], size=1.4, oq=0.42, jitter=0.06,
                 shimmer=0.25, growl=1.0, sub=0.4, breath=0.6, env=[(0, 0), (0.05, 1), (0.5, 0.7), (1, 0)])
    k = 1.07
    bark2 = voice(0.42, rng, [(0, f * k), (0.2, f * 1.5 * k), (1, f * 0.8 * k)], [(0, "a"), (1, "o")], size=1.25, oq=0.42, growl=0.7,
                  breath=0.4, env=[(0, 0), (0.05, 1), (0.5, 0.6), (1, 0)])
    rush = whoosh(0.5, rng, 300, 1600, env=((0, 0), (0.3, 1), (1, 0)))
    return finish(mix((bark, 0, 0.9), (bark2, 0.02, 0.35), (rush, 0.05, 0.35)), 0.8, 0.15)


@sfx("entity.corrupted_beast.howl", 2)
def s_beast_howl(rng):
    """Вой в два горла: тянется вверх и опадает, второе горло фальшивит на полтона — порча."""
    d = rng.uniform(2.2, 2.6)
    f = rng.uniform(210, 240)
    path = [(0, "u"), (0.25, "o"), (0.6, "a"), (0.9, "o"), (1, "u")]
    env = [(0, 0), (0.12, 0.8), (0.3, 1), (0.8, 0.85), (1, 0)]
    pts = [(0, f * 0.7), (0.25, f * 1.25), (0.7, f * 1.2), (1, f * 0.6)]
    a = voice(d, rng, pts, path, size=1.3, oq=0.55, jitter=0.02, shimmer=0.08, growl=0.25, breath=0.25, vib=(5.5, 0.018), env=env)
    k = 2 ** (1 / 24)
    b = voice(d, rng, [(t, v * k) for t, v in pts], path, size=1.15, oq=0.5, jitter=0.03, growl=0.4, breath=0.3, vib=(6.2, 0.02), env=env)
    gurgle = squelch(0.8, rng, 120, 700, 0.6)
    return finish(echo_tube(mix((a, 0, 0.85), (b, 0.04, 0.5), (gurgle, d - 0.6, 0.25)), 90.0, 0.3, 3), 0.85, 0.55, room=2.2)


@sfx("entity.whisperer.blink", 2)
def s_whisper_blink(rng):
    """Шаг сквозь тень: втянутый вдох, сухой хлопок пустоты, шёпот тает за спиной."""
    inhale = breath_noise(0.35, rng, 600, 5000, [(0, 0), (0.8, 1), (1, 0)])
    pop = thud(0.18, 260, 70)
    swish = whoosh(0.45, rng, 4000, 500, env=((0, 0), (0.1, 1), (1, 0)))
    tail = voice(0.6, rng, [(0, 520), (1, 340)], [(0, "i"), (1, "e")], size=0.85, oq=0.5, breath=3.0, env=[(0, 0), (0.2, 1), (1, 0)])
    return finish(mix((inhale, 0, 0.4), (pop, 0.33, 0.7), (swish, 0.32, 0.45), (echo_tube(tail, 31.0, 0.45, 4), 0.4, 0.4)), 0.65, 0.5, room=1.6)


@sfx("entity.whisperer.curse", 2)
def s_whisper_curse(rng):
    """Проклятие: несколько шёпотов наперебой, слоги без смысла, книзу — гул."""
    parts = []
    t = 0.0
    for k in range(int(rng.integers(5, 8))):
        d = rng.uniform(0.18, 0.4)
        f = rng.uniform(300, 520)
        vw = [str(rng.choice(["a", "e", "i", "o", "u"])) for _ in range(2)]
        syl = voice(d, rng, [(0, f), (1, f * rng.uniform(0.8, 1.1))], [(0, vw[0]), (1, vw[1])], size=rng.uniform(0.8, 1.05), oq=0.5,
                    breath=rng.uniform(2.0, 3.5), env=[(0, 0), (0.25, 1), (1, 0)])
        parts.append((syl, t + rng.uniform(0, 0.05), 0.55))
        t += d * rng.uniform(0.45, 0.8)
    drone = voice(t + 0.6, rng, [(0, 70), (1, 58)], [(0, "u"), (1, "o")], size=2.0, oq=0.4, growl=0.3, breath=0.2,
                  env=[(0, 0), (0.3, 1), (1, 0)])
    parts.append((drone, 0.05, 0.3))
    return finish(mix(*parts), 0.65, 0.5, room=1.6)


@sfx("entity.tumor.lash", 2)
def s_tumor_lash(rng):
    """Мокрый хлыст: свист щупалец и шлепок с брызгами."""
    swish = whoosh(0.3, rng, 600, 3200, env=((0, 0), (0.7, 1), (1, 0)))
    slap = squelch(0.25, rng, 250, 2200, 0.8) * np.exp(-tl(0.25) / 0.08)
    return finish(mix((swish, 0, 0.6), (slap, 0.22, 1.0), (thud(0.2, 140, 60), 0.22, 0.5)), 0.8, 0.12)


@sfx("entity.tumor.spores", 2)
def s_tumor_spores(rng):
    """Гнойники лопаются один за другим, облако спор шипит."""
    parts = []
    for k in range(int(rng.integers(5, 8))):
        parts.append((squelch(0.12, rng, 300, 1800, 1.0) * np.exp(-tl(0.12) / 0.04), 0.05 + k * rng.uniform(0.05, 0.09), 0.7))
    hiss = breath_noise(1.4, rng, 1800, 7000, [(0, 0), (0.15, 1), (1, 0)])
    groan = voice(0.8, rng, [(0, 120), (1, 90)], [(0, "o"), (1, "u")], size=2.3, oq=0.5, nasal=0.8, breath=0.3, env=[(0, 0), (0.2, 1), (1, 0)])
    parts += [(hiss, 0.15, 0.18), (groan, 0.0, 0.4)]
    return finish(mix(*parts), 0.75, 0.3)


@sfx("entity.shardback.burst", 2)
def s_shardback_burst(rng):
    """Друза стреляет: глухой хлопок, хруст, осколки шелестят в стороны, следом — тихий низкий звон."""
    parts = [(thud(0.28, 170, 62), 0, 0.9), (shatter(0.6, rng, 12, 900, 3200), 0, 0.6)]
    for k in range(3):
        parts.append((whoosh(0.22, rng, 1700, 600, 0.8, ((0, 0), (0.2, 1), (1, 0))), 0.02 + k * 0.05, 0.22))
    for k, m in enumerate((74, 79, 81)):
        parts.append((glass(midi(m), 0.8, rng, 0.35, 0.5), 0.06 + k * 0.08, 0.12))
    return finish(mix(*parts), 0.78, 0.25)


@sfx("entity.storm_wisp.nova", 2)
def s_wisp_nova(rng):
    """Разряд во все стороны: треск статики нарастает и лопается раскатом."""
    c = crackle(0.35, rng, 40, 2000, 9000, 0.35)
    build = c * curve(len(c), [(0, 0.2), (1, 1)])
    buf = np.zeros(int(1.4 * SR))
    place(buf, build * 0.3, 0)
    crack = highpass(noise(int(0.06 * SR), rng), 1200) * np.exp(-np.arange(int(0.06 * SR)) / SR / 0.015)
    for k in range(3):
        place(buf, crack * (0.8 - k * 0.2), 0.35 + k * 0.03)
    place(buf, lowpass(noise(int(1.0 * SR), rng), 220) * np.exp(-tl(1.0) / 0.45) * 2.2, 0.37)
    place(buf, thud(0.4, 110, 45) * 0.8, 0.36)
    return finish(buf, 0.85, 0.35, room=1.3)


@sfx("entity.grove_keeper.root")
def s_keeper_root(rng):
    """Корни уходят в землю: скрип ствола, хруст земли, низкий гул."""
    parts = [(creak(1.6, rng, (36, 48), 3.4), 0, 0.7), (crackle(1.2, rng, 30, 300, 2500, 0.3), 0.2, 0.5),
             (thud(0.6, 70, 30), 0.15, 0.7), (breath_noise(1.4, rng, 150, 900, [(0, 0), (0.3, 1), (1, 0)]), 0.1, 0.4)]
    return finish(mix(*parts), 0.8, 0.35, room=1.4)


@sfx("entity.void_ray.pulse", 2)
def s_ray_pulse(rng):
    """Волна Пустоты: скат поёт вниз — нисходящий стон с гулкими отражениями."""
    f = rng.uniform(260, 300)
    song = voice(1.5, rng, [(0, f), (0.3, f * 1.1), (1, f * 0.45)], [(0, "o"), (0.5, "u"), (1, "u")], size=2.6, oq=0.6, breath=0.15,
                 vib=(3.5, 0.02), env=[(0, 0), (0.2, 1), (0.8, 0.7), (1, 0)])
    sub = tone_sweep(1.2, 70, 38)
    sub = sub * curve(len(sub), [(0, 0), (0.3, 1), (1, 0)])
    return finish(echo_tube(mix((song, 0, 0.8), (sub, 0.3, 0.5)), 140.0, 0.35, 3), 0.8, 0.6, room=2.4)


# --- Врата (п. 4.124) ---

def gate_grind(d, rng, lo=70, hi=620, grains=26):
    """Камень трётся о камень: низкий шорох рваными толчками."""
    x = breath_noise(d, rng, lo, hi, [(0, 0), (0.08, 1), (0.9, 0.8), (1, 0)])
    t = tl(d)
    jerk = 0.55 + 0.45 * np.abs(np.sin(2 * np.pi * rng.uniform(5, 7) * t + 1.7 * np.sin(2 * np.pi * 1.3 * t)))
    return mix((x * jerk[:len(x)], 0, 1.0), (crackle(d, rng, grains, 500, 2600, d * 0.7), 0, 0.35))


@sfx("block.gate.raise")
def s_gate_raise(rng):
    """Арка собирается: земля гудит, камни срываются с места, гул поднимается на октаву."""
    d = 3.6
    drone = tone_sweep(d, 41, 82) * curve(int(d * SR), [(0, 0), (0.2, 0.7), (0.8, 1), (1, 0)])
    air = tone_sweep(d, 220, 330) * curve(int(d * SR), [(0, 0), (0.6, 0.7), (1, 0)])
    return finish(mix((drone, 0, 0.75), (air, 0, 0.1), (gate_grind(3.0, rng), 0.1, 0.75), (whoosh(2.4, rng, 180, 1500, 0.9), 0.5, 0.3),
                      (thud(0.8, 70, 32), 0.0, 0.7), (glass(659.3, 1.6, rng, 1.0), 2.5, 0.14), (glass(987.8, 1.4, rng, 0.9), 2.7, 0.1)), 0.85, 0.4, room=1.8)


@sfx("block.gate.stone", 4)
def s_gate_stone(rng):
    """Камень встал на место: глухой удар, щелчок грани, крошка."""
    f = rng.uniform(105, 150)
    return finish(mix((thud(0.32, f, f * 0.42), 0, 1.0), (breath_noise(0.09, rng, 700, 3200, [(0, 0), (0.05, 1), (1, 0)]), 0, 0.5),
                      (crackle(0.35, rng, 7, 900, 3800, 0.25), 0.03, 0.35)), 0.8, 0.22, room=0.9)


@sfx("block.gate.rune", 2)
def s_gate_rune(rng):
    """Руна загорелась: чистый камертон с тёплым низом."""
    f = 523.3
    return finish(mix((glass(f, 1.5, rng, 0.9, 1.1), 0, 0.8), (glass(f * 1.498, 1.2, rng, 0.7), 0.015, 0.35), (thud(0.25, 180, 90), 0, 0.4),
                      (tone_sweep(0.8, f / 2, f / 2) * curve(int(0.8 * SR), [(0, 0), (0.1, 1), (1, 0)]), 0, 0.22)), 0.7, 0.4, room=1.6)


@sfx("block.gate.open")
def s_gate_open(rng):
    """Завеса раскрылась: вдох, мягкий гулкий удар, расходящаяся волна и аккорд."""
    parts = [(whoosh(0.7, rng, 260, 2400, 0.9, ((0, 0), (0.85, 1), (1, 0))), 0, 0.5), (thud(1.1, 96, 34), 0.62, 1.0),
             (whoosh(1.9, rng, 2600, 240, 0.8, ((0, 0), (0.06, 1), (1, 0))), 0.62, 0.5)]
    for i, f in enumerate((293.7, 440.0, 587.3, 740.0, 1174.7)):
        parts.append((glass(f, 2.6 - 0.2 * i, rng, 1.4), 0.64 + 0.05 * i, 0.34 - 0.045 * i))
    pad = tone_sweep(2.6, 146.8, 146.8) + 0.6 * tone_sweep(2.6, 220.4, 219.6)
    parts.append((pad * curve(len(pad), [(0, 0), (0.15, 1), (1, 0)]), 0.62, 0.2))
    return finish(mix(*parts), 0.85, 0.5, room=2.2)


@sfx("block.gate.close")
def s_gate_close(rng):
    """Завеса схлопнулась: волна втягивается в точку, хлопок, гаснущий звон."""
    return finish(mix((whoosh(0.75, rng, 240, 3000, 0.8, ((0, 0), (0.9, 1), (1, 0))), 0, 0.55), (tone_sweep(0.7, 440, 110) * curve(int(0.7 * SR), [(0, 0), (0.4, 1), (1, 0.2)]), 0, 0.22),
                      (thud(0.5, 120, 44), 0.7, 0.9), (glass(587.3, 1.2, rng, 0.6), 0.72, 0.2), (glass(440.0, 1.4, rng, 0.8), 0.78, 0.2)), 0.8, 0.4, room=1.7)


@sfx("block.gate.link")
def s_gate_link(rng):
    """Две арки нашли друг друга: голос, ответ издалека и общий аккорд."""
    far = reverb(glass(784.0, 1.6, rng, 0.9), 1.8, 0.75, 5)
    parts = [(glass(523.3, 1.4, rng, 0.8), 0, 0.7), (far, 0.45, 0.5)]
    for i, f in enumerate((523.3, 784.0, 1046.5)):
        parts.append((glass(f, 2.2, rng, 1.3), 1.05, 0.4 - 0.08 * i))
    parts.append((thud(0.5, 110, 55), 1.05, 0.5))
    return finish(mix(*parts), 0.8, 0.45, room=1.9)


@sfx("block.gate.travel", 3)
def s_gate_travel(rng):
    """Шаг сквозь завесу: плёнка чмокнула, ветер мимо ушей, искры."""
    f = rng.uniform(300, 380)
    return finish(mix((bubble(f, 0.16, 0.9, rng), 0, 0.5), (whoosh(0.85, rng, 500, 3600, 0.8, ((0, 0), (0.25, 1), (1, 0))), 0.02, 0.8),
                      (tone_sweep(0.6, 180, 420) * curve(int(0.6 * SR), [(0, 0), (0.3, 1), (1, 0)]), 0.04, 0.25),
                      *[(glass(float(rng.uniform(1300, 2600)), 0.6, rng, 0.3), 0.12 + 0.09 * i, 0.13) for i in range(4)]), 0.75, 0.35, room=1.4)


@sfx("block.gate.hum", 3)
def s_gate_hum(rng):
    """Открытая завеса дышит: низкий переливчатый гул и далёкий ветер."""
    d = 2.6
    t = tl(d)
    b = rng.uniform(0.5, 0.9)
    hum = np.sin(2 * np.pi * 73.4 * t + 0.9 * np.sin(2 * np.pi * b * t)) + 0.55 * np.sin(2 * np.pi * 110.3 * t + 1.2 * np.sin(2 * np.pi * b * 1.5 * t)) + 0.25 * np.sin(2 * np.pi * 220.7 * t)
    hum = hum * curve(int(d * SR), [(0, 0), (0.3, 1), (0.7, 1), (1, 0)])[:len(hum)]
    return finish(mix((hum, 0, 0.5), (breath_noise(d, rng, 350, 1500, [(0, 0), (0.5, 1), (1, 0)]), 0, 0.16),
                      (glass(float(rng.choice((587.3, 740.0, 880.0))), 1.6, rng, 0.9), rng.uniform(0.4, 1.0), 0.07)), 0.5, 0.3, room=1.6)


# --- Большие машины (п. 4.132) ---

@sfx("block.machine.raise")
def s_machine_raise(rng):
    """Машина складывается: гул земли, камни ложатся ярус за ярусом, в конце звонкий замок."""
    d = 2.6
    drone = tone_sweep(d, 46, 74) * curve(int(d * SR), [(0, 0), (0.25, 0.8), (0.8, 1), (1, 0)])
    parts = [(drone, 0, 0.7), (gate_grind(2.1, rng, 70, 560, 18), 0.05, 0.6)]
    for i in range(6):
        f = 92 + 9 * i
        parts.append((thud(0.34, f, f * 0.45), 0.18 + 0.33 * i, 0.55))
    parts += [(thud(0.7, 84, 34), 2.05, 0.9), (glass(523.3, 1.2, rng, 0.8), 2.08, 0.16), (glass(784.0, 1.0, rng, 0.7), 2.12, 0.1)]
    return finish(mix(*parts), 0.85, 0.35, room=1.4)


@sfx("item.mallet.strike", 3)
def s_mallet_strike(rng):
    """Молоток зодчего по камню: тугой низкий удар, латунный отзвук и эфирный выдох."""
    f = rng.uniform(150, 175)
    brass = float(rng.choice((392.0, 440.0, 466.2)))
    return finish(mix((thud(0.42, f, f * 0.42), 0, 1.0), (breath_noise(0.09, rng, 260, 1100, [(0, 1), (0.3, 0.6), (1, 0)]), 0, 0.45),
                      (glass(brass, 0.9, rng, 0.45, 0.5), 0.012, 0.2), (whoosh(0.5, rng, 300, 1300, 0.7, ((0, 0), (0.25, 1), (1, 0))), 0.05, 0.25)), 0.8, 0.25, room=0.9)


@sfx("item.mallet.dull", 2)
def s_mallet_dull(rng):
    """Не сложилось: глухой стук без отзвука, крошка осыпалась."""
    f = rng.uniform(105, 125)
    return finish(mix((thud(0.24, f, f * 0.55), 0, 1.0), (breath_noise(0.07, rng, 180, 700, [(0, 1), (1, 0)]), 0, 0.4), (crackle(0.3, rng, 7, 500, 1500, 0.4), 0.05, 0.2)), 0.65, 0.1, room=0.4)


@sfx("item.mallet.ghost", 2)
def s_mallet_ghost(rng):
    """Чертёж проступает: шелест мела и две тихие ноты вверх."""
    a = float(rng.choice((392.0, 440.0)))
    return finish(mix((breath_noise(0.55, rng, 500, 1700, [(0, 0), (0.3, 1), (1, 0)]), 0, 0.3), (glass(a, 0.9, rng, 0.5, 0.4), 0.06, 0.3), (glass(a * 1.5, 1.0, rng, 0.6, 0.35), 0.2, 0.26)), 0.55, 0.3, room=1.1)


@sfx("item.mallet.ready")
def s_mallet_ready(rng):
    """Последний блок на месте: гул камня и тёплое трезвучие."""
    parts = [(thud(0.5, 98, 49), 0, 0.5)]
    for i, f in enumerate((293.7, 370.0, 440.0, 587.3)):
        parts.append((glass(f, 1.3, rng, 0.8, 0.4), 0.04 + 0.1 * i, 0.26))
    return finish(mix(*parts), 0.65, 0.32, room=1.3)


@sfx("block.mill.roll", 3)
def s_mill_roll(rng):
    """Катки идут по кругу: тяжёлый каменный рокот двумя волнами и сухой хруст зерна."""
    d = 1.5
    t = tl(d)
    env = [(0, 0), (0.22, 1), (0.75, 0.9), (1, 0)]
    low = breath_noise(d, rng, 45, 240, env)
    body = breath_noise(d, rng, 220, 760, env)
    turn = 0.62 + 0.38 * np.sin(2 * np.pi * 1.33 * t + rng.uniform(0, 6)) ** 2
    hum = np.sin(2 * np.pi * 61 * t + 0.6 * np.sin(2 * np.pi * 2.6 * t)) * curve(int(d * SR), env)
    return finish(mix((low * turn, 0, 0.9), (body * turn, 0, 0.32), (hum, 0, 0.35), (crackle(d * 0.85, rng, 13, 500, 1900, d), 0.08, 0.3)), 0.62, 0.15, room=0.7)


@sfx("block.mill.done", 3)
def s_mill_done(rng):
    """Помол высыпался в лоток: шорох зёрен и мягкий тёплый колокольчик."""
    f = float(rng.choice((392.0, 440.0, 493.9)))
    pour = breath_noise(0.5, rng, 500, 2300, [(0, 0), (0.12, 1), (0.5, 0.5), (1, 0)])
    return finish(mix((pour, 0, 0.42), (crackle(0.5, rng, 16, 600, 2200, 0.35), 0, 0.5), (thud(0.2, 170, 90), 0, 0.4), (glass(f, 0.9, rng, 0.5), 0.06, 0.2)), 0.6, 0.2, room=0.8)


@sfx("block.furnace.roar", 3)
def s_furnace_roar(rng):
    """Горн дышит жаром: ровный низкий гул пламени в глиняном брюхе, редкий треск."""
    d = 2.4
    env = [(0, 0), (0.25, 1), (0.75, 1), (1, 0)]
    t = tl(d)
    x = fire(d, rng, 1.0, 5) * curve(int(d * SR), env)
    belly = np.sin(2 * np.pi * 54 * t + 1.1 * np.sin(2 * np.pi * 3.1 * t)) * curve(int(d * SR), env)
    return finish(echo_tube(mix((lowpass(x, 900), 0, 0.9), (belly, 0, 0.3)), 9.0, 0.3, 3), 0.55, 0.12, room=0.7)


@sfx("block.furnace.bellows", 3)
def s_furnace_bellows(rng):
    """Мехи: кожа скрипнула, широкий выдох в угли."""
    out = whoosh(0.8, rng, 520, 180, 0.9, ((0, 0), (0.22, 1), (1, 0)))
    flare = breath_noise(0.7, rng, 120, 520, [(0, 0), (0.35, 1), (1, 0)])
    skin = tone_sweep(0.22, 150, 210) * curve(int(0.22 * SR), [(0, 0), (0.4, 1), (1, 0)])
    return finish(mix((skin, 0, 0.12), (out, 0.05, 0.7), (flare, 0.2, 0.5)), 0.5, 0.12, room=0.6)


@sfx("block.furnace.done", 3)
def s_furnace_done(rng):
    """Плавка готова: расплав плеснул, шипение остывает, глубокий тёплый звон."""
    f = float(rng.choice((261.6, 293.7, 329.6)))
    hiss = breath_noise(0.7, rng, 500, 2000, [(0, 0), (0.08, 1), (0.4, 0.4), (1, 0)])
    return finish(mix((bubble(150, 0.22, 0.7), 0, 0.5), (thud(0.35, 105, 48), 0, 0.7), (hiss, 0.05, 0.22), (glass(f, 1.3, rng, 0.9), 0.08, 0.34), (glass(f * 1.5, 1.0, rng, 0.7), 0.12, 0.14)), 0.65, 0.25, room=1.0)


# --- Сборочный стан и нитевод (п. 4.133) ---

@sfx("block.stand.work", 3)
def s_stand_work(rng):
    """Стан за работой: латунные суставы мягко переступают, катушка стрекочет, нить вжикает сквозь ткань."""
    d = 0.7
    parts = [(breath_noise(0.34, rng, 420, 1500, [(0, 0), (0.4, 1), (1, 0)]), 0.12, 0.22)]
    for i in range(4):
        parts.append((thud(0.1, 230 + 14 * i, 150), 0.02 + 0.13 * i + rng.uniform(0, 0.02), 0.34 - 0.04 * i))
    parts += [(tone_sweep(0.3, 190, 260) * curve(int(0.3 * SR), [(0, 0), (0.3, 1), (1, 0)]), 0.05, 0.14), (glass(float(rng.choice((392.0, 440.0, 523.3))), 0.5, rng, 0.4), 0.42, 0.09)]
    return finish(mix(*parts), 0.45, 0.15, room=0.6)


@sfx("block.stand.done", 3)
def s_stand_done(rng):
    """Вещь готова: нить затянулась, деревянный стук о лоток и два тёплых колокольчика."""
    f = float(rng.choice((392.0, 440.0, 493.9)))
    pull = whoosh(0.3, rng, 420, 900, 0.8, ((0, 0), (0.7, 1), (1, 0)))
    return finish(mix((pull, 0, 0.3), (thud(0.22, 190, 95), 0.26, 0.6), (glass(f, 1.0, rng, 0.6), 0.28, 0.24), (glass(f * 1.25, 1.1, rng, 0.6), 0.4, 0.18)), 0.6, 0.2, room=0.9)


@sfx("block.reel.pull", 3)
def s_reel_pull(rng):
    """Нить сматывается с катушки: мягкий стрекот всё быстрее, под ним шёлковый шорох."""
    parts, at = [(breath_noise(0.55, rng, 500, 1700, [(0, 0), (0.5, 1), (1, 0)]), 0, 0.3)], 0.0
    for i in range(9):
        parts.append((thud(0.05, 330 + 12 * i, 230), at, 0.3))
        at += 0.085 * 0.88 ** i
    return finish(mix(*parts), 0.45, 0.15, room=0.6)


@sfx("block.reel.link")
def s_reel_link(rng):
    """Нить натянулась между катушками: мягкий щипок струны и долгий светлый отзвук."""
    d = 1.4
    t = tl(d)
    string = sum(np.sin(2 * np.pi * 220 * k * t) * np.exp(-t * (2.4 + 1.6 * k)) / k for k in (1, 2, 3)) * curve(int(d * SR), [(0, 0), (0.01, 1), (1, 0)])
    return finish(mix((string, 0.04, 0.5), (thud(0.12, 240, 140), 0, 0.3), (glass(659.3, 1.2, rng, 0.8), 0.08, 0.2), (glass(880.0, 1.0, rng, 0.7), 0.16, 0.1)), 0.6, 0.25, room=1.1)


# --- Рудный зов (п. 4.134) ---

@sfx("block.caller.hum", 3)
def s_caller_hum(rng):
    """Зов уходит в породу: низкий каменный гул с медленной волной, в глубине отзываются глухие стуки."""
    d = 2.6
    t, env = tl(d), [(0, 0), (0.3, 1), (0.7, 0.9), (1, 0)]
    f = float(rng.choice((73.4, 82.4, 87.3)))
    wave = 0.7 + 0.3 * np.sin(2 * np.pi * 0.9 * t + rng.uniform(0, 6))
    hum = (np.sin(2 * np.pi * f * t) + 0.5 * np.sin(2 * np.pi * f * 1.5 * t + 0.7 * np.sin(2 * np.pi * 1.7 * t)) + 0.16 * np.sin(2 * np.pi * f * 3 * t)) * wave * curve(int(d * SR), env)
    parts = [(hum, 0, 0.42), (breath_noise(d, rng, 60, 320, env), 0, 0.4), (glass(f * 6, 1.4, rng, 0.9), 0.7, 0.06)]
    for k in range(3):
        parts.append((thud(0.3, 96 - 12 * k, 44), 0.5 + 0.62 * k + rng.uniform(0, 0.12), 0.34 - 0.08 * k))
    return finish(echo_tube(mix(*parts), 14.0, 0.3, 3), 0.5, 0.25, room=1.4)


@sfx("block.caller.done", 3)
def s_caller_done(rng):
    """Глыба вышла: камень скрежетнул о кольцо, грузно лёг на лоток, отвес отозвался тёплым звоном."""
    f = float(rng.choice((329.6, 349.2, 392.0)))
    grind = breath_noise(0.4, rng, 160, 900, [(0, 0), (0.3, 0.8), (0.7, 1), (1, 0)])
    return finish(mix((grind, 0, 0.4), (crackle(0.4, rng, 9, 260, 1100, 0.3), 0.05, 0.4), (thud(0.4, 120, 46), 0.3, 0.95), (thud(0.2, 210, 100), 0.33, 0.4),
                      (glass(f, 1.5, rng, 0.9), 0.36, 0.22), (glass(f * 1.5, 1.2, rng, 0.7), 0.44, 0.1)), 0.65, 0.25, room=1.2)


# --- Магический сад и Рунный жнец (п. 4.143) ---

@sfx("block.essence_flower.bloom", 3)
def s_flower_bloom(rng):
    """Бутон раскрывается: лепестки мягко расходятся один за другим, в чашечке отзывается тёплый колокольчик."""
    f = float(rng.choice((392.0, 440.0, 493.9)))
    parts = [(breath_noise(0.5, rng, 400, 1700, [(0, 0), (0.3, 1), (1, 0)]), 0, 0.2)]
    for i, k in enumerate((1, 1.25, 1.5)):
        parts.append((glass(f * k, 1.1 - 0.15 * i, rng, 0.7), 0.12 + 0.11 * i, 0.26 - 0.06 * i))
    return finish(mix(*parts), 0.5, 0.25, room=1.0)


@sfx("block.essence_flower.sprout", 3)
def s_flower_sprout(rng):
    """Росток пробивает почву: земля чуть вздулась, стебель вытянулся вверх."""
    f = float(rng.choice((329.6, 370.0, 415.3)))
    stem = tone_sweep(0.32, f * 0.6, f * 1.1) * curve(int(0.32 * SR), [(0, 0), (0.4, 1), (1, 0)])
    return finish(mix((thud(0.18, 150, 80), 0, 0.7), (crackle(0.25, rng, 7, 220, 900, 0.25), 0.02, 0.3), (stem, 0.1, 0.2), (glass(f * 1.5, 0.9, rng, 0.6), 0.32, 0.18)), 0.5, 0.2, room=0.8)


@sfx("block.essence_flower.brush", 3)
def s_flower_brush(rng):
    """Кисть проходит по лепесткам: два мягких мазка и еле слышная россыпь пыльцы."""
    parts = [(breath_noise(0.2, rng, 600, 2200, [(0, 0), (0.4, 1), (1, 0)]), 0, 0.5), (breath_noise(0.24, rng, 500, 1900, [(0, 0), (0.4, 1), (1, 0)]), 0.2, 0.45)]
    for i in range(3):
        parts.append((glass(float(rng.uniform(700, 1050)), 0.4, rng, 0.35), 0.18 + 0.1 * i, 0.08))
    return finish(mix(*parts), 0.38, 0.15, room=0.6)


@sfx("block.essence_flower.harvest", 3)
def s_flower_harvest(rng):
    """Кристаллы сняты: стебель щёлкнул, грани коротко звякнули друг о друга."""
    f = float(rng.choice((523.3, 587.3, 659.3)))
    return finish(mix((thud(0.1, 260, 140), 0, 0.6), (breath_noise(0.22, rng, 500, 2000, [(0, 0), (0.2, 1), (1, 0)]), 0, 0.3),
                      (glass(f, 0.8, rng, 0.5), 0.04, 0.26), (glass(f * 1.33, 0.7, rng, 0.45), 0.11, 0.18)), 0.5, 0.2, room=0.7)


@sfx("block.greenhouse_sun.light")
def s_sun_light(rng):
    """Солнце теплицы разгорается: тёплый вдох и мажорный аккорд, как рассвет сквозь стекло."""
    warm = tone_sweep(1.8, 98, 147) * curve(int(1.8 * SR), [(0, 0), (0.5, 1), (1, 0)])
    parts = [(warm, 0, 0.4), (breath_noise(1.4, rng, 200, 1200, [(0, 0), (0.6, 1), (1, 0)]), 0, 0.2)]
    for i, f in enumerate((294.0, 370.0, 440.0, 587.3)):
        parts.append((glass(f, 1.9 - 0.2 * i, rng, 1.0), 0.35 + 0.16 * i, 0.3 - 0.05 * i))
    return finish(mix(*parts), 0.6, 0.35, room=1.4)


@sfx("block.greenhouse_sun.fade")
def s_sun_fade(rng):
    """Тепло ушло: гул сползает вниз, две ноты гаснут."""
    low = tone_sweep(1.1, 147, 82) * curve(int(1.1 * SR), [(0, 0), (0.15, 1), (1, 0)])
    return finish(mix((low, 0, 0.5), (breath_noise(0.9, rng, 180, 900, [(0, 0), (0.1, 1), (1, 0)]), 0, 0.2), (glass(440.0, 1.0, rng, 0.7), 0.05, 0.2), (glass(330.0, 1.2, rng, 0.8), 0.25, 0.2)), 0.5, 0.25, room=1.1)


@sfx("block.reaper.hum", 3)
def s_reaper_hum(rng):
    """Серпы кружат у бутона: воздух дышит под лезвиями, в мачте тихо поёт дерево."""
    d = 2.4
    t = tl(d)
    f = float(rng.choice((110.0, 123.5, 130.8)))
    env = [(0, 0), (0.3, 1), (0.7, 0.9), (1, 0)]
    wood = (np.sin(2 * np.pi * f * t) + 0.35 * np.sin(2 * np.pi * f * 2 * t)) * (0.75 + 0.25 * np.sin(2 * np.pi * 1.3 * t + rng.uniform(0, 6))) * curve(int(d * SR), env)
    parts = [(wood, 0, 0.3)]
    for i in range(3):
        parts.append((whoosh(0.7, rng, 260, 900, 0.8, ((0, 0), (0.5, 1), (1, 0))), 0.1 + 0.68 * i, 0.22))
    return finish(mix(*parts), 0.4, 0.2, room=1.0)


@sfx("block.reaper.cut", 3)
def s_reaper_cut(rng):
    """Серп срезает стебель: короткий мах, сочный щелчок, шорох листьев."""
    sw = whoosh(0.28, rng, 420, 1500, 0.8, ((0, 0), (0.6, 1), (1, 0)))
    return finish(mix((sw, 0, 0.55), (thud(0.08, 300, 150), 0.17, 0.6), (breath_noise(0.3, rng, 450, 1900, [(0, 0), (0.15, 1), (1, 0)]), 0.18, 0.35), (glass(float(rng.choice((587.3, 659.3))), 0.5, rng, 0.4), 0.18, 0.08)), 0.5, 0.12, room=0.6)


@sfx("block.reaper.sow", 3)
def s_reaper_sow(rng):
    """Семя в землю: острие входит в почву, земля осыпается следом."""
    return finish(mix((thud(0.16, 170, 85), 0, 0.8), (crackle(0.22, rng, 6, 200, 900, 0.25), 0.05, 0.35), (breath_noise(0.2, rng, 300, 1200, [(0, 0), (0.2, 1), (1, 0)]), 0.04, 0.25)), 0.45, 0.1, room=0.5)


# --- Башня мага, странствующий арканист, живой том (п. 4.123) ---

@sfx("block.tower_heart.wake")
def s_heart_wake(rng):
    """Сердце башни просыпается: два глухих удара, гул стен, из него поднимается хрустальный аккорд."""
    parts = [(thud(0.7, 74, 34), 0.0, 1.0), (thud(0.6, 66, 32), 0.42, 0.75), (thud(0.8, 82, 36), 1.25, 1.1)]
    drone = tone_sweep(3.2, 55, 110) * curve(int(3.2 * SR), [(0, 0), (0.35, 0.6), (0.6, 1), (1, 0)])
    parts.append((drone, 0.5, 0.4))
    for i, f in enumerate((440.0, 554.4, 659.3, 880.0, 1108.7)):
        parts.append((glass(f, 2.6 - i * 0.2, rng, 1.3), 1.3 + i * 0.13, 0.42 - i * 0.05))
    parts.append((whoosh(1.4, rng, 300, 2600, 0.8), 0.6, 0.3))
    return finish(mix(*parts), 0.85, 0.5, room=2.2)


@sfx("block.tower_heart.hum", 2)
def s_heart_hum(rng):
    """Спокойный гул сердца: два мягких удара и далёкий звон."""
    f = float(rng.choice((587.3, 659.3, 880.0)))
    d = 2.4
    hum = np.sin(2 * np.pi * 110 * tl(d)) * 0.5 + np.sin(2 * np.pi * 165.4 * tl(d)) * 0.25
    hum = hum * curve(int(d * SR), [(0, 0), (0.4, 1), (1, 0)])
    return finish(mix((hum, 0, 0.5), (thud(0.4, 60, 34), 0.2, 0.35), (thud(0.35, 54, 32), 0.55, 0.25), (glass(f, 1.6, rng, 0.9), 0.7, 0.16)), 0.45, 0.35, room=1.8)


def mutter(rng, pitches, syll, size=1.02, gap=0.03, clink=0.0):
    """Невнятная речь арканиста: слоги с тёплым голосом; pitches — ход тона по слогам."""
    at, parts, vow = 0.0, [], list("aouei")
    for k in range(syll):
        d = rng.uniform(0.11, 0.2) * (1.5 if k == syll - 1 else 1)
        f = float(np.interp(k / max(1, syll - 1), np.linspace(0, 1, len(pitches)), pitches)) * rng.uniform(0.95, 1.05)
        a, b = rng.choice(vow, 2, replace=False)
        x = voice(d, rng, [(0, f * 0.96), (0.4, f * 1.05), (1, f * 0.93)], [(0, a), (1, b)], size=size, oq=0.62, breath=0.14, nasal=0.25,
                  env=[(0, 0), (0.18, 1), (0.75, 0.8), (1, 0)])
        parts.append((x, at, rng.uniform(0.75, 1.0)))
        if rng.random() < 0.5:  # согласная: короткий шорох
            parts.append((breath_noise(0.05, rng, 1300, 3800, [(0, 0), (0.3, 1), (1, 0)]), max(0.0, at - 0.03), 0.14))
        at += d + gap * rng.uniform(0.4, 1.8)
    if clink:
        for _ in range(2):
            parts.append((glass(rng.uniform(1700, 2900), 0.3, rng, 0.12), rng.uniform(0, at), clink))
    return mix(*parts)


@sfx("entity.wandering_arcanist.ambient", 4)
def s_arcanist_ambient(rng):
    base = rng.uniform(128, 146)
    return finish(mutter(rng, (base, base * 1.18, base * 0.92), int(rng.integers(3, 6)), clink=0.12), 0.6, 0.18, room=0.8)


@sfx("entity.wandering_arcanist.yes", 3)
def s_arcanist_yes(rng):
    """Довольное «а-га»: тон вверх, звякают склянки."""
    return finish(mutter(rng, (132, 190), 2, gap=0.05, clink=0.22), 0.65, 0.18, room=0.8)


@sfx("entity.wandering_arcanist.no", 3)
def s_arcanist_no(rng):
    """«М-м»: носовое, тон вниз."""
    d = rng.uniform(0.35, 0.5)
    x = voice(d, rng, [(0, 150), (0.5, 128), (1, 104)], [(0, "u"), (1, "u")], size=1.05, oq=0.7, breath=0.1, nasal=1.0, env=[(0, 0), (0.15, 1), (0.7, 0.8), (1, 0)])
    return finish(x, 0.6, 0.18, room=0.8)


@sfx("entity.wandering_arcanist.hurt", 2)
def s_arcanist_hurt(rng):
    x = voice(0.3, rng, [(0, 170), (0.25, rng.uniform(230, 260)), (1, 150)], [(0, "o"), (0.4, "a"), (1, "o")], size=1.02, oq=0.55, jitter=0.03, breath=0.25,
              env=[(0, 0), (0.06, 1), (0.6, 0.6), (1, 0)])
    return finish(mix((x, 0, 0.9), (shatter(0.4, rng, 5, 1800, 4200), 0.02, 0.25)), 0.7, 0.18)


@sfx("entity.wandering_arcanist.blink", 2)
def s_arcanist_blink(rng):
    """Исчезает: плащ схлопывается, искры-колокольчики уходят вверх."""
    parts = [(whoosh(0.45, rng, 2600, 420, 0.9), 0, 0.8), (thud(0.25, 120, 60), 0.32, 0.5)]
    for i in range(6):
        parts.append((glass(900 * 1.19 ** i * rng.uniform(0.98, 1.02), 0.6, rng, 0.25), 0.3 + i * 0.05, 0.28 - i * 0.03))
    return finish(mix(*parts), 0.7, 0.4, room=1.2)


def pages(dur, rng, rate, lo=700, hi=3600, dry=0.6):
    """Шелест страниц: пачка коротких шорохов, как быстро пролистнутая книга; rate — листов в секунду."""
    buf = np.zeros(int(dur * SR) + int(0.1 * SR))
    t = 0.0
    while t < dur - 0.05:
        d = rng.uniform(0.025, 0.06)
        n = int(d * SR)
        flap = normalize(band(noise(n, rng), lo, hi), 1) * np.exp(-np.arange(n) / SR / (d * 0.3)) * smooth_env(n, int(0.002 * SR), 0)
        place(buf, flap * rng.uniform(0.45, 1.0), t)
        t += rng.uniform(0.6, 1.4) / rate
    place(buf, breath_noise(dur, rng, 1500, 5000, [(0, 0), (0.3, 1), (1, 0)]) * (1 - dry) * 0.3, 0)
    return buf


def cover(rng, low=150):
    """Хлопок обложки: глухая кожа и доска."""
    n = int(0.16 * SR)
    slap = normalize(band(noise(n, rng), 250, 2600), 1) * decay(n, 0.018)
    return mix((slap, 0, 0.9), (thud(0.18, low, low * 0.5), 0, 0.8))


@sfx("entity.living_tome.ambient", 3)
def s_tome_ambient(rng):
    d = rng.uniform(0.7, 1.1)
    whisper_ = breath_noise(d, rng, 700, 3600, [(0, 0), (0.2, 1), (0.45, 0.3), (0.65, 0.9), (1, 0)])
    return finish(mix((pages(d, rng, 16), 0, 0.8), (whisper_, 0.1, 0.22)), 0.5, 0.2, room=0.9)


@sfx("entity.living_tome.page", 3)
def s_tome_page(rng):
    """Распахнулась и пролистала сама себя."""
    return finish(mix((whoosh(0.35, rng, 700, 2400, 0.9), 0, 0.35), (pages(rng.uniform(0.6, 0.85), rng, 28), 0.05, 0.9)), 0.65, 0.2, room=0.9)


@sfx("entity.living_tome.bite", 3)
def s_tome_bite(rng):
    return finish(mix((cover(rng, rng.uniform(140, 175)), 0.03, 1.0), (pages(0.18, rng, 30), 0, 0.35)), 0.8, 0.12)


@sfx("entity.living_tome.hurt", 3)
def s_tome_hurt(rng):
    """Рвётся бумага, обложка глухо стукает."""
    n = int(0.28 * SR)
    rip = normalize(band(noise(n, rng), 1200, 8000), 1) * (0.5 + 0.5 * np.sin(2 * np.pi * np.cumsum(curve(n, [(0, 60), (1, 160)])) / SR)) * curve(n, [(0, 0), (0.05, 1), (1, 0)])
    return finish(mix((rip, 0.02, 0.7), (cover(rng, 190), 0, 0.6)), 0.7, 0.12)


@sfx("entity.living_tome.death")
def s_tome_death(rng):
    """Последний шелест: листы разлетаются, переплёт падает плашмя."""
    parts = [(pages(1.3, rng, 24), 0, 0.8), (breath_noise(1.2, rng, 500, 2800, [(0, 0), (0.15, 1), (1, 0)]), 0.05, 0.3), (cover(rng, 120), 1.05, 1.0), (flutter(0.4, rng, 9), 1.2, 0.4)]
    return finish(mix(*parts), 0.75, 0.25, room=1.0)


# ---------- Безумный маг (п. 4.140): старческая хрипотца с лёгким смешком, шелест страниц, стекло и орган в глубине ----------

def mage_voice(dur, rng, f0, vowels, env=None, breath=0.22, growl=0.15, jitter=0.02):
    """Старый голос: дыхание в связках, дрожь; второй голос чуть позже и ниже — он говорит сам с собой."""
    a = voice(dur, rng, f0, vowels, size=1.06, oq=0.5, jitter=jitter, shimmer=0.13, growl=growl, breath=breath, nasal=0.35, env=env, vib=(5.8, 0.018))
    b = voice(dur, rng, [(t, v * 0.5) for t, v in f0], vowels, size=1.25, oq=0.5, jitter=0.02, growl=0.3, breath=0.3, env=env)
    return mix((a, 0, 1.0), (b, 0.045, 0.28))


def giggle(rng, base, count, step=0.13, fall=0.94):
    """Смешок: короткие «хе» друг за другом, каждый чуть ниже."""
    parts, at = [], 0.0
    for i in range(count):
        d = rng.uniform(0.09, 0.125)
        f = base * fall ** i * rng.uniform(0.96, 1.05)
        parts.append((mage_voice(d, rng, [(0, f * 1.12), (0.4, f), (1, f * 0.82)], [(0, "e"), (1, "a")], env=[(0, 0), (0.15, 1), (1, 0)], breath=0.4), at, 0.95 - 0.05 * i))
        at += step * rng.uniform(0.86, 1.2)
    return mix(*parts)


def drone(dur, rng, notes, bright=5, env=((0, 0), (0.3, 1), (0.7, 0.9), (1, 0))):
    """Глухой орган: чистые гармоники с медленным биением."""
    t = tl(dur)
    out = np.zeros_like(t)
    for m in notes:
        for det in (0.997, 1.0, 1.004):
            for h in range(1, bright + 1):
                out += np.sin(2 * np.pi * midi(m) * det * h * t + rng.random() * 6) / h ** 1.5
    return normalize(out, 1) * curve(len(t), list(env))


@sfx("entity.mad_mage.ambient", 4)
def s_mage_ambient(rng):
    """Бормочет себе под нос и иногда хихикает."""
    base = rng.uniform(112, 128)
    talk = mutter(rng, (base, base * 1.35, base * 0.9), int(rng.integers(4, 7)), size=1.08, gap=0.02)
    return finish(mix((talk, 0, 0.8), (giggle(rng, base * 1.5, int(rng.integers(2, 4))), len(talk) / SR + 0.05, 0.6)), 0.55, 0.35, room=1.6)


@sfx("entity.mad_mage.hurt", 3)
def s_mage_hurt(rng):
    x = mage_voice(0.38, rng, [(0, 190), (0.2, rng.uniform(250, 285)), (1, 140)], [(0, "e"), (0.4, "a"), (1, "o")], env=[(0, 0), (0.06, 1), (0.6, 0.6), (1, 0)], breath=0.4)
    return finish(mix((x, 0, 0.95), (pages(0.25, rng, 26), 0.02, 0.4)), 0.72, 0.25, room=1.2)


@sfx("entity.mad_mage.death")
def s_mage_death(rng):
    """Самоцвет посоха лопается, листы кружат вихрем, крик уходит в книгу — и она захлопывается."""
    cry = mage_voice(1.5, rng, [(0, 210), (0.2, 320), (0.6, 260), (1, 90)], [(0, "a"), (0.5, "o"), (1, "u")], env=[(0, 0), (0.08, 1), (0.6, 0.8), (1, 0)], breath=0.4, growl=0.3)
    storm = pages(2.1, rng, 34) * 1.0
    storm = storm * curve(len(storm), [(0, 0.3), (0.7, 1), (0.95, 1), (1, 0)])
    parts = [(shatter(0.9, rng, 18, 500, 2400), 0.45, 0.8), (cry, 0.55, 0.85), (storm, 0.6, 0.7), (whoosh(1.2, rng, 260, 1500, 0.9, ((0, 0), (0.9, 1), (1, 0))), 1.5, 0.45),
             (cover(rng, 110), 2.7, 1.3), (thud(0.7, 90, 34), 2.7, 1.0), (drone(1.4, rng, (38, 45), 4, ((0, 0), (0.1, 1), (1, 0))), 2.72, 0.4), (cover(rng, 130), 3.05, 0.5)]
    return finish(mix(*parts), 0.92, 0.4, room=2.2)


@sfx("entity.mad_mage.arise")
def s_mage_arise(rng):
    """Гримуар стучит изнутри, распахивается, страницы вздымаются столбом, из них — смех."""
    parts = [(cover(rng, 120), t, a) for t, a in ((0.05, 0.6), (0.28, 0.8), (0.6, 1.2))]
    parts += [(pages(1.5, rng, 30), 0.62, 0.8), (whoosh(1.1, rng, 240, 1300, 0.9), 0.65, 0.4), (drone(2.6, rng, (38, 45, 50, 53), 5), 0.3, 0.45),
              (giggle(rng, 215, 7, 0.15, 0.96), 1.75, 1.0)]
    return finish(mix(*parts), 0.9, 0.45, room=2.4)


@sfx("entity.mad_mage.laugh", 2)
def s_mage_laugh(rng):
    n = int(rng.integers(6, 9))
    return finish(mix((giggle(rng, rng.uniform(205, 235), n, 0.14, 0.955), 0, 1.0), (drone(1.6, rng, (45, 52), 3), 0, 0.2)), 0.8, 0.45, room=2.2)


@sfx("entity.mad_mage.pages", 2)
def s_mage_pages(rng):
    """Листы срываются с книги веером."""
    return finish(mix((whoosh(0.5, rng, 500, 1700, 0.9), 0, 0.6), (pages(0.5, rng, 40), 0.03, 0.9), (whoosh(0.35, rng, 1500, 700, 0.7), 0.2, 0.35)), 0.72, 0.25, room=1.4)


@sfx("entity.mad_mage.page_hit", 3)
def s_mage_page_hit(rng):
    """Лист режет: сухой чиркающий удар."""
    n = int(0.14 * SR)
    cut = normalize(band(noise(n, rng), 900, 4200), 1) * curve(n, [(0, 0), (0.05, 1), (0.3, 0.35), (1, 0)])
    return finish(mix((cut, 0, 0.7), (thud(0.14, 190, 90), 0, 0.7)), 0.55, 0.15)


@sfx("entity.mad_mage.thread")
def s_mage_thread(rng):
    """Нить кражи натягивается: струна ползёт вверх, под ней чужой шёпот."""
    d = 2.1
    t = tl(d)
    f = np.interp(t, [0, d], [midi(50), midi(62)])
    ph = 2 * np.pi * np.cumsum(f) / SR
    string = sum(np.sin(ph * h) / h ** 1.4 for h in range(1, 7)) * (0.72 + 0.28 * np.sin(2 * np.pi * np.interp(t, [0, d], [5, 13]) * t))
    string = normalize(string, 1) * curve(len(t), [(0, 0), (0.15, 0.6), (0.92, 1), (1, 0)])
    hush = breath_noise(d, rng, 600, 2800, [(0, 0), (0.3, 0.6), (0.9, 1), (1, 0)]) * (0.5 + 0.5 * np.abs(lowpass(noise(len(t), rng), 9) * 9).clip(0, 1))
    return finish(mix((string, 0, 0.6), (hush, 0, 0.3)), 0.62, 0.35, room=1.6)


@sfx("entity.mad_mage.stolen")
def s_mage_stolen(rng):
    """Печать вырвана: щелчок сургуча, три ноты вниз, смешок."""
    parts = [(thud(0.2, 210, 90), 0, 0.9), (shatter(0.4, rng, 7, 500, 1800), 0, 0.6)]
    parts += [(fm_bell(midi(m), 0.9, 1.8, 1.41, 0.4), 0.06 + 0.13 * i, 0.4) for i, m in enumerate((69, 65, 62))]
    parts.append((giggle(rng, 230, 4, 0.13), 0.45, 0.8))
    return finish(mix(*parts), 0.8, 0.4, room=1.8)


@sfx("entity.mad_mage.returned")
def s_mage_returned(rng):
    """Печать вернулась: те же три ноты вверх, тёплый щипок."""
    parts = [(pluck(midi(m), 1.1, rng, 0.8, 0.5), 0.1 * i, 0.55) for i, m in enumerate((62, 65, 69, 74))]
    return finish(mix(*parts, (whoosh(0.5, rng, 400, 1200, 0.8), 0, 0.25)), 0.66, 0.35, room=1.4)


@sfx("entity.mad_mage.cast", 2)
def s_mage_cast(rng):
    """Чужое заклинание: короткий выкрик и гул посоха."""
    f = rng.uniform(150, 172)
    word = mage_voice(0.42, rng, [(0, f), (0.35, f * 1.5), (1, f * 1.1)], [(0, "o"), (0.4, "a"), (1, "u")], env=[(0, 0), (0.1, 1), (0.7, 0.8), (1, 0)], growl=0.35)
    return finish(mix((word, 0, 0.8), (drone(0.9, rng, (50, 57), 5, ((0, 0), (0.25, 1), (1, 0))), 0, 0.5), (fm_bell(midi(62), 0.9, 1.6, 1.41, 0.4), 0.3, 0.3)), 0.78, 0.35, room=1.8)


@sfx("entity.mad_mage.blink", 2)
def s_mage_blink(rng):
    """Скрывается в вихре листов и выныривает в другом месте."""
    return finish(mix((whoosh(0.4, rng, 1700, 320, 0.9), 0, 0.7), (pages(0.4, rng, 36), 0, 0.6), (thud(0.25, 120, 55), 0.3, 0.6), (whoosh(0.3, rng, 380, 1200, 0.9), 0.36, 0.45)), 0.68, 0.3, room=1.4)


@sfx("entity.mad_mage.rune", 2)
def s_mage_rune(rng):
    """Руна проступает на полу: мел по камню и низкая нота."""
    n = int(0.4 * SR)
    chalk = normalize(band(noise(n, rng), 700, 2600), 1) * (0.5 + 0.5 * np.abs(np.sin(2 * np.pi * 9 * np.arange(n) / SR))) * curve(n, [(0, 0), (0.1, 1), (0.8, 0.7), (1, 0)])
    return finish(mix((chalk, 0, 0.35), (fm_bell(midi(50), 1.0, 1.4, 1.41, 0.5), 0.12, 0.5)), 0.5, 0.35, room=1.4)


@sfx("entity.mad_mage.rune_burst", 2)
def s_mage_rune_burst(rng):
    return finish(mix((thud(0.6, 140, 40), 0, 1.0), (fire(0.6, rng, 0.8, 8) * curve(int(0.6 * SR), [(0, 1), (0.3, 0.6), (1, 0)]), 0, 0.5), (fm_bell(midi(45), 0.9, 2.2, 1.41, 0.35), 0, 0.4)), 0.86, 0.3, room=1.6)


@sfx("entity.mad_mage.doubles")
def s_mage_doubles(rng):
    """Маг расслаивается: один смех, потом три вразнобой; под ними стеклянный гул."""
    parts = [(whoosh(0.9, rng, 300, 1400, 0.9), 0, 0.5), (drone(2.2, rng, (45, 51, 57), 4), 0, 0.35)]
    parts += [(giggle(rng, b, 5, 0.14, 0.96), at, a) for b, at, a in ((220, 0.35, 0.9), (247, 0.6, 0.6), (196, 0.8, 0.6))]
    parts += [(glass(midi(m), 1.2, rng, 0.5), 0.2 + 0.1 * i, 0.16) for i, m in enumerate((74, 77, 81))]
    return finish(mix(*parts), 0.8, 0.45, room=2.2)


@sfx("entity.mad_mage.shatter", 2)
def s_mage_shatter(rng):
    """Двойник рассыпается бумагой и стеклом."""
    return finish(mix((shatter(0.9, rng, 18, 450, 2000), 0, 0.8), (pages(0.7, rng, 26), 0.05, 0.6), (thud(0.3, 170, 70), 0, 0.6)), 0.74, 0.35, room=1.6)


@sfx("entity.mad_mage.round")
def s_mage_round(rng):
    """Хоровод: удар в пол, орган берёт аккорд, маг тянет «а-а»."""
    d = 2.6
    sing = mage_voice(1.7, rng, [(0, midi(50)), (0.2, midi(57)), (0.8, midi(57)), (1, midi(53))], [(0, "o"), (0.3, "a"), (1, "a")], env=[(0, 0), (0.12, 1), (0.8, 0.9), (1, 0)])
    return finish(mix((thud(0.8, 100, 34), 0, 1.0), (drone(d, rng, (38, 45, 50, 53, 57), 6), 0.05, 0.7), (sing, 0.3, 0.6)), 0.9, 0.45, room=2.6)


@sfx("entity.mad_mage.note")
def s_mage_note(rng):
    """Сектор показан: колокольная нота; высоту задаёт бой — у каждого сектора своя."""
    return finish(mix((fm_bell(midi(69), 1.3, 1.5, 2.0, 0.55), 0, 0.8), (pluck(midi(57), 1.0, rng, 0.7, 0.5), 0, 0.5)), 0.7, 0.35, room=1.8)


@sfx("entity.mad_mage.round_burst")
def s_mage_round_burst(rng):
    """Удар Хоровода: пол вспыхивает везде, кроме одного сектора."""
    boom = fire(1.0, rng, 0.9, 10)
    return finish(mix((thud(0.9, 120, 32), 0, 1.0), (boom * curve(len(boom), [(0, 1), (0.25, 0.6), (1, 0)]), 0, 0.5), (drone(1.3, rng, (38, 44, 50), 6, ((0, 0), (0.03, 1), (1, 0))), 0, 0.5)), 0.92, 0.4, room=2.2)


@sfx("entity.mad_mage.stagger")
def s_mage_stagger(rng):
    """Нить оборвалась: струна лопается, маг охает и роняет листы."""
    snap = pluck(midi(50), 0.8, rng, 1.0, 0.25, 0.004)
    groan = mage_voice(0.9, rng, [(0, 240), (0.25, 190), (1, 110)], [(0, "a"), (0.5, "o"), (1, "u")], env=[(0, 0), (0.08, 1), (0.6, 0.6), (1, 0)], breath=0.4)
    return finish(mix((snap, 0, 0.9), (thud(0.25, 180, 80), 0, 0.6), (groan, 0.1, 0.85), (pages(0.9, rng, 18), 0.3, 0.5)), 0.8, 0.35, room=1.6)


@sfx("block.mad_lectern.whisper", 3)
def s_lectern_whisper(rng):
    """Книга шепчет: слоги без голоса."""
    parts, at = [], 0.0
    for _ in range(int(rng.integers(4, 7))):
        d = rng.uniform(0.1, 0.22)
        lo = rng.uniform(500, 1100)
        parts.append((breath_noise(d, rng, lo, lo * 2.6, [(0, 0), (0.3, 1), (1, 0)]), at, rng.uniform(0.5, 1.0)))
        at += d * rng.uniform(0.7, 1.2)
    return finish(mix(*parts, (pages(0.5, rng, 9), at * 0.4, 0.3)), 0.35, 0.45, room=1.8)


@sfx("block.mad_lectern.bind")
def s_lectern_bind(rng):
    """Книга легла на пюпитр: перо скребёт, обложка хлопает, гул."""
    n = int(0.6 * SR)
    quill = normalize(band(noise(n, rng), 900, 3000), 1) * np.abs(np.sin(2 * np.pi * 7 * np.arange(n) / SR)) * curve(n, [(0, 0), (0.1, 1), (0.9, 0.8), (1, 0)])
    return finish(mix((quill, 0, 0.35), (cover(rng, 130), 0.62, 1.0), (drone(1.4, rng, (38, 45), 4, ((0, 0), (0.1, 1), (1, 0))), 0.65, 0.45)), 0.72, 0.35, room=1.6)


@sfx("item.madman_grimoire.read", 2)
def s_grimoire_read(rng):
    """Книга читает сама себя: ремень щёлкает, листы бегут, чужой смешок."""
    return finish(mix((cover(rng, 170), 0, 0.6), (pages(0.55, rng, 34), 0.05, 0.8), (giggle(rng, rng.uniform(220, 250), 2, 0.13), 0.45, 0.4)), 0.62, 0.3, room=1.4)


# ---------- Королева Улья (п. 4.125): гул крыльев, «пение» матки (протяжная нота и короткие вслед) и властный голос ----------

def queen_voice(dur, rng, f0, vowels, env=None, breath=0.2, growl=0.25, buzz=0.35):
    """Женский голос, сквозь который дрожат крылья."""
    v = voice(dur, rng, f0, vowels, size=0.95, oq=0.55, jitter=0.012, shimmer=0.07, sub=0.15, growl=growl, breath=breath, vib=(6.0, 0.014), env=env, nasal=0.5)
    n = len(v)
    am = 1 - buzz * (0.5 + 0.5 * np.sin(2 * np.pi * 47 * np.arange(n) / SR))  # п. 4.129: дрожь плавная, без щелчков
    return normalize(lowpass(v * am, 6500), 1)


def piping(rng, notes, base):
    """Пение матки: ноты в нос, у каждой короткий подъезд."""
    parts, t = [], 0.0
    for d in notes:
        f = midi(base) * rng.uniform(0.99, 1.01)
        parts.append((queen_voice(d, rng, [(0, f * 0.88), (0.18, f), (1, f * 0.985)], [(0, "u"), (0.3, "e"), (1, "u")], env=[(0, 0), (0.15, 1), (0.8, 0.8), (1, 0)], growl=0.1), t, 0.8))
        t += d * 1.18
    return mix(*parts)


@sfx("entity.hive_queen.ambient", 4)
def s_queen_ambient(rng):
    d = 2.6
    hum = wing_buzz(d, rng, [(0, 118), (0.5, rng.uniform(124, 134)), (1, 120)], [(0, 0), (0.2, 1), (0.8, 0.9), (1, 0)], rough=0.2)
    return finish(mix((hum, 0, 0.32), (piping(rng, (0.75, 0.26, 0.24, 0.22), int(rng.choice((67, 69, 70)))), 0.3, 0.7)), 0.5, 0.45, room=2.0)


@sfx("entity.hive_queen.hurt", 3)
def s_queen_hurt(rng):
    d = 0.5
    cry = queen_voice(d, rng, [(0, 480), (0.2, rng.uniform(620, 700)), (1, 330)], [(0, "e"), (0.4, "a"), (1, "o")], env=[(0, 0), (0.05, 1), (0.5, 0.5), (1, 0)], breath=0.5)
    return finish(mix((cry, 0, 0.9), (chitin(rng.uniform(900, 1300), rng, 0.14), 0, 0.7), (wing_buzz(0.4, rng, [(0, 240), (1, 150)], [(0, 1), (1, 0)]), 0.02, 0.4)), 0.75, 0.3, room=1.4)


@sfx("entity.hive_queen.death")
def s_queen_death(rng):
    """Крик, крылья сбиваются и глохнут, падение, последняя нота пения."""
    cry = queen_voice(1.6, rng, [(0, 520), (0.12, 760), (0.5, 560), (1, 220)], [(0, "a"), (0.3, "e"), (1, "o")], env=[(0, 0), (0.05, 1), (0.6, 0.7), (1, 0)], breath=0.4, growl=0.5)
    wings = wing_buzz(1.5, rng, [(0, 200), (0.4, 150), (1, 48)], [(0, 0.6), (0.6, 0.9), (1, 0)], rough=0.8)
    last = piping(rng, (1.0,), 60)
    return finish(mix((cry, 0, 0.9), (wings, 0.05, 0.5), (thud(0.7, 110, 38), 1.4, 1.0), (squelch(0.8, rng, 180, 1100, 0.9), 1.42, 0.5), (last, 2.2, 0.4)), 0.92, 0.45, room=2.2)


@sfx("entity.hive_queen.arise")
def s_queen_arise(rng):
    """Куколка бьётся под крышечкой, воск лопается, мёд стекает, крылья расправляются и набирают тон."""
    parts = [(thud(0.25, 130, 70), t, 0.7) for t in (0.1, 0.35, 0.62)] + [(chitin(700, rng, 0.12), t + 0.02, 0.4) for t in (0.1, 0.35, 0.62)]
    parts += [(shatter(0.8, rng, 16, 500, 2600), 0.9, 0.7), (splash(0.9, rng, 250, 2600, 10), 0.92, 0.7), (bubbles(1.2, rng, 16, 160, 520, (0.05, 0.12)), 1.1, 0.4)]
    parts.append((wing_buzz(1.9, rng, [(0, 40), (0.4, 96), (1, 142)], [(0, 0), (0.3, 0.8), (0.8, 1), (1, 0)], rough=0.4), 1.6, 0.6))
    return finish(mix(*parts), 0.9, 0.45, room=2.2)


@sfx("entity.hive_queen.roar", 2)
def s_queen_roar(rng):
    """Боевой клич: голос в кварту, весь улей гудит в ответ."""
    d = 2.0
    env = [(0, 0), (0.1, 1), (0.7, 0.85), (1, 0)]
    a = queen_voice(d, rng, [(0, 300), (0.12, 520), (0.6, 494), (1, 330)], [(0, "o"), (0.15, "a"), (0.7, "a"), (1, "o")], env=env, growl=0.6, breath=0.4)
    b = queen_voice(d, rng, [(0, 220), (0.12, 392), (0.6, 370), (1, 247)], [(0, "o"), (0.15, "a"), (1, "o")], env=env, growl=0.5)
    hive = mix(*((wing_buzz(d, rng, [(0, f * 0.8), (0.3, f), (1, f * 0.9)], [(0, 0), (0.35, 1), (0.8, 0.8), (1, 0)], 0.5), 0, 0.3) for f in (98, 131, 196)))
    return finish(mix((a, 0, 0.9), (b, 0.03, 0.6), (hive, 0.1, 0.8)), 0.94, 0.45, room=2.4)


@sfx("entity.hive_queen.wings", 2)
def s_queen_wings(rng):
    return finish(wing_buzz(1.2, rng, [(0, 70), (0.4, 140), (1, 128)], [(0, 0), (0.35, 1), (1, 0)], 0.3), 0.65, 0.3, room=1.4)


@sfx("entity.hive_queen.sting", 2)
def s_queen_sting(rng):
    """Выпад жалом: рывок крыльев и свист."""
    return finish(mix((wing_buzz(0.5, rng, [(0, 150), (0.5, 300), (1, 190)], [(0, 0), (0.4, 1), (1, 0)]), 0, 0.6), (whoosh(0.35, rng, 500, 4500), 0.16, 0.8), (metal(2100, 0.3, rng, 0.1), 0.3, 0.2)), 0.75, 0.2)


@sfx("entity.hive_queen.sting_hit", 3)
def s_queen_sting_hit(rng):
    return finish(mix((chitin(rng.uniform(1700, 2300), rng, 0.1), 0, 0.9), (thud(0.12, 260, 120), 0, 0.5), (metal(rng.uniform(2400, 3000), 0.25, rng, 0.07), 0, 0.3)), 0.6, 0.15)


@sfx("entity.hive_queen.shoot", 3)
def s_queen_shoot(rng):
    """Веер жал: короткий плевок воздуха и несколько свистов."""
    parts = [(breath_noise(0.14, rng, 500, 3800, [(0, 0), (0.1, 1), (1, 0)]), 0, 0.8), (thud(0.14, 210, 90), 0, 0.6)]
    parts += [(whoosh(0.3, rng, 1500 + 300 * i, 6000), 0.03 * i, 0.4) for i in range(3)]
    return finish(mix(*parts), 0.7, 0.2)


@sfx("entity.hive_queen.spit", 2)
def s_queen_spit(rng):
    return finish(mix((queen_voice(0.4, rng, [(0, 260), (0.6, 340), (1, 220)], [(0, "u"), (1, "o")], env=[(0, 0), (0.5, 1), (1, 0)], growl=0.6), 0, 0.6),
                      (squelch(0.5, rng, 220, 1500, 1.0), 0.22, 0.8), (bubbles(0.4, rng, 6, 200, 500), 0.28, 0.4)), 0.72, 0.25)


@sfx("entity.hive_queen.dive", 2)
def s_queen_dive(rng):
    """Взлёт: крылья воют всё выше, потом свист падения."""
    up = wing_buzz(1.5, rng, [(0, 120), (0.6, 260), (1, 330)], [(0, 0), (0.3, 0.8), (0.95, 1), (1, 0)], 0.3)
    return finish(mix((up, 0, 0.7), (whoosh(0.5, rng, 4500, 400), 1.4, 0.9)), 0.85, 0.35, room=1.8)


@sfx("entity.hive_queen.mark")
def s_queen_mark(rng):
    return finish(mix(*((pluck(midi(m), 0.4, rng, 0.9, 0.2), t, 0.6) for m, t in ((79, 0), (79, 0.13), (83, 0.26)))), 0.6, 0.3)


@sfx("entity.hive_queen.call", 2)
def s_queen_call(rng):
    """Зов роя: пение матки в полный голос, издали отвечают стражи."""
    song = piping(rng, (0.7, 0.24, 0.24, 0.24, 0.24), 74)
    swarm = mix(*((wing_buzz(1.4, rng, [(0, f), (1, f * 1.25)], [(0, 0), (0.6, 1), (1, 0)], 0.5), 0.05 * i, 0.3) for i, f in enumerate((190, 228, 252, 285))))
    return finish(mix((song, 0, 0.9), (swarm, 0.6, 0.8)), 0.85, 0.5, room=2.2)


@sfx("entity.hive_queen.gale")
def s_queen_gale(rng):
    """Вихрь: крылья гонят воздух почти три секунды."""
    d = 3.2
    wind = normalize(band(noise(int(d * SR), rng), 150, 1800), 1) * curve(int(d * SR), [(0, 0), (0.2, 1), (0.85, 0.9), (1, 0)])
    gust = wind * (0.65 + 0.35 * np.sin(2 * np.pi * 4.2 * np.arange(len(wind)) / SR))
    return finish(mix((gust, 0, 0.9), (wing_buzz(d, rng, [(0, 100), (0.25, 215), (0.85, 205), (1, 110)], [(0, 0), (0.2, 1), (0.85, 1), (1, 0)], 0.25), 0, 0.6)), 0.88, 0.35, room=1.8)


@sfx("entity.hive_queen.comb")
def s_queen_comb(rng):
    """Танец сот: мёд в ячейках поднимается — гамма вверх поверх бурлящего гула."""
    notes = (62, 65, 69, 72, 74, 77, 81, 84)
    parts = [(pluck(midi(m), 0.7, rng, 0.85, 0.35), 0.1 + 0.22 * i, 0.4 + 0.04 * i) for i, m in enumerate(notes)]
    rise = bubbles(2.0, rng, 34, 140, 620, (0.04, 0.12))
    parts += [(rise * curve(len(rise), [(0, 0.1), (1, 1)]), 0, 0.5),
              (wing_buzz(2.0, rng, [(0, 90), (1, 180)], [(0, 0), (0.9, 1), (1, 0)], 0.5), 0, 0.35)]
    return finish(mix(*parts), 0.75, 0.4, room=1.8)


@sfx("entity.hive_queen.burst", 2)
def s_queen_burst(rng):
    """Ячейки выстреливают: хлопок, осколки воска, брызги мёда."""
    return finish(mix((thud(0.6, 150, 42), 0, 1.0), (splash(0.8, rng, 250, 3200, 12), 0, 0.7), (shatter(0.8, rng, 14, 500, 2200), 0.02, 0.6)), 0.92, 0.35, room=1.8)


@sfx("entity.hive_queen.storm")
def s_queen_storm(rng):
    """Буря роя: сотни крыльев заходят по кругу, гул плотнеет."""
    d = 4.0
    parts = []
    for i in range(7):
        f = rng.uniform(150, 290)
        ph = rng.random() * 6
        b = wing_buzz(d, rng, [(0, f * 0.8), (0.5, f), (1, f * 1.15)], [(0, 0), (0.25, 0.7), (0.9, 1), (1, 0)], 0.6)
        parts.append((b * (0.55 + 0.45 * np.sin(2 * np.pi * (0.7 + 0.12 * i) * np.arange(len(b)) / SR + ph)), 0, 0.3))
    parts.append((queen_voice(1.4, rng, [(0, 330), (0.2, 587), (1, 440)], [(0, "o"), (0.2, "a"), (1, "o")], env=[(0, 0), (0.1, 1), (1, 0)], growl=0.5), 0, 0.5))
    return finish(mix(*parts), 0.88, 0.4, room=2.0)


@sfx("entity.hive_queen.wax")
def s_queen_wax(rng):
    """Воск наплывает и застывает щитами."""
    parts = [(squelch(1.0, rng, 160, 1000, 0.9), 0, 0.6)] + [(chitin(rng.uniform(500, 900), rng, 0.14), 0.5 + 0.1 * i, 0.5) for i in range(6)]
    parts.append((fm_bell(midi(67), 1.2, 1.6, 1.41, 0.5), 1.05, 0.3))
    return finish(mix(*parts), 0.75, 0.35, room=1.4)


@sfx("entity.hive_queen.melt", 2)
def s_queen_melt(rng):
    """Покров шипит и течёт в дыму."""
    return finish(mix((hiss_noise(0.9, rng), 0, 0.4), (bubbles(0.9, rng, 14, 140, 480, (0.05, 0.12)), 0, 0.7), (squelch(0.6, rng, 160, 900, 0.8), 0.3, 0.4)), 0.6, 0.25)


@sfx("entity.hive_queen.crack")
def s_queen_crack(rng):
    """Покров лопнул: звонкий хруст, осколки сыплются, Королева вскрикивает."""
    cry = queen_voice(0.9, rng, [(0, 420), (0.15, 740), (1, 300)], [(0, "a"), (1, "o")], env=[(0, 0), (0.06, 1), (1, 0)], breath=0.5)
    return finish(mix((shatter(1.2, rng, 30, 600, 3600), 0, 1.0), (thud(0.4, 180, 60), 0, 0.8), (chitin(600, rng, 0.2), 0, 0.7), (cry, 0.12, 0.6)), 0.92, 0.4, room=1.8)


@sfx("entity.hive_guard.ambient", 3)
def s_guard_ambient(rng):
    f = rng.uniform(205, 240)
    return finish(wing_buzz(1.3, rng, [(0, f * 0.92), (0.3, f), (0.7, f * 1.08), (1, f * 0.95)], [(0, 0), (0.15, 1), (0.8, 0.8), (1, 0)], 0.35), 0.42, 0.15)


@sfx("entity.hive_guard.hurt", 3)
def s_guard_hurt(rng):
    return finish(mix((chitin(rng.uniform(1300, 1900), rng, 0.09), 0, 0.8), (wing_buzz(0.28, rng, [(0, 340), (1, 210)], [(0, 1), (1, 0)], 0.6), 0, 0.7)), 0.6, 0.12)


@sfx("entity.hive_guard.death")
def s_guard_death(rng):
    return finish(mix((wing_buzz(0.9, rng, [(0, 260), (0.4, 170), (1, 60)], [(0, 1), (0.6, 0.7), (1, 0)], 0.9), 0, 0.8), (chitin(900, rng, 0.12), 0.75, 0.6), (thud(0.2, 170, 80), 0.78, 0.6)), 0.62, 0.2)


@sfx("entity.hive_guard.sting", 2)
def s_guard_sting(rng):
    return finish(mix((wing_buzz(0.4, rng, [(0, 230), (0.6, 420), (1, 300)], [(0, 0), (0.5, 1), (1, 0)], 0.3), 0, 0.8), (whoosh(0.2, rng, 1200, 5000), 0.16, 0.5)), 0.6, 0.12)


@sfx("entity.hive_guard.doze", 2)
def s_guard_doze(rng):
    """Засыпает в дыму: жужжание сползает вниз и глохнет."""
    return finish(mix((wing_buzz(1.1, rng, [(0, 215), (0.5, 140), (1, 46)], [(0, 0.8), (0.6, 0.7), (1, 0)], 0.5), 0, 0.8), (thud(0.15, 180, 90), 1.0, 0.4)), 0.5, 0.15)


@sfx("block.royal_cell.hum", 3)
def s_cell_hum(rng):
    """Сон под воском: далёкое пение матки и медленный гул."""
    return finish(mix((wing_buzz(2.2, rng, [(0, 70), (0.5, 76), (1, 70)], [(0, 0), (0.4, 1), (1, 0)], 0.15), 0, 0.5), (lowpass(piping(rng, (0.9, 0.3), 57), 900), 0.5, 0.5)), 0.42, 0.5, room=2.2)


@sfx("block.royal_cell.seal")
def s_cell_seal(rng):
    return finish(mix((squelch(0.9, rng, 180, 1200, 0.8), 0, 0.7), (fm_bell(midi(69), 1.4, 1.5, 1.41, 0.6), 0.5, 0.4), (fm_bell(midi(74), 1.4, 1.5, 1.41, 0.6), 0.68, 0.35)), 0.7, 0.4, room=1.6)


@sfx("block.hive_censer.light", 2)
def s_censer_light(rng):
    """Угли раздули: выдох, вспышка, дым повалил."""
    return finish(mix((breath_noise(0.5, rng, 400, 3000, [(0, 0), (0.5, 1), (1, 0)]), 0, 0.5), (fire(1.0, rng, 0.8, 16), 0.35, 0.8), (whoosh(1.0, rng, 300, 1500), 0.4, 0.5)), 0.7, 0.25)


@sfx("block.hive_censer.smoke", 2)
def s_censer_smoke(rng):
    return finish(mix((breath_noise(1.4, rng, 250, 1600, [(0, 0), (0.3, 1), (1, 0)]), 0, 0.7), (crackle(1.3, rng, 10, 900, 5000, 1.0), 0, 0.4)), 0.42, 0.2)


@sfx("item.swarm_scepter.call", 2)
def s_scepter_call(rng):
    """Короткое пение матки — и три пчелы сорвались с места."""
    bees = mix(*((wing_buzz(0.8, rng, [(0, f * 0.7), (0.4, f), (1, f * 1.1)], [(0, 0), (0.3, 1), (1, 0)], 0.4), 0.06 * i, 0.4) for i, f in enumerate((220, 262, 305))))
    return finish(mix((piping(rng, (0.3, 0.14, 0.14), 74), 0, 0.7), (bees, 0.35, 0.8)), 0.72, 0.3)


# ---------- зелья (п. 4.126): стекло, настой в Тигле и голос каждой колбы ----------

@sfx("item.flask.throw", 2)
def s_flask_throw(rng):
    """Колба в полёте: мягкий вжух, внутри булькает настой."""
    return finish(mix((whoosh(0.36, rng, 420, 1700), 0, 0.8), (bubbles(0.35, rng, 5, 380, 800), 0.04, 0.45)), 0.45, 0.1)


@sfx("item.flask.shatter", 3)
def s_flask_shatter(rng):
    """Колба разбилась: глухой хлопок, хруст стекла, плеск."""
    return finish(mix((thud(0.14, 260, 110), 0, 0.7), (shatter(0.5, rng, 12, 1200, 3600), 0, 0.6), (splash(0.5, rng, 280, 2000, 8), 0.02, 0.7)), 0.7, 0.18)


@sfx("item.flask.stoneskin")
def s_flask_stoneskin(rng):
    """Камень нарастает: скрежет и глухой стук."""
    return finish(mix((gate_grind(0.9, rng), 0, 0.9), (thud(0.4, 120, 48), 0.55, 1.0), (crackle(0.6, rng, 14, 600, 2600, 0.6), 0.3, 0.4)), 0.8, 0.25)


@sfx("item.flask.phoenix")
def s_flask_phoenix(rng):
    return finish(mix((thud(0.4, 150, 45), 0, 0.9), (fire(1.3, rng, 1.0, 26), 0.02, 1.0), (whoosh(0.8, rng, 200, 1500), 0, 0.8)), 0.85, 0.3)


@sfx("item.flask.stormblood")
def s_flask_stormblood(rng):
    zap = mix(*((crackle(0.22, rng, 26, 1800, 9000, 0.2), 0.13 * i, 1.0 - 0.13 * i) for i in range(5)))
    return finish(mix((thud(0.3, 240, 60), 0, 0.8), (zap, 0, 0.9), (sweep_noise(0.7, 6000, 900, rng, 0.8), 0, 0.35)), 0.82, 0.3)


@sfx("item.flask.ether_tide")
def s_flask_ether_tide(rng):
    """Воронка: вода закручивается всё быстрее, сверху поют капли."""
    pull = mix((sweep_noise(2.2, 260, 1500, rng, 0.7), 0, 0.8), (tone_sweep(2.2, 90, 190), 0, 0.5))
    return finish(mix((pull * smooth_env(len(pull), SR // 4, SR), 0, 0.9), (bubbles(2.0, rng, 18, 400, 1500), 0.1, 0.5), (fm_bell(midi(76), 1.2, 1.4), 0.3, 0.2), (fm_bell(midi(83), 1.2, 1.4), 0.8, 0.18)), 0.75, 0.35)


@sfx("item.flask.truesight")
def s_flask_truesight(rng):
    return finish(mix((sweep_noise(0.5, 1500, 9000, rng, 0.8), 0, 0.4), (fm_bell(midi(84), 1.6, 2.0), 0.08, 0.5), (fm_bell(midi(91), 1.6, 1.6), 0.14, 0.4), (fm_bell(midi(96), 1.8, 1.2), 0.2, 0.3)), 0.7, 0.4)


@sfx("item.flask.honeyward")
def s_flask_honeyward(rng):
    return finish(mix((squelch(0.7, rng, 120, 900), 0, 1.0), (splash(0.6, rng, 250, 1600, 6), 0.03, 0.6), (bubbles(0.8, rng, 6, 180, 420, (0.08, 0.16)), 0.2, 0.6)), 0.75, 0.18)


@sfx("item.flask.bounce")
def s_flask_bounce(rng):
    return finish(mix((tone_sweep(0.35, 130, 520), 0, 0.7), (squelch(0.4, rng, 200, 1800), 0, 0.7), (whoosh(0.5, rng, 300, 2400), 0.05, 0.6)), 0.75, 0.2)


@sfx("item.flask.umbral")
def s_flask_umbral(rng):
    """Мрак садится: глухой выдох и гаснущие голоса."""
    return finish(mix((breath_noise(1.8, rng, 120, 900, [(0, 0), (0.12, 1), (1, 0)]), 0, 0.9), (chorus(1.8, rng, [38, 41, 45], [(0, "o"), (1, "u")], 1.2, env=[(0, 0), (0.2, 1), (1, 0)]), 0, 0.5)), 0.72, 0.45)


@sfx("item.elixir.drink", 2)
def s_elixir_drink(rng):
    """Настой подействовал: тёплый подъём из четырёх колокольчиков."""
    root = 67 + int(rng.integers(0, 3))
    return finish(mix(*((fm_bell(midi(root + k), 0.9, 1.3), 0.07 * i, 0.4) for i, k in enumerate((0, 4, 7, 12))), (bubbles(0.6, rng, 7, 500, 1500), 0, 0.4), (whoosh(0.7, rng, 400, 1800), 0.05, 0.3)), 0.6, 0.35)


@sfx("item.elixir.phoenix")
def s_elixir_phoenix(rng):
    """Феникс: вспышка, крик птицы и хор."""
    cry = voice(0.9, rng, [(0, 620), (0.25, 1250), (0.6, 1100), (1, 760)], [(0, "i"), (0.4, "a"), (1, "e")], size=0.6, breath=0.25, env=[(0, 0), (0.08, 1), (0.6, 0.8), (1, 0)])
    return finish(mix((thud(0.6, 140, 38), 0, 1.0), (fire(1.8, rng, 1.0, 30), 0, 0.9), (cry, 0.22, 0.4), (chorus(1.8, rng, [57, 61, 64, 69], [(0, "a"), (1, "o")], env=[(0, 0), (0.2, 1), (1, 0)]), 0.1, 0.6)), 0.88, 0.45)


@sfx("item.elixir.bounce", 3)
def s_elixir_bounce(rng):
    f = rng.uniform(0.92, 1.1)
    return finish(mix((tone_sweep(0.24, 150 * f, 380 * f), 0, 0.7), (squelch(0.25, rng, 260, 1700), 0, 0.6)), 0.6, 0.1)


@sfx("block.crucible.brew")
def s_crucible_brew(rng):
    """Раствор стал настоем: густое бульканье, пар и мягкий аккорд."""
    return finish(mix((bubbles(1.6, rng, 26, 220, 900, (0.05, 0.12)), 0, 0.9), (sweep_noise(1.4, 700, 3500, rng, 0.9), 0.1, 0.25), *((fm_bell(midi(k), 1.8, 1.2), 0.3 + 0.09 * i, 0.32) for i, k in enumerate((55, 62, 67, 71)))), 0.72, 0.35)


# ---------- События мира (п. 4.142): буря гудит стеклянным хором, звезда свистит вниз, красная луна дышит низким рогом ----------

def seamless(x, fade=1.5):
    """Кольцо без стыка: хвост длиной fade перетекает в начало."""
    f = int(fade * SR)
    n = len(x) - f
    out, k = x[:n].copy(), np.linspace(0, np.pi / 2, f)
    out[:f] = out[:f] * np.sin(k) + x[n:] * np.cos(k)
    return out


def far_thunder(dur, rng, f0=70):
    """Гром эфирной бури: сухой разрыв и рокот, который перекатывается несколько раз."""
    n = int(dur * SR)
    roll = normalize(lowpass(noise(n, rng), 150), 1) * (0.35 + 0.65 * np.clip(normalize(band(noise(n, rng), 0.8, 5), 1) + 0.4, 0, 1))
    return mix((thud(min(1.2, dur), f0 * 1.7, f0 * 0.5), 0, 0.9), (roll * curve(n, [(0, 0.5), (0.08, 1), (0.45, 0.55), (1, 0)]), 0, 0.9))


def war_horn(dur, rng, note, bend=0.04):
    """Рог: гармоники раскрываются к середине ноты, высота подъезжает снизу, в начале слышен выдох."""
    t = tl(dur)
    f = midi(note) * np.interp(t / dur, [0, 0.12, 0.85, 1], [1 - bend, 1, 1, 1 - bend * 1.4]) * (1 + 0.004 * np.sin(2 * np.pi * 4.6 * t))
    ph = 2 * np.pi * np.cumsum(f) / SR
    open_ = np.interp(t / dur, [0, 0.2, 0.6, 1], [0.35, 0.85, 1, 0.3])
    out = sum(np.sin(ph * h + rng.random() * 6) * open_ ** (h * 0.55) / h ** 1.15 for h in range(1, 13))
    out = normalize(lowpass(out, 1500), 1) * curve(len(t), [(0, 0), (0.09, 1), (0.8, 0.9), (1, 0)])
    air = breath_noise(dur, rng, 300, 1300, [(0, 0), (0.05, 1), (0.3, 0.25), (1, 0)])
    return mix((out, 0, 0.95), (air, 0, 0.16))


@sfx("event.ether_storm")
def s_storm_begin(rng):
    """Буря приходит: гром вдали, над ним раскрывается стеклянный аккорд."""
    d = 5.0
    parts = [(far_thunder(3.6, rng, 62), 0, 0.9), (drone(d, rng, (45, 52, 57, 64), 4, ((0, 0), (0.35, 1), (0.6, 0.8), (1, 0))), 0.3, 0.5), (whoosh(3.0, rng, 180, 900, 1.0), 0.2, 0.35)]
    parts += [(glass(midi(m), 2.6, rng, 1.2, 0.7), 1.0 + 0.28 * i, 0.14) for i, m in enumerate((69, 76, 72, 81))]
    return finish(mix(*parts), 0.85, 0.5, room=3.0)


@sfx("event.ether_storm.loop")
def s_storm_loop(rng):
    d = 13.5
    n = int(d * SR)
    wind = normalize(band(noise(n, rng), 110, 520), 1) * (0.45 + 0.55 * np.clip(normalize(lowpass(noise(n, rng), 0.35), 1) * 0.5 + 0.5, 0, 1))
    choir = drone(d, rng, (45, 52, 57), 3, ((0, 1), (1, 1))) * (0.7 + 0.3 * np.sin(2 * np.pi * 0.11 * np.arange(n) / SR))
    parts = [(wind, 0, 0.5), (choir, 0, 0.42)]
    parts += [(far_thunder(3.0, rng, 48), at, 0.3) for at in (2.4, 7.8)]
    return normalize(seamless(mix(*parts)[:n]), 0.6)


@sfx("event.ether_storm.bolt", 3)
def s_storm_bolt(rng):
    """Молния эфира: треск разрыва, удар и звон, который уходит вверх."""
    n = int(0.16 * SR)
    rip = normalize(band(noise(n, rng), 500, 2600), 1) * np.clip(normalize(band(noise(n, rng), 40, 160), 1) + 0.3, 0, 1) * curve(n, [(0, 0.4), (0.3, 1), (1, 0)])
    parts = [(rip, 0, 0.7), (thud(0.9, rng.uniform(150, 175), 34), 0.05, 1.1), (far_thunder(2.6, rng, rng.uniform(66, 80)), 0.08, 0.9)]
    parts += [(glass(midi(m), 1.2, rng, 0.5, 0.6), 0.1 + 0.07 * i, 0.16) for i, m in enumerate((69, 74, 81))]
    return finish(mix(*parts), 0.95, 0.45, room=2.6)


@sfx("event.starfall")
def s_starfall_begin(rng):
    """Звездопад: редкие колокольцы сыплются сверху вниз поверх мягкого аккорда."""
    parts = [(drone(4.6, rng, (50, 57, 62, 66), 3), 0, 0.4)]
    parts += [(fm_bell(midi(m), 1.8, 1.1, 2.0, 0.7), 0.25 + 0.27 * i + rng.uniform(0, 0.07), 0.3 - 0.018 * i) for i, m in enumerate((86, 83, 81, 78, 74, 76, 71, 69, 66))]
    return finish(mix(*parts), 0.7, 0.55, room=3.0)


@sfx("event.starfall.whistle", 2)
def s_starfall_whistle(rng):
    """Звезда летит два с половиной секунды: свист ползёт вниз, под ним нарастает рёв пламени."""
    d = 2.55
    t = tl(d)
    f = np.interp(t / d, [0, 0.5, 1], [1250, 900, 420]) * rng.uniform(0.95, 1.05) * (1 + 0.012 * np.sin(2 * np.pi * 7 * t))
    tone = np.sin(2 * np.pi * np.cumsum(f) / SR) * curve(len(t), [(0, 0), (0.3, 0.35), (0.9, 0.8), (1, 0.2)])
    roar = fire(d, rng, 1.0, 14) * curve(len(t), [(0, 0), (0.5, 0.25), (0.95, 1), (1, 0.4)])
    return finish(mix((tone, 0, 0.35), (roar, 0, 0.7), (whoosh(d, rng, 900, 260, 0.9, ((0, 0), (0.9, 1), (1, 0.3))), 0, 0.6)), 0.8, 0.3, room=1.8)


@sfx("event.starfall.impact", 2)
def s_starfall_impact(rng):
    """Удар: земля проседает, комья сыплются, остаётся звон."""
    boom = fire(1.3, rng, 1.0, 16)
    parts = [(thud(1.4, 120, 28), 0, 1.2), (boom * curve(len(boom), [(0, 1), (0.2, 0.6), (1, 0)]), 0, 0.6), (crackle(1.6, rng, 60, 500, 2200, 0.6), 0.12, 0.7), (shatter(1.0, rng, 14, 500, 1900), 0.1, 0.4)]
    parts += [(glass(midi(m), 2.2, rng, 1.0, 0.7), 0.2 + 0.06 * i, 0.16) for i, m in enumerate((62, 69, 74))]
    return finish(mix(*parts), 0.95, 0.45, room=2.6)


@sfx("event.crimson_night")
def s_crimson_begin(rng):
    """Красная луна восходит: далёкий рог, под ним малая секунда и удар сердца."""
    parts = [(war_horn(3.4, rng, 38), 0.3, 0.8), (war_horn(2.4, rng, 39), 1.6, 0.35), (drone(5.4, rng, (26, 33, 34), 5), 0, 0.6)]
    parts += [(thud(0.5, 85, 34), at, a) for at, a in ((0.0, 0.8), (0.28, 0.55), (2.6, 0.8), (2.88, 0.55), (4.2, 0.6), (4.48, 0.4))]
    return finish(mix(*parts), 0.9, 0.5, room=3.2)


@sfx("event.crimson_night.loop")
def s_crimson_loop(rng):
    """Ночь дышит: низкий гул, ветер и сердце раз в три секунды."""
    d = 13.5
    n = int(d * SR)
    wind = normalize(band(noise(n, rng), 80, 380), 1) * (0.4 + 0.6 * np.clip(normalize(lowpass(noise(n, rng), 0.3), 1) * 0.5 + 0.5, 0, 1))
    parts = [(wind, 0, 0.5), (drone(d, rng, (26, 33, 34), 4, ((0, 1), (1, 1))), 0, 0.5)]
    for k in range(4):
        parts += [(thud(0.5, 78, 32), 1.6 + 3.0 * k, 0.7), (thud(0.45, 70, 30), 1.9 + 3.0 * k, 0.45)]
    return normalize(seamless(mix(*parts)[:n]), 0.6)


@sfx("event.crimson_night.wave", 2)
def s_crimson_wave(rng):
    """Волна пошла: два рога в квинту и дробь по земле."""
    parts = [(war_horn(1.9, rng, 43), 0, 0.8), (war_horn(1.7, rng, 50), 0.22, 0.5)]
    parts += [(thud(0.4, rng.uniform(95, 120), 40), 0.12 * i + rng.uniform(0, 0.03), 0.35 + 0.05 * i) for i in range(10)]
    return finish(mix(*parts), 0.9, 0.4, room=2.4)


@sfx("event.crimson_night.wave_done")
def s_crimson_wave_done(rng):
    """Волна отбита: рог отступает вниз, сверху чистый колокол."""
    return finish(mix((war_horn(1.4, rng, 45, 0.12), 0, 0.5), (fm_bell(midi(62), 2.0, 1.2, 2.0, 0.8), 0.25, 0.55), (fm_bell(midi(69), 2.0, 1.1, 2.0, 0.8), 0.5, 0.45)), 0.75, 0.45, room=2.4)


@sfx("event.crimson_night.drain", 3)
def s_crimson_drain(rng):
    """Из сердца тянут силу: стеклянный стон и глоток."""
    d = 0.8
    t = tl(d)
    f = midi(rng.uniform(66, 69)) * np.interp(t / d, [0, 1], [1, 0.8])
    moan = np.sin(2 * np.pi * np.cumsum(f) / SR) * (0.6 + 0.4 * np.sin(2 * np.pi * 9 * t)) * curve(len(t), [(0, 0), (0.1, 1), (0.6, 0.6), (1, 0)])
    return finish(mix((moan, 0, 0.45), (thud(0.4, 110, 45), 0, 0.8), (whoosh(0.6, rng, 700, 240, 0.9), 0.05, 0.45)), 0.7, 0.35, room=1.6)


@sfx("event.crimson_night.lost")
def s_crimson_lost(rng):
    """Сердце погасло: стекло трескается, аккорд сползает вниз и гаснет."""
    d = 3.0
    t = tl(d)
    slide = np.zeros_like(t)
    for m in (57, 60, 64):
        f = midi(m) * np.interp(t / d, [0, 0.15, 1], [1, 1, 0.5])
        slide += np.sin(2 * np.pi * np.cumsum(f) / SR + rng.random() * 6)
    slide = normalize(slide, 1) * curve(len(t), [(0, 0), (0.04, 1), (0.6, 0.5), (1, 0)])
    return finish(mix((shatter(1.2, rng, 22, 420, 1800), 0, 0.8), (slide, 0.1, 0.5), (thud(1.2, 100, 28), 0, 1.0), (war_horn(2.0, rng, 38), 0.9, 0.35)), 0.88, 0.5, room=3.0)


@sfx("event.crimson_night.won")
def s_crimson_won(rng):
    """Башня выстояла: мажорный перебор колоколов, под ним тёплый рог."""
    parts = [(war_horn(2.6, rng, 50, 0.02), 0, 0.5), (drone(3.6, rng, (38, 45, 50, 54), 4), 0, 0.4)]
    parts += [(fm_bell(midi(m), 2.4, 1.2, 2.0, 0.9), 0.14 * i, 0.4) for i, m in enumerate((62, 66, 69, 74, 78))]
    return finish(mix(*parts), 0.85, 0.5, room=2.8)


@sfx("block.fallen_star.cool")
def s_star_cool(rng):
    """Звезда остыла: шипит и потрескивает, как окалина."""
    n = int(1.3 * SR)
    hiss = normalize(band(noise(n, rng), 700, 2400), 1) * curve(n, [(0, 0), (0.08, 1), (0.4, 0.4), (1, 0)])
    return finish(mix((hiss, 0, 0.35), (crackle(1.2, rng, 16, 700, 2600, 0.7), 0, 0.6), (glass(midi(64), 1.4, rng, 0.6, 0.6), 0.1, 0.2)), 0.5, 0.25, room=1.2)


@sfx("item.storm_bottle.fill")
def s_bottle_fill(rng):
    """Бурю затянуло в бутылку: вихрь сужается вверх, хлопает пробка, внутри ворчит гром."""
    return finish(mix((whoosh(0.8, rng, 260, 1300, 0.8), 0, 0.7), (glass(midi(76), 1.0, rng, 0.4, 0.7), 0.1, 0.2), (thud(0.12, 420, 190), 0.78, 0.8), (far_thunder(1.2, rng, 90) * 0.6, 0.85, 0.4)), 0.7, 0.25, room=1.2)


@sfx("item.storm_bottle.open")
def s_bottle_open(rng):
    """Пробка вылетает, буря вырывается: порыв и разряды."""
    parts = [(thud(0.14, 460, 160), 0, 0.9), (whoosh(1.1, rng, 1200, 280, 0.9, ((0, 0), (0.12, 1), (1, 0))), 0.04, 0.8), (far_thunder(2.0, rng, 80), 0.08, 0.8)]
    for at in (0.12, 0.3, 0.52):
        n = int(0.12 * SR)
        parts.append((normalize(band(noise(n, rng), 450, 2300), 1) * curve(n, [(0, 0.5), (0.3, 1), (1, 0)]), at, 0.4))
    return finish(mix(*parts), 0.85, 0.35, room=1.8)


@sfx("item.crimson_horn.blow")
def s_horn_blow(rng):
    """Багровый рог: одна долгая нота, к концу в неё вплетается вторая, на полтона выше."""
    return finish(mix((war_horn(3.0, rng, 41, 0.07), 0, 0.95), (war_horn(1.7, rng, 42, 0.02), 1.3, 0.4), (drone(3.4, rng, (29, 36), 4), 0, 0.35)), 0.9, 0.5, room=3.0)


# ---------- Узлы судьбы (п. 4.144): нить — щипок струны, реликвии — голоса своих боссов ----------

@sfx("fate.weave")
def s_fate_weave(rng):
    """Судьбу перевязали: петли затягиваются щипками вверх, последняя — туго, и гудит вся струна."""
    parts = [(pluck(midi(m), 1.4, rng, 0.8, 0.5), 0.11 * k, 0.3 + 0.05 * k) for k, m in enumerate((50, 57, 62, 65, 69))]
    parts += [(whoosh(0.8, rng, 200, 1800, env=((0, 0), (0.7, 1), (1, 0))), 0.0, 0.25), (thud(0.5, 95, 40), 0.62, 0.8), (pluck(midi(38), 2.6, rng, 0.7, 1.3), 0.62, 0.9),
              (drone(1.8, rng, (50, 57), 4, ((0, 0), (0.2, 1), (1, 0))), 0.62, 0.3)]
    return finish(mix(*parts), 0.9, 0.45, room=2.0)


@sfx("fate.needle", 2)
def s_fate_needle(rng):
    """Игла входит в пол: свист сверху вниз, стук и дрожь стержня."""
    return finish(mix((whoosh(0.2, rng, 2200, 500, env=((0, 0), (0.8, 1), (1, 0))), 0, 0.4), (thud(0.3, 130, 50), 0.18, 0.9), (metal(420 * rng.uniform(0.95, 1.06), 0.7, rng, 0.22), 0.18, 0.4),
                      (crackle(0.25, rng, 8, 700, 3000, 0.1), 0.19, 0.3)), 0.8, 0.25, room=1.0)


@sfx("fate.tether")
def s_fate_tether(rng):
    """Нить нашла вас: хлёст и натянутая струна, что ползёт вверх, — предупреждение."""
    d = 1.5
    taut = (tone_sweep(d, 130, 235) + 0.5 * tone_sweep(d, 262, 472)) * curve(int(d * SR), [(0, 0), (0.15, 0.5), (0.9, 1), (1, 0)])
    parts = [(whoosh(0.22, rng, 400, 2200), 0, 0.45), (pluck(midi(57), 0.9, rng, 0.9, 0.4), 0.12, 0.7), (taut, 0.2, 0.28)]
    parts += [(pluck(midi(57 + 2 * k), 0.3, rng, 0.8, 0.14), 0.5 + 0.25 * k - 0.02 * k * k, 0.35) for k in range(4)]
    return finish(mix(*parts), 0.75, 0.3, room=1.3)


@sfx("fate.pull")
def s_fate_pull(rng):
    """Рывок: струна срывается вниз, вас проносит по воздуху."""
    return finish(mix((pluck(midi(45), 1.0, rng, 1.0, 0.35), 0, 0.9), (whoosh(0.5, rng, 300, 1500, env=((0, 0), (0.2, 1), (1, 0))), 0.02, 0.6), (thud(0.4, 120, 42), 0, 0.9)), 0.85, 0.3, room=1.2)


@sfx("fate.snap", 2)
def s_fate_snap(rng):
    """Нить лопнула сама: короткий щелчок и опавшая струна."""
    f = midi(int(rng.integers(60, 64)))
    return finish(mix((pluck(f, 0.4, rng, 0.9, 0.12), 0, 0.8), (tone_sweep(0.3, f, f * 0.55) * np.exp(-tl(0.3) / 0.08), 0.01, 0.4), (crackle(0.12, rng, 4, 700, 2600, 0.05), 0, 0.3)), 0.6, 0.25, room=0.9)


@sfx("fate.glance", 3)
def s_fate_glance(rng):
    """Удар увяз в коконе: глухая тетива и мягкий звон."""
    return finish(mix((thud(0.25, 170, 80), 0, 0.6), (pluck(midi(int(rng.integers(50, 55))), 0.5, rng, 0.6, 0.16), 0, 0.8), (glass(520 * rng.uniform(0.94, 1.06), 0.5, rng, 0.16, 0.6), 0.01, 0.2)), 0.65, 0.2, room=0.8)


@sfx("fate.cocoon")
def s_fate_cocoon(rng):
    """Кокон: нить наматывается всё быстрее и смыкается."""
    parts, t = [], 0.0
    for k in range(12):
        parts.append((pluck(midi(50 + (0, 3, 7, 10)[k % 4] + k // 4 * 2), 0.6, rng, 0.7, 0.22), t, 0.25 + 0.03 * k))
        t += 0.15 * 0.88 ** k
    parts += [(whoosh(1.1, rng, 250, 1400, env=((0, 0), (0.85, 1), (1, 0))), 0, 0.35), (thud(0.5, 100, 44), t, 0.9), (drone(1.4, rng, (50, 62), 4, ((0, 0), (0.1, 1), (1, 0))), t, 0.4)]
    return finish(mix(*parts), 0.85, 0.4, room=1.6)


@sfx("fate.break")
def s_fate_break(rng):
    """Кокон лопнул: разом рвутся все нити, осыпаются обрывки."""
    parts = [(thud(0.6, 130, 38), 0, 1.0), (whoosh(0.5, rng, 1600, 260, env=((0, 0), (0.08, 1), (1, 0))), 0, 0.5), (shatter(0.9, rng, 14, 500, 1300), 0.02, 0.4)]
    parts += [(pluck(midi(69 - 3 * k), 0.7, rng, 1.0, 0.2), 0.02 + 0.045 * k, 0.45) for k in range(8)]
    return finish(mix(*parts), 0.9, 0.35, room=1.6)


@sfx("fate.echo", 2)
def s_fate_echo(rng):
    """Эхо удара: тот же удар, но словно задом наперёд — втянулся и ударил."""
    blow = mix((thud(0.5, 120, 40), 0, 1.0), (pluck(midi(46), 0.6, rng, 0.8, 0.2), 0, 0.5), (crackle(0.3, rng, 10, 600, 2600, 0.12), 0, 0.35))
    back = blow[::-1][-int(0.3 * SR):]
    return finish(mix((back * curve(len(back), [(0, 0), (1, 1)]), 0, 0.5), (blow, 0.3, 1.0)), 0.8, 0.3, room=1.3)


@sfx("fate.win")
def s_fate_win(rng):
    """Виток пройден: узел распускается — арфа вверх, и ровный светлый аккорд."""
    parts = [(pluck(midi(m), 2.0, rng, 0.75, 0.9), 0.09 * k, 0.42) for k, m in enumerate((50, 54, 57, 62, 66, 69, 74))]
    parts += [(drone(2.6, rng, (50, 57, 62, 66), 4, ((0, 0), (0.25, 1), (0.6, 0.8), (1, 0))), 0.5, 0.45), (fm_bell(midi(62), 2.6, 1.4, 2.0, 1.1), 0.72, 0.4)]
    return finish(mix(*parts), 0.9, 0.5, room=2.4)


@sfx("fate.sew", 2)
def s_fate_sew(rng):
    """Стежок: игла прошла, нить протянулась и затянута."""
    m = int(rng.integers(0, 2)) * 2
    return finish(mix((whoosh(0.3, rng, 500, 1700), 0, 0.3), (pluck(midi(62 + m), 0.7, rng, 0.7, 0.3), 0.2, 0.6), (pluck(midi(69 + m), 0.9, rng, 0.7, 0.4), 0.34, 0.5), (thud(0.15, 180, 90), 0.34, 0.3)), 0.6, 0.3, room=1.1)


@sfx("relic.band")
def s_relic_band(rng):
    """Кольцо Порога: удар проваливается во врата — камень сошёлся и загудел."""
    return finish(mix((thud(0.6, 100, 36), 0, 1.0), (fm_bell(110, 1.6, 1.8, 1.5, 0.6), 0.02, 0.6), (stone_grind(0.4, rng, 80, 700) * curve(int(0.4 * SR), [(0, 1), (1, 0)]), 0, 0.3)), 0.8, 0.35, room=1.5)


@sfx("relic.tear")
def s_relic_tear(rng):
    """Слеза Матери: всплеск и три тёплых ноты колыбельной."""
    hum = jelly_voice(1.2, rng, melody((64, 67, 72), [0.3, 0.3, 0.4]), [(0, "u"), (1, "o")], env=[(0, 0), (0.2, 0.8), (0.8, 1), (1, 0)])
    return finish(mix((squelch(0.5, rng, 160, 1300, 1.0), 0, 0.5), (bubbles(0.9, rng, 10, 220, 620), 0.1, 0.35), (hum, 0.15, 0.6)), 0.7, 0.4, room=1.6)


@sfx("relic.spindle")
def s_relic_spindle(rng):
    """Веретено Ткача: время сматывается назад — щипки сверху вниз ускоряются, и сердце бьётся снова."""
    parts, t = [], 0.0
    for k in range(13):
        parts.append((pluck(midi(81 - 2 * k), 0.5, rng, 0.8, 0.2)[::-1] * 0.8, t, 0.32))
        t += 0.13 * 0.93 ** k
    at = t + 0.35
    parts += [(whoosh(1.4, rng, 1500, 200, env=((0, 0), (0.8, 1), (1, 0))), 0, 0.3), (thud(0.4, 80, 40), at, 1.0), (thud(0.4, 72, 38), at + 0.24, 0.8),
              (drone(2.0, rng, (50, 57, 66), 4, ((0, 0), (0.2, 1), (1, 0))), at, 0.45), (pluck(midi(62), 1.8, rng, 0.7, 0.9), at, 0.4)]
    return finish(mix(*parts), 0.85, 0.45, room=2.0)


@sfx("relic.fork")
def s_relic_fork(rng):
    """Камертон Хора: чистая нота камертона и квинта к ней."""
    return finish(mix((fm_bell(midi(69), 2.2, 0.5, 2.0, 1.0), 0, 0.7), (fm_bell(midi(76), 2.0, 0.4, 2.0, 0.9), 0.09, 0.45), (thud(0.1, 240, 140), 0, 0.2)), 0.6, 0.45, room=1.8)


@sfx("relic.twist")
def s_relic_twist(rng):
    """Петля Безумца: звук накручивается сам на себя и хихикает."""
    n = int(0.7 * SR)
    t = tl(0.7)
    f = 330 + 120 * np.sin(2 * np.pi * (2 + 5 * t) * t)
    swirl = np.sin(2 * np.pi * np.cumsum(f) / SR) * curve(n, [(0, 0), (0.5, 1), (1, 0)])
    return finish(mix((swirl, 0, 0.4), (whoosh(0.6, rng, 300, 1400), 0, 0.4), (giggle(rng, 230, 3, 0.12, 0.92), 0.3, 0.35), (fm_bell(midi(63), 0.9, 1.6, 1.41, 0.3), 0.42, 0.4)), 0.65, 0.35, room=1.3)


# ---------- Бездонный лабиринт (п. 4.145): низкий ветер колодца, камень печатей, тёплая струна нити домой ----------

@sfx("abyss.pull")
def s_abyss_pull(rng):
    """Колодец затягивает: ветер кружит всё быстрее и уходит вниз, под ним растёт гул."""
    d = 1.7
    n = int(d * SR)
    spin = 0.6 + 0.4 * np.sin(2 * np.pi * np.cumsum(np.linspace(2, 9, n)) / SR)
    wind = whoosh(d, rng, 900, 180, env=((0, 0), (0.7, 1), (1, 0))) * spin
    return finish(mix((wind, 0, 0.7), (drone(d, rng, (33, 40), 3, ((0, 0), (0.85, 1), (1, 0))), 0, 0.5), (tone_sweep(d, 160, 48) * curve(n, [(0, 0), (0.6, 0.6), (0.95, 1), (1, 0)]), 0, 0.35)),
                  0.8, 0.4, room=2.0)


@sfx("abyss.fall")
def s_abyss_fall(rng):
    """Упали на этаж: воздух несётся навстречу, мягкий удар ногами и эхо пустого зала."""
    return finish(mix((whoosh(1.1, rng, 1100, 260, env=((0, 0.3), (0.5, 1), (1, 0))), 0, 0.5), (thud(0.6, 95, 36), 0.95, 1.0), (crackle(0.4, rng, 9, 600, 2200, 0.15), 0.98, 0.25),
                      (drone(1.6, rng, (38, 45), 3, ((0, 0), (0.1, 1), (1, 0))), 1.0, 0.25)), 0.8, 0.5, room=2.4)


@sfx("abyss.turn")
def s_abyss_turn(rng):
    """Поворот обода колодца: каменное кольцо проворачивается и встаёт на место."""
    return finish(mix((stone_grind(0.42, rng, 70, 600) * curve(int(0.42 * SR), [(0, 0), (0.3, 1), (1, 0.2)]), 0, 0.5), (thud(0.25, 150, 70), 0.38, 0.8),
                      (glass(330, 0.8, rng, 0.3, 0.5), 0.4, 0.2)), 0.65, 0.3, room=1.2)


@sfx("abyss.home")
def s_abyss_home(rng):
    """Вернулись домой: воздух поднимает, три тёплых щипка — и тишина."""
    parts = [(pluck(midi(m), 1.6, rng, 0.7, 0.7), 0.25 + 0.13 * k, 0.45) for k, m in enumerate((50, 57, 62))]
    return finish(mix((whoosh(0.8, rng, 260, 1100, env=((0, 0), (0.6, 1), (1, 0))), 0, 0.45), *parts), 0.75, 0.4, room=1.6)


@sfx("abyss.thread")
def s_abyss_thread(rng):
    """Взялись за нить: золотая струна натянулась и гудит, пока держите."""
    d = 1.9
    hum = (tone_sweep(d, 147, 220) + 0.4 * tone_sweep(d, 294, 440)) * curve(int(d * SR), [(0, 0), (0.2, 0.4), (0.9, 1), (1, 0)])
    return finish(mix((pluck(midi(50), 1.5, rng, 0.8, 0.8), 0, 0.7), (hum, 0.05, 0.22), (pluck(midi(62), 1.0, rng, 0.7, 0.5), 0.9, 0.35)), 0.7, 0.35, room=1.4)


@sfx("abyss.rise", 2)
def s_abyss_rise(rng):
    """Сквозь пол лезет враг: камень крошится, снизу тянет холодом."""
    d = 1.1
    return finish(mix((stone_grind(d, rng, 55, 420) * curve(int(d * SR), [(0, 0), (0.8, 1), (1, 0)]), 0, 0.45), (tone_sweep(d, 46, 92 * rng.uniform(0.94, 1.06)) * curve(int(d * SR), [(0, 0), (0.9, 1), (1, 0)]), 0, 0.55),
                      (thud(0.35, 120, 45), d - 0.08, 0.8), (crackle(0.4, rng, 12, 600, 2400, 0.15), d - 0.08, 0.35)), 0.75, 0.3, room=1.4)


@sfx("abyss.seal_wake")
def s_abyss_seal_wake(rng):
    """Печать проснулась: далёкий колокол под полом и нарастающий гул."""
    return finish(mix((fm_bell(110, 2.6, 1.8, 1.41, 1.1), 0, 0.7), (thud(0.6, 90, 38), 0, 0.8), (drone(2.2, rng, (33, 34, 40), 4, ((0, 0), (0.6, 1), (1, 0))), 0.1, 0.45),
                      (whoosh(1.4, rng, 200, 900, env=((0, 0), (0.8, 1), (1, 0))), 0.1, 0.25)), 0.85, 0.45, room=2.2)


@sfx("abyss.seal_break")
def s_abyss_seal_break(rng):
    """Печать сломана: треснул большой кристалл, осыпался, а из-под него вышел светлый аккорд."""
    parts = [(thud(0.7, 120, 36), 0, 1.0), (shatter(1.0, rng, 16, 420, 1100), 0.02, 0.45), (crackle(0.7, rng, 20, 600, 2400, 0.25), 0.03, 0.35)]
    parts += [(glass(midi(m), 1.8, rng, 0.7, 0.6), 0.12 + 0.05 * k, 0.22) for k, m in enumerate((57, 62, 66, 69))]
    return finish(mix(*parts), 0.9, 0.45, room=2.2)


@sfx("abyss.gate_shut")
def s_abyss_gate_shut(rng):
    """Проёмы закрылись: плита съезжает и глухо встаёт в паз."""
    return finish(mix((stone_grind(0.5, rng, 55, 500), 0, 0.5), (thud(0.6, 110, 36), 0.44, 1.0), (crackle(0.3, rng, 8, 600, 2200, 0.1), 0.46, 0.3)), 0.8, 0.4, room=1.8)


@sfx("abyss.gate_open")
def s_abyss_gate_open(rng):
    """Проёмы открылись: паз отпустил, плита ушла, потянуло воздухом."""
    return finish(mix((thud(0.25, 130, 60), 0, 0.6), (stone_grind(0.7, rng, 60, 520) * curve(int(0.7 * SR), [(0, 0.6), (0.3, 1), (1, 0)]), 0.05, 0.45),
                      (whoosh(0.9, rng, 220, 800, env=((0, 0), (0.4, 1), (1, 0))), 0.2, 0.35)), 0.7, 0.4, room=1.8)


@sfx("abyss.hatch")
def s_abyss_hatch(rng):
    """Открылся люк вниз: пол проваливается кусками, из глубины отвечает эхо."""
    parts = [(stone_grind(1.2, rng, 45, 420), 0, 0.5), (drone(2.6, rng, (28, 35), 4, ((0, 0), (0.4, 1), (1, 0))), 0.4, 0.55), (whoosh(1.8, rng, 700, 160, env=((0, 0), (0.35, 1), (1, 0))), 0.5, 0.35)]
    parts += [(thud(0.5, 110 - 9 * k, 36), 0.18 * k + 0.05 * k * k, 0.8 - 0.1 * k) for k in range(5)]
    return finish(mix(*parts), 0.9, 0.5, room=2.6)


@sfx("abyss.boon")
def s_abyss_boon(rng):
    """Дар принят: чаша поёт, арфа поднимается к светлому аккорду."""
    parts = [(pluck(midi(m), 1.8, rng, 0.7, 0.8), 0.1 * k, 0.4) for k, m in enumerate((50, 57, 61, 64, 69))]
    return finish(mix((glass(294, 2.4, rng, 1.0, 0.5), 0, 0.35), (whoosh(0.9, rng, 260, 1300, env=((0, 0), (0.6, 1), (1, 0))), 0, 0.25), *parts), 0.8, 0.45, room=1.8)


@sfx("abyss.bolt")
def s_abyss_bolt(rng):
    """Молния со свода: сухой треск и короткий раскат в зале."""
    return finish(mix((crackle(0.25, rng, 22, 700, 2800, 0.06), 0, 0.6), (thud(0.7, 140, 34), 0.02, 1.0), (far_thunder(1.4, rng, 60), 0.04, 0.4)), 0.8, 0.4, room=1.8)


@sfx("abyss.loop")
def s_abyss_loop(rng):
    """Голос Бездны: ровный низкий гул, далёкий ветер и редкие отзвуки камня."""
    d = 18.0
    n = int(d * SR)
    t = tl(d)
    wind = normalize(band(noise(n, rng), 90, 420), 1) * (0.55 + 0.45 * np.sin(2 * np.pi * t / 9.0 + 1.0) * np.sin(2 * np.pi * t / 5.3))
    parts = [(drone(d, rng, (28, 35, 40), 3, ((0, 1), (1, 1))), 0, 0.5), (wind, 0, 0.28)]
    for at, m in ((3.2, 45), (8.7, 40), (13.4, 47)):
        parts.append((fm_bell(midi(m), 3.0, 0.8, 1.5, 1.2), at, 0.1))
    x = mix(*parts)[:n]
    return normalize(seamless(x, 2.0), 0.6)


# --- Ковёр-самолёт и рыбалка (п. 4.146) ---

def cloth(dur, rng, period=0.07, lo=140, hi=1500, env=((0, 0), (0.15, 1), (1, 0))):
    """Ткань хлопает на ветру: мягкие шлепки вразнобой поверх шороха."""
    n = int(dur * SR)
    out = normalize(band(noise(n, rng), 300, hi), 1) * 0.25 * (0.6 + 0.4 * normalize(lowpass(noise(n, rng), 18), 1))
    at = 0.01
    while at < dur - 0.08:
        m = int(0.075 * SR)
        place(out, normalize(band(noise(m, rng), lo, hi * rng.uniform(0.5, 1)), 1) * curve(m, [(0, 0), (0.18, 1), (1, 0)]) * rng.uniform(0.5, 1), at)
        at += period * rng.uniform(0.75, 1.35)
    return out * curve(n, list(env))


@sfx("carpet.unroll")
def s_carpet_unroll(rng):
    """Ковёр расстелили: рулон катится, хлопок ткани, и её подхватывает воздух."""
    parts = [(pluck(midi(m), 1.3, rng, 0.6, 0.6), 0.42 + 0.09 * k, 0.22) for k, m in enumerate((57, 62, 64))]
    return finish(mix((cloth(0.5, rng, 0.055), 0, 0.6), (thud(0.22, 150, 70), 0.4, 0.55), (whoosh(0.8, rng, 240, 900, env=((0, 0), (0.4, 1), (1, 0))), 0.35, 0.45), *parts), 0.7, 0.25, room=1.0)


@sfx("carpet.roll")
def s_carpet_roll(rng):
    """Ковёр свернули: шорох ткани всё чаще, хлопок ладонью по рулону."""
    return finish(mix((cloth(0.42, rng, 0.045, env=((0, 0.3), (0.8, 1), (1, 0))), 0, 0.6), (thud(0.2, 130, 62), 0.4, 0.7), (cloth(0.16, rng, 0.05, 120, 700), 0.4, 0.5)), 0.65, 0.12)


@sfx("carpet.wind")
def s_carpet_wind(rng):
    """Ветер под ковром: ровный поток, в нём редко хлопает край ткани."""
    d = 9.0
    n = int(d * SR)
    t = tl(d)
    wind = normalize(band(noise(n, rng), 110, 620), 1) * (0.72 + 0.28 * np.sin(2 * np.pi * t / 4.5) * np.sin(2 * np.pi * t / 3.0 + 1))
    x = mix((wind, 0, 0.6), (cloth(d, rng, 0.31, 110, 900, ((0, 1), (1, 1))), 0, 0.28))[:n]
    return normalize(seamless(x, 1.2), 0.6)


@sfx("rod.cast")
def s_rod_cast(rng):
    """Заброс: взмах удилища и леска, сбегающая с катушки."""
    run = mix(*[(thud(0.03, 420 - 7 * k, 260) * 0.8, 0.02 + 0.021 * k + 0.0007 * k * k, 1 - k / 22) for k in range(20)])
    return finish(mix((whoosh(0.32, rng, 420, 1500, env=((0, 0), (0.55, 1), (1, 0))), 0, 0.7), (run, 0.16, 0.3), (glass(660, 0.7, rng, 0.35, 0.3), 0.2, 0.12)), 0.6, 0.15)


@sfx("rod.bite", 2)
def s_rod_bite(rng):
    """Клюнуло: звезда ныряет с «бульк», и звенит колокольчик."""
    return finish(mix((bubble(330 * rng.uniform(0.92, 1.08), 0.16, 0.8, rng), 0, 0.8), (splash(0.35, rng, 500, 3200, 5), 0.02, 0.45), (fm_bell(587, 0.9, 1.2, 1.5, 0.35), 0.05, 0.3), (fm_bell(784, 0.9, 1.0, 1.5, 0.35), 0.17, 0.3)), 0.7, 0.2)


@sfx("rod.hook")
def s_rod_hook(rng):
    """Подсечка: удилище согнулось, леска натянулась струной."""
    return finish(mix((whoosh(0.22, rng, 500, 1300), 0, 0.5), (pluck(midi(45), 0.9, rng, 0.75, 0.45), 0.08, 0.8), (pluck(midi(52), 0.7, rng, 0.7, 0.35), 0.1, 0.4), (splash(0.4, rng, 500, 3200, 5), 0.1, 0.35)), 0.7, 0.15)


@sfx("rod.burst", 3)
def s_rod_burst(rng):
    """Рыба рванула: всплеск хвостом и стон лески."""
    d = 0.6
    groan = tone_sweep(d, 150 * rng.uniform(0.9, 1.1), 235) * curve(int(d * SR), [(0, 0), (0.25, 1), (1, 0)])
    return finish(mix((splash(0.6, rng, 350, 3000, 9), 0, 0.8), (thud(0.25, 160, 60), 0, 0.6), (groan, 0.04, 0.3)), 0.7, 0.2)


@sfx("rod.reel", 2)
def s_rod_reel(rng):
    """Подмотка: мягкие щелчки трещотки."""
    parts = [(thud(0.035, 380 * rng.uniform(0.95, 1.05), 210), 0.045 * k, 0.8 - 0.08 * k) for k in range(5)]
    return finish(mix(*parts, (band(noise(int(0.25 * SR), rng), 500, 2000) * curve(int(0.25 * SR), [(0, 0), (0.2, 1), (1, 0)]), 0, 0.05)), 0.5, 0.05)


@sfx("rod.snap")
def s_rod_snap(rng):
    """Леска лопнула: тугой хлопок струны и сбегающий вниз отзвук."""
    d = 0.5
    return finish(mix((pluck(midi(57), 0.35, rng, 0.9, 0.12), 0, 0.9), (crackle(0.08, rng, 6, 600, 2200, 0.03), 0, 0.5), (tone_sweep(d, 330, 90) * curve(int(d * SR), [(0, 1), (1, 0)]), 0.02, 0.3),
                      (splash(0.4, rng, 400, 2800, 4), 0.22, 0.3)), 0.7, 0.2)


@sfx("rod.land")
def s_rod_land(rng):
    """Поймал: рыба вылетает из воды, капли, и три светлые ноты вверх."""
    parts = [(pluck(midi(m), 1.4, rng, 0.75, 0.7), 0.22 + 0.11 * k, 0.4) for k, m in enumerate((57, 62, 66, 69))]
    return finish(mix((splash(0.7, rng, 400, 3200, 12), 0, 0.7), (whoosh(0.7, rng, 300, 1200, env=((0, 0), (0.5, 1), (1, 0))), 0, 0.35), *parts), 0.75, 0.3, room=1.2)


# ---------- п. 4.164: свои звуки вместо маяков, порталов, трезубцев и вихревиков самой игры ----------

def hum(dur, f0, f1, rng, parts=((0.5, 0.5), (1.0, 1.0), (1.5, 0.4), (2.0, 0.35), (3.0, 0.12)), beat=1.004):
    """Гул силы: несколько тонов скользят от f0 к f1, каждый с лёгким биением."""
    t = np.linspace(0, 1, int(dur * SR), endpoint=False)
    f = f0 * (f1 / f0) ** (t * t * (3 - 2 * t))
    x = np.zeros(len(t))
    for r, a in parts:
        for d in (1.0, beat):
            x += a * np.sin(2 * np.pi * np.cumsum(f * r * d) / SR + rng.random() * 6)
    return normalize(x, 1)


def body(x, pts):
    return x * curve(len(x), pts)


@sfx("fx.surge", 3)
def s_surge(rng):
    """Сила пробуждается: гул поднимается на квинту, за ним тянется воздух, на вершине — тёплый звон."""
    f = midi(int(rng.integers(45, 49)))
    return finish(mix((body(hum(1.5, f, f * 1.5, rng), [(0, 0), (0.45, 1), (1, 0)]), 0, 0.8), (whoosh(1.0, rng, 180, 900, 1.0, ((0, 0), (0.7, 1), (1, 0))), 0, 0.3),
                      (glass(f * 3, 1.3, rng, 0.45, 0.4), 0.55, 0.22)), 0.68, 0.28, room=1.2)


@sfx("fx.fade", 2)
def s_fade(rng):
    """Сила уходит: тот же гул сползает вниз и глохнет."""
    f = midi(int(rng.integers(51, 54)))
    return finish(mix((body(hum(1.4, f, f * 0.56, rng), [(0, 0), (0.06, 1), (0.5, 0.5), (1, 0)]), 0, 0.8), (whoosh(1.1, rng, 800, 160, 1.0, ((0, 0), (0.12, 1), (1, 0))), 0, 0.35),
                      (thud(0.4, 110, 45), 0, 0.35)), 0.66, 0.25, room=1.1)


@sfx("fx.hum", 2)
def s_fx_hum(rng):
    """Ровный гул места силы: низкие тоны с медленным дыханием."""
    f = midi(int(rng.integers(40, 43)))
    x = hum(2.6, f, f * 1.01, rng, ((1.0, 1.0), (1.5, 0.5), (2.0, 0.45), (3.0, 0.15)), 1.006)
    return finish(mix((body(x, [(0, 0), (0.3, 1), (0.6, 0.75), (1, 0)]), 0, 0.8), (body(lowpass(noise(int(2.6 * SR), rng), 500), [(0, 0), (0.4, 1), (1, 0)]), 0, 0.12)), 0.55, 0.3, room=1.4)


@sfx("fx.rift", 2)
def s_rift(rng):
    """Разрыв между мирами: ткань расходится низким треском, внутри гудит пустота."""
    f = rng.uniform(52, 60)
    tear = body(squelch(0.7, rng, 160, 900, 0.5), [(0, 0), (0.1, 1), (0.6, 0.5), (1, 0)])
    return finish(mix((thud(0.6, 120, 34), 0, 0.9), (tear, 0.02, 0.5), (body(hum(2.2, f, f * 1.33, rng), [(0, 0), (0.25, 1), (1, 0)]), 0.05, 0.7),
                      (whoosh(1.6, rng, 1100, 170, 1.0, ((0, 0), (0.2, 1), (1, 0))), 0.05, 0.4), (crackle(1.0, rng, 18, 600, 2400, 0.4), 0.08, 0.35)), 0.8, 0.32, room=1.8)


@sfx("fx.blink", 3)
def s_blink(rng):
    """Скачок в пространстве: воздух втянуло, глухой хлопок и короткий отзвук."""
    f = rng.uniform(300, 380)
    return finish(mix((whoosh(0.17, rng, f, f * 2.2, 0.8, ((0, 0), (0.9, 1), (1, 0))), 0, 0.6), (thud(0.22, 210, 60), 0.16, 0.8),
                      (whoosh(0.35, rng, 850, 230, 0.9, ((0, 0), (0.08, 1), (1, 0))), 0.17, 0.4), (glass(midi(int(rng.integers(62, 67))), 0.7, rng, 0.2, 0.4), 0.17, 0.14)), 0.62, 0.22, room=0.8)


@sfx("fx.socket", 2)
def s_socket(rng):
    """Камень встал в гнездо: два глухих щелчка и гул под ними."""
    return finish(mix((thud(0.12, 190, 90), 0, 0.6), (thud(0.3, 120, 48), 0.09, 0.9), (breath_noise(0.09, rng, 350, 1100, [(0, 0), (0.2, 1), (1, 0)]), 0.09, 0.3),
                      (body(hum(1.0, midi(45), midi(47), rng), [(0, 0), (0.2, 1), (1, 0)]), 0.1, 0.3), (crackle(0.35, rng, 8, 450, 1100, 0.12), 0.1, 0.3)), 0.72, 0.2, room=0.8)


@sfx("fx.gust", 3)
def s_gust(rng):
    """Толчок воздуха: плотный выдох и хвост ветра."""
    f = rng.uniform(260, 340)
    return finish(mix((thud(0.16, 130, 55), 0, 0.5), (whoosh(0.55, rng, f * 2.6, f * 0.7, 1.0, ((0, 0), (0.1, 1), (0.45, 0.4), (1, 0))), 0, 0.9),
                      (whoosh(0.7, rng, 150, 420, 1.0, ((0, 0), (0.35, 1), (1, 0))), 0.05, 0.4)), 0.62, 0.15, room=0.7)


@sfx("fx.flame", 3)
def s_flame(rng):
    """Пламя вырвалось: мягкое «фух», рокот и потрескивание."""
    roar = body(lowpass(noise(int(0.9 * SR), rng), 650), [(0, 0), (0.08, 1), (0.4, 0.6), (1, 0)]) * (1 + 0.4 * drift(int(0.9 * SR), rng, 14, 1.0))
    return finish(mix((normalize(roar, 1), 0, 0.85), (thud(0.2, 140, 60), 0, 0.5), (whoosh(0.4, rng, 380, 1200, 0.9, ((0, 0), (0.25, 1), (1, 0))), 0, 0.35),
                      (crackle(0.8, rng, 16, 600, 2600, 0.35), 0.05, 0.45)), 0.7, 0.15, room=0.7)


@sfx("fx.hurl", 3)
def s_hurl(rng):
    """Копьё или челнок ушли вперёд: рывок воздуха и дрожь древка."""
    f = rng.uniform(280, 360)
    return finish(mix((whoosh(0.3, rng, f, f * 3, 0.8, ((0, 0), (0.35, 1), (1, 0))), 0, 0.9), (thud(0.1, 200, 90), 0, 0.45),
                      (body(hum(0.45, f * 0.5, f * 0.47, rng), [(0, 0), (0.1, 1), (1, 0)]), 0.03, 0.22)), 0.55, 0.12, room=0.5)


@sfx("fx.stick", 3)
def s_stick(rng):
    """Остриё вошло в землю: сухой стук и гаснущая дрожь."""
    f = rng.uniform(150, 185)
    n = int(0.6 * SR)
    shiver = hum(0.6, f, f * 0.97, rng) * np.exp(-tl(0.6) / 0.16) * (0.6 + 0.4 * np.sin(2 * np.pi * 21 * tl(0.6)))[:n]
    return finish(mix((thud(0.13, 230, 80), 0, 0.9), (breath_noise(0.07, rng, 400, 1100, [(0, 0), (0.2, 1), (1, 0)]), 0, 0.35), (shiver, 0.01, 0.4),
                      (crackle(0.25, rng, 7, 450, 1100, 0.1), 0.02, 0.28)), 0.68, 0.12, room=0.5)


@sfx("fx.ratchet", 2)
def s_ratchet(rng):
    """Нить натягивают: деревянные щелчки всё чаще и выше, под ними скрипит волокно."""
    buf = np.zeros(int(0.9 * SR))
    at = 0.0
    for i in range(8):
        place(buf, thud(0.05, 260 + i * 22, 150) * (0.4 + i * 0.07), at)
        place(buf, breath_noise(0.03, rng, 400, 1100, [(0, 0), (0.15, 1), (1, 0)]) * 0.2, at)
        at += 0.13 - i * 0.011
    creak = body(hum(0.8, 105, 190, rng, ((1, 1), (2.02, 0.5), (3.05, 0.25))), [(0, 0), (0.6, 1), (1, 0)]) * (0.5 + 0.5 * np.sin(2 * np.pi * 27 * tl(0.8)) ** 2)
    return finish(mix((buf, 0, 0.9), (creak, 0, 0.3)), 0.55, 0.12, room=0.5)


@sfx("fx.heart", 2)
def s_heart(rng):
    """Сердце чего-то большого: два глухих удара."""
    f = rng.uniform(60, 68)
    return finish(mix((thud(0.3, f * 1.5, f * 0.6), 0, 1.0), (thud(0.34, f * 1.25, f * 0.5), 0.24, 0.75), (body(lowpass(noise(int(0.7 * SR), rng), 160), [(0, 0), (0.1, 1), (1, 0)]), 0, 0.25)), 0.85, 0.2, room=1.0)


@sfx("fx.drone", 3)
def s_drone(rng):
    """Большая труба органа: воздух набирает силу, тон густой и низкий."""
    f = midi((38, 41, 43)[int(rng.integers(0, 3))])
    x = hum(1.5, f, f, rng, ((1, 1.0), (2, 0.55), (3, 0.4), (4, 0.18), (5, 0.12), (6, 0.06)), 1.002)
    return finish(mix((body(x, [(0, 0), (0.1, 1), (0.65, 0.85), (1, 0)]), 0, 0.85), (body(lowpass(noise(int(1.5 * SR), rng), 700), [(0, 0), (0.05, 1), (0.2, 0.3), (1, 0)]), 0, 0.14)), 0.7, 0.34, room=1.8)


@sfx("fx.horn", 1)
def s_horn(rng):
    """Рог издалека: низкий зов поднимается на кварту и гаснет."""
    parts = ((1, 1.0), (2, 0.7), (3, 0.42), (4, 0.2), (5, 0.1))
    a, b = midi(41), midi(46)
    lo = body(hum(1.0, a * 0.97, a, rng, parts, 1.003), [(0, 0), (0.2, 1), (0.85, 0.9), (1, 0)])
    hi = body(hum(1.8, b * 0.98, b, rng, parts, 1.003), [(0, 0), (0.1, 1), (0.6, 0.8), (1, 0)])
    return finish(mix((lo, 0, 0.75), (hi, 0.9, 0.85), (body(lowpass(noise(int(2.7 * SR), rng), 500), [(0, 0), (0.2, 1), (1, 0)]), 0, 0.08)), 0.8, 0.4, room=2.2)


@sfx("fx.spell", 3)
def s_spell(rng):
    """Заклинание сплелось: мягкий перебор трёх тонов и вздох воздуха."""
    m = 57 + int(rng.integers(0, 3)) * 2
    return finish(mix((glass(midi(m), 1.2, rng, 0.4, 0.4), 0, 0.5), (glass(midi(m + 3), 1.1, rng, 0.35, 0.4), 0.08, 0.4), (glass(midi(m + 7), 1.0, rng, 0.3, 0.3), 0.17, 0.2),
                      (whoosh(0.7, rng, 260, 1100, 1.0, ((0, 0), (0.4, 1), (1, 0))), 0, 0.35), (body(hum(1.0, midi(m - 12), midi(m - 12), rng), [(0, 0), (0.25, 1), (1, 0)]), 0, 0.3)), 0.6, 0.26, room=1.0)


@sfx("fx.splash", 3)
def s_splash(rng):
    """Волна студня плеснула: тяжёлый всплеск, брызги и пузыри."""
    return finish(mix((thud(0.3, 120, 48), 0, 0.7), (body(squelch(0.5, rng, 160, 1100, 0.9), [(0, 0), (0.1, 1), (0.5, 0.5), (1, 0)]), 0, 0.7),
                      (whoosh(0.6, rng, 900, 260, 1.0, ((0, 0), (0.08, 1), (1, 0))), 0, 0.5), (bubbles(0.6, rng, 9, 200, 620, (0.04, 0.1), (0.2, 0.6)), 0.12, 0.4)), 0.76, 0.16, room=0.8)


@sfx("fx.bubbles", 3)
def s_fx_bubbles(rng):
    """Глубина закипает: пузыри идут снизу, крупные и мелкие вперемежку."""
    return finish(mix((bubbles(1.1, rng, 16, 130, 520, (0.05, 0.13), (0.3, 0.9)), 0, 0.8), (body(lowpass(noise(int(1.1 * SR), rng), 260), [(0, 0), (0.4, 1), (1, 0)]), 0, 0.3)), 0.6, 0.16, room=0.8)


@sfx("fx.rubble", 3)
def s_rubble(rng):
    """Камень раскололся и осыпался: удар, хруст и катящиеся обломки."""
    buf = np.zeros(int(1.2 * SR))
    for _ in range(9):
        place(buf, thud(0.09, rng.uniform(150, 290), 70) * rng.uniform(0.25, 0.7), 0.06 + 0.8 * rng.random() ** 1.6)
    return finish(mix((thud(0.35, 140, 42), 0, 0.9), (body(lowpass(noise(int(0.7 * SR), rng), 900), [(0, 0), (0.03, 1), (0.3, 0.35), (1, 0)]), 0, 0.5), (buf, 0, 0.6),
                      (crackle(1.0, rng, 34, 450, 1450, 0.4), 0.03, 0.45)), 0.82, 0.18, room=0.9)


SUBTITLES = {
    "carpet.unroll": ("Ковёр расстилается", "A carpet unrolls"),
    "carpet.roll": ("Ковёр сворачивают", "A carpet is rolled up"),
    "carpet.wind": None,
    "rod.cast": ("Леску забрасывают", "A line is cast"),
    "rod.bite": ("Клюнуло", "A bite"),
    "rod.hook": ("Подсечка", "A strike"),
    "rod.burst": ("Рыба рвётся", "A fish lunges"),
    "rod.reel": ("Трещит катушка", "A reel clicks"),
    "rod.snap": ("Леска лопается", "A line snaps"),
    "rod.land": ("Рыба поймана", "A fish is landed"),
    "item.flask.throw": ("Колба летит", "Flask flies"),
    "item.flask.shatter": ("Колба разбивается", "Flask shatters"),
    "item.flask.stoneskin": ("Камень нарастает", "Stone grows"),
    "item.flask.phoenix": ("Огонь вырывается", "Fire bursts out"),
    "item.flask.stormblood": ("Бьёт молния", "Lightning strikes"),
    "item.flask.ether_tide": ("Воронка закручивается", "A vortex spins up"),
    "item.flask.truesight": ("Слепящая вспышка", "A blinding flash"),
    "item.flask.honeyward": ("Мёд растекается", "Honey spills"),
    "item.flask.bounce": ("Студень подбрасывает", "Jelly launches"),
    "item.flask.umbral": ("Опускается мрак", "Gloom settles"),
    "item.elixir.drink": ("Настой действует", "Brew takes effect"),
    "item.elixir.phoenix": ("Феникс возрождает", "The Phoenix revives"),
    "item.elixir.bounce": ("Мягкий отскок", "A soft bounce"),
    "block.crucible.brew": ("Настой готов", "Brew is ready"),
    "entity.mad_mage.ambient": ("Безумный маг бормочет", "Mad Mage mutters"),
    "entity.mad_mage.hurt": ("Безумному магу больно", "Mad Mage hurts"),
    "entity.mad_mage.death": ("Книга забирает мага", "The book takes the mage"),
    "entity.mad_mage.arise": ("Гримуар распахивается", "Grimoire bursts open"),
    "entity.mad_mage.laugh": ("Безумный маг хохочет", "Mad Mage laughs"),
    "entity.mad_mage.pages": ("Летят страницы", "Pages fly"),
    "entity.mad_mage.page_hit": ("Страница режет", "A page cuts"),
    "entity.mad_mage.thread": ("Маг тянется к печати", "The mage reaches for a sigil"),
    "entity.mad_mage.stolen": ("Печать украдена", "Sigil stolen"),
    "entity.mad_mage.returned": ("Печать вернулась", "Sigil returned"),
    "entity.mad_mage.cast": ("Маг колдует", "Mad Mage casts"),
    "entity.mad_mage.blink": ("Маг исчезает в листах", "Mad Mage vanishes in pages"),
    "entity.mad_mage.rune": ("Руна проступает на полу", "A rune appears on the floor"),
    "entity.mad_mage.rune_burst": ("Руна взрывается", "Rune bursts"),
    "entity.mad_mage.doubles": ("Маг двоится", "Mad Mage splits"),
    "entity.mad_mage.shatter": ("Двойник рассыпается", "Double falls apart"),
    "entity.mad_mage.round": ("Начинается Хоровод", "The Round begins"),
    "entity.mad_mage.note": ("Звучит нота пола", "A floor note rings"),
    "entity.mad_mage.round_burst": ("Пол вспыхивает", "The floor flares"),
    "entity.mad_mage.stagger": ("Нить лопается", "The thread snaps"),
    "block.mad_lectern.whisper": ("Книга шепчет", "The book whispers"),
    "block.mad_lectern.bind": ("Книга ложится на пюпитр", "A book settles on the lectern"),
    "item.madman_grimoire.read": ("Гримуар читает сам себя", "Grimoire reads itself"),
    "entity.hive_queen.ambient": ("Королева Улья поёт", "Queen of the Hive pipes"),
    "entity.hive_queen.hurt": ("Королеве больно", "Queen of the Hive hurts"),
    "entity.hive_queen.death": ("Королева падает", "Queen of the Hive falls"),
    "entity.hive_queen.arise": ("Воск трескается", "Wax cracks open"),
    "entity.hive_queen.roar": ("Королева кричит", "Queen of the Hive cries out"),
    "entity.hive_queen.wings": ("Крылья расправляются", "Wings unfold"),
    "entity.hive_queen.sting": ("Выпад жалом", "A sting strikes"),
    "entity.hive_queen.sting_hit": ("Жало вонзается", "A sting lands"),
    "entity.hive_queen.shoot": ("Летят жала", "Stings fly"),
    "entity.hive_queen.spit": ("Королева плюёт мёдом", "Queen spits honey"),
    "entity.hive_queen.dive": ("Королева взмывает", "Queen soars"),
    "entity.hive_queen.mark": ("Метка на полу", "A mark on the floor"),
    "entity.hive_queen.call": ("Королева зовёт рой", "Queen calls the swarm"),
    "entity.hive_queen.gale": ("Крылья гонят вихрь", "Wings raise a gale"),
    "entity.hive_queen.comb": ("Мёд поднимается в сотах", "Honey rises in the combs"),
    "entity.hive_queen.burst": ("Соты взрываются", "Combs burst"),
    "entity.hive_queen.storm": ("Рой смыкается", "The swarm closes in"),
    "entity.hive_queen.wax": ("Воск застывает", "Wax hardens"),
    "entity.hive_queen.melt": ("Воск плавится", "Wax melts"),
    "entity.hive_queen.crack": ("Покров лопается", "The shell breaks"),
    "entity.hive_guard.ambient": ("Страж улья жужжит", "Hive Guard buzzes"),
    "entity.hive_guard.hurt": ("Стражу улья больно", "Hive Guard hurts"),
    "entity.hive_guard.death": ("Страж улья гибнет", "Hive Guard dies"),
    "entity.hive_guard.sting": ("Страж улья жалит", "Hive Guard stings"),
    "entity.hive_guard.doze": ("Страж улья засыпает", "Hive Guard dozes off"),
    "block.royal_cell.hum": ("Кто-то дышит под воском", "Someone breathes under the wax"),
    "block.royal_cell.seal": ("Сота запечатана", "Cell is sealed"),
    "block.hive_censer.light": ("Дымарь разгорается", "Smoker lights up"),
    "block.hive_censer.smoke": ("Дымарь дымит", "Smoker smokes"),
    "item.swarm_scepter.call": ("Рой вылетает", "The swarm flies out"),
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
    "fx.impact_heavy": ("Тяжёлый удар зачарованным оружием", "Heavy enchanted weapon strikes"),
    "fx.impact_pierce": ("Укол зачарованным оружием", "Enchanted weapon pierces"),
    "fx.blast": ("Гремит взрыв", "An explosion booms"),
    "fx.shatter": ("Осколки сыплются", "Shards scatter"),
    "fx.clang": ("Гудит металл", "Metal resounds"),
    "fx.chain": ("Гремит цепь", "A chain rattles"),
    "fx.wail": ("Воет Хор", "The Choir wails"),
    "fx.goo": ("Чавкает студень", "Jelly squelches"),
    "fx.goo_small": ("Шлёпает капля студня", "A blob of jelly splats"),
    "fx.surge": ("Нарастает сила", "Power surges"),
    "fx.fade": ("Сила угасает", "Power fades"),
    "fx.hum": ("Гудит сила", "Power hums"),
    "fx.rift": ("Рвётся пространство", "Space tears"),
    "fx.blink": ("Хлопок перемещения", "A blink pops"),
    "fx.socket": ("Камень встаёт на место", "A stone locks in place"),
    "fx.gust": ("Дует порыв", "A gust blows"),
    "fx.flame": ("Вспыхивает пламя", "Flame flares"),
    "fx.hurl": ("Летит бросок", "Something is hurled"),
    "fx.stick": ("Остриё вонзается", "A point strikes home"),
    "fx.ratchet": ("Щёлкает механизм", "A ratchet clicks"),
    "fx.heart": ("Бьётся сердце", "A heart beats"),
    "fx.drone": ("Тянется низкая нота", "A low note drones"),
    "fx.horn": ("Трубит рог", "A horn sounds"),
    "fx.spell": ("Шелестят чары", "A spell rustles"),
    "fx.splash": ("Плеск", "Splash"),
    "fx.bubbles": ("Бурлят пузыри", "Bubbles churn"),
    "fx.rubble": ("Сыплется камень", "Stone crumbles"),
    "fx.chime": ("Отзывается кристалл", "A crystal answers"),
    "fx.toll": ("Бьёт большой колокол", "A great bell tolls"),
    "fx.rush": ("Срывается порыв ветра", "A gust breaks loose"),
    "weapon.swing": None,
    "weapon.swing_heavy": None,
    "weapon.swing_pierce": None,
    "weapon.whip": None,
    "weapon.chain": None,
    "fx.boss_death": ("Могучее существо гибнет", "Mighty creature perishes"),
    "entity.mossback.ambient": ("Мохоспин мычит", "Mossback hums"),
    "entity.mossback.hurt": ("Мохоспин ранен", "Mossback hurts"),
    "entity.mossback.death": ("Мохоспин гибнет", "Mossback dies"),
    "entity.mossback.bellow": ("Мохоспин трубит", "Mossback trumpets"),
    "entity.mossback.graze": ("Мохоспин щиплет мох", "Mossback grazes"),
    "entity.mossback.shear": ("Садик Мохоспина срезан", "Mossback sheared"),
    "entity.mossback.step": ("Шаги", "Footsteps"),
    "entity.veil_stalker.ambient": ("Ловчий стрекочет", "Veil Stalker chitters"),
    "entity.veil_stalker.hurt": ("Ловчий ранен", "Veil Stalker hurts"),
    "entity.veil_stalker.death": ("Ловчий гибнет", "Veil Stalker dies"),
    "entity.veil_stalker.climb": ("Ловчий карабкается", "Veil Stalker climbs"),
    "entity.veil_stalker.drop": ("Ловчий срывается сверху", "Veil Stalker drops"),
    "entity.veil_stalker.veil": ("Ловчий растворяется", "Veil Stalker vanishes"),
    "entity.prism_jelly.ambient": ("Медуза звенит", "Prism Jelly chimes"),
    "entity.prism_jelly.hurt": ("Медуза ранена", "Prism Jelly hurts"),
    "entity.prism_jelly.death": ("Медуза разбивается", "Prism Jelly shatters"),
    "entity.prism_jelly.charge": ("Медуза копит свет", "Prism Jelly charges"),
    "entity.prism_jelly.shoot": ("Медуза стреляет осколками", "Prism Jelly fires shards"),
    "entity.prism_jelly.pulse": ("Резонанс медузы", "Prism Jelly resonates"),
    "entity.ash_revenant.ambient": ("Ревенант дышит пеплом", "Ash Revenant breathes"),
    "entity.ash_revenant.hurt": ("Ревенант ранен", "Ash Revenant hurts"),
    "entity.ash_revenant.death": ("Ревенант гибнет", "Ash Revenant dies"),
    "entity.ash_revenant.collapse": ("Ревенант рассыпается пеплом", "Ash Revenant crumbles"),
    "entity.ash_revenant.reform": ("Ревенант встаёт из пепла", "Ash Revenant rises again"),
    "entity.ash_revenant.swing": ("Ревенант замахивается", "Ash Revenant swings"),
    "entity.ash_revenant.slash": ("Пламенный клинок рубит", "Flaming blade slashes"),
    "entity.ash_revenant.cleave": ("Земля раскалывается огнём", "Ground splits with fire"),
    "entity.ash_revenant.step": ("Лязг шагов", "Armoured footsteps"),
    "entity.mire_lurker.ambient": ("Тинник квакает", "Mire Lurker croaks"),
    "entity.mire_lurker.hurt": ("Тинник ранен", "Mire Lurker hurts"),
    "entity.mire_lurker.death": ("Тинник гибнет", "Mire Lurker dies"),
    "entity.mire_lurker.bubble": ("Ил пузырится", "Silt bubbles"),
    "entity.mire_lurker.submerge": ("Тинник зарывается", "Mire Lurker burrows"),
    "entity.mire_lurker.emerge": ("Тинник выскакивает из ила", "Mire Lurker bursts out"),
    "entity.mire_lurker.tongue": ("Тинник выстреливает языком", "Mire Lurker lashes its tongue"),
    "entity.mire_lurker.bite": ("Тинник кусает", "Mire Lurker bites"),
    "entity.mire_lurker.spit": ("Тинник плюётся", "Mire Lurker spits"),
    "entity.mire_lurker.splat": ("Шлепок слизи", "Slime splats"),
    "entity.mire_lurker.step": ("Хлюпающие шаги", "Squelching footsteps"),
    # голоса боссов (п. 4.101)
    "entity.threshold_guardian.ambient": ("Страж гудит камнем", "Guardian rumbles"),
    "entity.threshold_guardian.hurt": ("Страж стонет", "Guardian groans"),
    "entity.threshold_guardian.death": ("Страж рушится", "Guardian crumbles"),
    "entity.threshold_guardian.roar": ("Страж ревёт", "Guardian roars"),
    "entity.threshold_guardian.step": ("Тяжкий шаг Стража", "Guardian stomps"),
    "entity.threshold_sentinel.hurt": ("Привратник трескается", "Gatekeeper cracks"),
    "entity.threshold_sentinel.death": ("Привратник рассыпается", "Gatekeeper shatters"),
    "entity.mother_of_slime.ambient": ("Матерь напевает", "Mother hums a lullaby"),
    "entity.mother_of_slime.hurt": ("Матерь вскрикивает", "Mother gasps"),
    "entity.mother_of_slime.death": ("Матерь тает", "Mother melts away"),
    "entity.mother_of_slime.call": ("Зов Матери", "Mother calls"),
    "entity.mother_of_slime.wail": ("Матерь кричит", "Mother wails"),
    "entity.slime_daughter.ambient": ("Дочь хихикает", "Daughter giggles"),
    "entity.slime_daughter.hurt": ("Дочь взвизгивает", "Daughter yelps"),
    "entity.slime_daughter.death": ("Дочь растекается", "Daughter dissolves"),
    "entity.threshold_guardian.arise": ("Камни складываются в Стража", "Stones assemble into the Guardian"),
    "entity.mother_of_slime.arise": ("Матерь поднимается из лужи", "The Mother rises from the pool"),
    "entity.slime_daughter.arise": ("Дочь выныривает", "A daughter surfaces"),
    "entity.choir_singer.arise": ("Голос сходит со светом", "A voice descends in light"),
    "entity.world_weaver.arise": ("Ткач сплетается из нити", "The Weaver spins out of a thread"),
    "entity.choir_singer.ambient": ("Хор поёт", "Choir sings"),
    "entity.choir_singer.hurt": ("Голос срывается", "Voice breaks"),
    "entity.choir_singer.death": ("Голос гаснет", "Voice fades"),
    "entity.world_weaver.ambient": ("Ткач гудит, нити звенят", "Weaver hums, threads ring"),
    "entity.world_weaver.hurt": ("Рвётся нить", "A thread snaps"),
    "entity.world_weaver.death": ("Ткач распускается", "Weaver unravels"),
    "entity.world_weaver.roar": ("Ткач ревёт", "Weaver roars"),
    "entity.corrupted_beast.pounce": ("Порченый зверь прыгает", "Corrupted beast pounces"),
    "entity.corrupted_beast.howl": ("Порченый зверь воет", "Corrupted beast howls"),
    "entity.whisperer.blink": ("Шепчущий исчезает", "Whisperer vanishes"),
    "entity.whisperer.curse": ("Шепчущий проклинает", "Whisperer curses"),
    "entity.tumor.lash": ("Опухоль хлещет", "Tumor lashes"),
    "entity.tumor.spores": ("Опухоль выбрасывает споры", "Tumor bursts spores"),
    "entity.shardback.burst": ("Друзник стреляет осколками", "Shardback bursts shards"),
    "entity.storm_wisp.nova": ("Грозовик разряжается", "Storm wisp discharges"),
    "entity.grove_keeper.root": ("Хранитель пускает корни", "Grove keeper takes root"),
    "entity.void_ray.pulse": ("Скат обрушивает волну", "Void ray pulses"),
    # звери дальних земель (п. 4.102)
    "entity.honey_bruin.ambient": ("Медовик ворчит", "Honey Bruin grumbles"),
    "entity.honey_bruin.hurt": ("Медовик ранен", "Honey Bruin hurts"),
    "entity.honey_bruin.death": ("Медовик гибнет", "Honey Bruin dies"),
    "entity.honey_bruin.step": ("Тяжёлые шаги", "Heavy footsteps"),
    "entity.honey_bruin.roar": ("Медовик ревёт", "Honey Bruin roars"),
    "entity.honey_bruin.growl": ("Медовик рычит", "Honey Bruin growls"),
    "entity.honey_bruin.swipe": ("Медовик бьёт лапой", "Honey Bruin swipes"),
    "entity.honey_bruin.throw": ("Медовик швыряет мёд", "Honey Bruin hurls honey"),
    "entity.honey_bruin.splat": ("Шлепок мёда", "Honey splats"),
    "entity.honey_bruin.sniff": ("Медовик принюхивается", "Honey Bruin sniffs"),
    "entity.honey_bruin.lick": ("Медовик лакомится", "Honey Bruin licks honey"),
    "entity.honey_bruin.content": ("Медовик довольно урчит", "Honey Bruin rumbles happily"),
    "entity.sun_scarab.ambient": ("Скарабей стрекочет", "Sun Scarab chitters"),
    "entity.sun_scarab.hurt": ("Скарабей ранен", "Sun Scarab hurts"),
    "entity.sun_scarab.death": ("Скарабей гибнет", "Sun Scarab dies"),
    "entity.sun_scarab.step": ("Цокот лапок", "Clicking legs"),
    "entity.sun_scarab.sleep": ("Скарабей дремлет", "Sun Scarab dozes"),
    "entity.sun_scarab.buzz": ("Скарабей жужжит", "Sun Scarab buzzes"),
    "entity.sun_scarab.flare": ("Солнечная вспышка", "Sun flares"),
    "entity.sun_scarab.ram": ("Скарабей разгоняется", "Sun Scarab charges"),
    "entity.sun_scarab.ram_hit": ("Удар рогом", "Horn strikes"),
    "entity.frost_stag.ambient": ("Олень тихо трубит", "Frost Stag lows"),
    "entity.frost_stag.hurt": ("Олень ранен", "Frost Stag hurts"),
    "entity.frost_stag.death": ("Олень гибнет", "Frost Stag dies"),
    "entity.frost_stag.step": ("Хруст копыт", "Hooves crunch"),
    "entity.frost_stag.snort": ("Олень фыркает", "Frost Stag snorts"),
    "entity.frost_stag.breath": ("Ледяное дыхание", "Frost breath"),
    "entity.frost_stag.ram": ("Олень бросается", "Frost Stag charges"),
    "entity.frost_stag.ram_hit": ("Удар рогами", "Antlers strike"),
    "entity.mist_heron.ambient": ("Цапля курлычет", "Mist Heron calls"),
    "entity.mist_heron.hurt": ("Цапля ранена", "Mist Heron hurts"),
    "entity.mist_heron.death": ("Цапля гибнет", "Mist Heron dies"),
    "entity.mist_heron.step": ("Шаги цапли", "Heron steps"),
    "entity.mist_heron.wade": ("Плеск шагов", "Wading splashes"),
    "entity.mist_heron.takeoff": ("Цапля взлетает", "Mist Heron takes off"),
    "entity.mist_heron.fish": ("Цапля бьёт клювом", "Mist Heron strikes the water"),
    "entity.mist_heron.content": ("Цапля довольно щебечет", "Mist Heron trills"),
    "entity.mist_heron.bless": ("Благословение цапли", "Heron's blessing"),
    "entity.moon_lynx.ambient": ("Рысь урчит", "Moon Lynx purrs"),
    "entity.moon_lynx.hurt": ("Рысь ранена", "Moon Lynx hurts"),
    "entity.moon_lynx.death": ("Рысь гибнет", "Moon Lynx dies"),
    "entity.moon_lynx.step": ("Мягкие шаги", "Soft paws"),
    "entity.moon_lynx.veil": ("Рысь растворяется во тьме", "Moon Lynx fades"),
    "entity.moon_lynx.hiss": ("Рысь шипит", "Moon Lynx hisses"),
    "entity.moon_lynx.pounce": ("Рысь прыгает", "Moon Lynx pounces"),
    "entity.moon_lynx.swipe": ("Рысь бьёт лапой", "Moon Lynx swipes"),
    "entity.moon_lynx.purr": ("Рысь мурлычет", "Moon Lynx purrs contentedly"),
    "familiar.bond": ("Узы заключены", "A bond is forged"),
    "familiar.level": ("Узы крепнут", "A bond grows stronger"),
    "familiar.order": ("Приказ фамильяру", "Familiar ordered"),
    "familiar.store": ("Фамильяр уходит в кулон", "Familiar enters the charm"),
    "familiar.release": ("Фамильяр выходит из кулона", "Familiar leaves the charm"),
    "block.machine.raise": ("Машина складывается", "Machine assembles"),
    "item.mallet.strike": ("Удар молотка зодчего", "Architect's mallet strikes"),
    "item.mallet.dull": ("Глухой удар молотка", "Mallet thuds"),
    "item.mallet.ghost": ("Чертёж проступает", "Plan appears"),
    "item.mallet.ready": ("Постройка готова", "Structure is complete"),
    "block.mill.roll": ("Жернова мелют", "Millstones grind"),
    "block.mill.done": ("Помол высыпается", "Grist pours out"),
    "block.furnace.roar": ("Горн гудит", "Furnace roars"),
    "block.furnace.bellows": ("Мехи вздыхают", "Bellows sigh"),
    "block.furnace.done": ("Плавка готова", "Smelt is done"),
    "block.stand.work": ("Стан собирает", "Assembly stand works"),
    "block.stand.done": ("Вещь собрана", "Item is assembled"),
    "block.reel.pull": ("Катушка разматывается", "Reel unwinds"),
    "block.reel.link": ("Нить натянута", "Thread is stretched"),
    "block.caller.hum": ("Рудный зов гудит в породе", "Ore caller hums into the rock"),
    "block.caller.done": ("Глыба руды вышла наверх", "Ore boulder rises"),
    "block.essence_flower.bloom": ("Эссенцвет раскрывается", "Essence flower blooms"),
    "block.essence_flower.sprout": ("Росток пробивается", "Sprout breaks the soil"),
    "block.essence_flower.brush": ("Кисть берёт пыльцу", "Brush takes pollen"),
    "block.essence_flower.harvest": ("Кристаллы сняты с цветка", "Crystals picked from a flower"),
    "block.greenhouse_sun.light": ("Солнце теплицы разгорается", "Greenhouse sun kindles"),
    "block.greenhouse_sun.fade": ("Солнце теплицы гаснет", "Greenhouse sun fades"),
    "block.reaper.hum": ("Серпы жнеца кружат", "Reaper's sickles circle"),
    "block.reaper.cut": ("Серп срезает стебель", "Sickle cuts a stem"),
    "block.reaper.sow": ("Семя ложится в землю", "Seed goes into the soil"),
    "block.gate.raise": ("Арка собирается по камню", "Gate stones rise"),
    "block.gate.stone": ("Камень встаёт на место", "Stone settles"),
    "block.gate.rune": ("Руна загорается", "Rune lights up"),
    "block.gate.open": ("Врата открываются", "Gate opens"),
    "block.gate.close": ("Врата закрываются", "Gate closes"),
    "block.gate.link": ("Врата связаны", "Gates are linked"),
    "block.gate.travel": ("Шаг сквозь врата", "Someone steps through a gate"),
    "block.gate.hum": ("Врата гудят", "Gate hums"),
    "block.tower_heart.wake": ("Сердце башни просыпается", "Tower heart awakens"),
    "block.tower_heart.hum": ("Сердце башни бьётся", "Tower heart beats"),
    "entity.wandering_arcanist.ambient": ("Арканист бормочет", "Wandering Arcanist mutters"),
    "entity.wandering_arcanist.yes": ("Арканист соглашается", "Wandering Arcanist agrees"),
    "entity.wandering_arcanist.no": ("Арканист отказывает", "Wandering Arcanist refuses"),
    "entity.wandering_arcanist.hurt": ("Арканист вскрикивает", "Wandering Arcanist cries out"),
    "entity.wandering_arcanist.blink": ("Арканист исчезает", "Wandering Arcanist vanishes"),
    "entity.living_tome.ambient": ("Том шелестит", "Living Tome rustles"),
    "entity.living_tome.page": ("Страницы листаются", "Pages turn"),
    "entity.living_tome.bite": ("Том захлопывается", "Living Tome snaps shut"),
    "entity.living_tome.hurt": ("Рвётся бумага", "Paper tears"),
    "entity.living_tome.death": ("Том рассыпается", "Living Tome falls apart"),
    "event.ether_storm": ("Небо гудит", "The sky hums"),
    "event.ether_storm.loop": None,
    "event.ether_storm.bolt": ("Бьёт эфирная молния", "Ether lightning strikes"),
    "event.starfall": ("Звёзды срываются с неба", "Stars tear loose"),
    "event.starfall.whistle": ("Звезда падает", "A star falls"),
    "event.starfall.impact": ("Звезда бьёт о землю", "A star hits the ground"),
    "event.crimson_night": ("Восходит красная луна", "A red moon rises"),
    "event.crimson_night.loop": None,
    "event.crimson_night.wave": ("Трубят порченые", "The corrupted sound their horns"),
    "event.crimson_night.wave_done": ("Волна отбита", "The wave is broken"),
    "event.crimson_night.drain": ("Из сердца тянут силу", "The heart is being drained"),
    "event.crimson_night.lost": ("Сердце башни гаснет", "The tower heart goes dark"),
    "event.crimson_night.won": ("Башня выстояла", "The tower stands"),
    "block.fallen_star.cool": ("Звезда остывает", "A star cools down"),
    "item.storm_bottle.fill": ("Бурю ловят в бутылку", "A storm is bottled"),
    "item.storm_bottle.open": ("Буря вырывается", "A storm breaks free"),
    "item.crimson_horn.blow": ("Трубит Багровый рог", "The Crimson Horn sounds"),
    "fate.weave": ("Судьбу перевязывают", "Fate is tied anew"),
    "fate.needle": ("Игла бьёт в пол", "A needle strikes"),
    "fate.tether": ("Натягивается нить", "A thread draws taut"),
    "fate.pull": ("Нить дёргает", "The thread yanks"),
    "fate.snap": ("Нить лопается", "The thread snaps"),
    "fate.glance": ("Удар вязнет в коконе", "A blow sinks into the cocoon"),
    "fate.cocoon": ("Сматывается кокон", "A cocoon winds shut"),
    "fate.break": ("Кокон рвётся", "The cocoon tears"),
    "fate.echo": ("Удар повторяется", "The blow echoes"),
    "fate.win": ("Узел распускается", "The knot comes undone"),
    "fate.sew": ("Нить вшивают", "A thread is sewn"),
    "abyss.pull": ("Бездна затягивает", "The abyss pulls"),
    "abyss.fall": ("Падение на этаж", "Landing on a floor"),
    "abyss.turn": ("Обод колодца поворачивается", "The well's rim turns"),
    "abyss.home": ("Нить выводит домой", "The thread leads home"),
    "abyss.thread": ("Натягивается нить домой", "The thread home draws taut"),
    "abyss.rise": ("Кто-то лезет из-под пола", "Something climbs through the floor"),
    "abyss.seal_wake": ("Просыпается печать", "A seal wakes"),
    "abyss.seal_break": ("Печать ломается", "A seal breaks"),
    "abyss.gate_shut": ("Проёмы закрываются", "The doorways shut"),
    "abyss.gate_open": ("Проёмы открываются", "The doorways open"),
    "abyss.hatch": ("Открывается люк", "A hatch opens"),
    "abyss.boon": ("Дар принят", "A boon is taken"),
    "abyss.bolt": ("Молния бьёт со свода", "Lightning strikes from the vault"),
    "abyss.loop": None,
    "relic.band": ("Кольцо гасит удар", "The band swallows a blow"),
    "relic.tear": ("Слеза лечит", "The tear heals"),
    "relic.spindle": ("Веретено сматывает смерть", "The spindle winds death back"),
    "relic.fork": ("Поёт камертон", "The tuning fork sings"),
    "relic.twist": ("Печать повторяется", "The sigil repeats"),
    # звуки интерфейса — без субтитров, как и у ванильных кнопок
    "ui.click": None,
    "ui.page": None,
    "ui.open": None,
}


def sfx_file(name, v):
    return f"sfx/{name.split('.')[0]}/{name.split('.', 1)[1].replace('.', '_')}{v + 1}"


def bake(job):
    """Один вариант одного звука (в отдельном процессе): синтез, мастеринг, кодирование."""
    ffmpeg, name, v = job
    rng = np.random.default_rng(sum(map(ord, name)) * 7 + v * 131)
    x = SFX[name][0](rng)
    if name.endswith(".loop"):  # п. 4.142: кольцо без стыка — мастеринг трёх оборотов подряд, берём средний
        y = master(np.tile(x, 3), name)[len(x):2 * len(x)]
    else:
        y = master(x, name)
    ring = name.endswith(RINGS)
    encode(ffmpeg, y, OUT / (sfx_file(name, v) + ".ogg"), 5 if ring else SFX_Q, SR if ring else RATE)


def sfx_sounds(ffmpeg, only=()):
    """Пишет звуки SFX, их записи в sounds.json и субтитры в ru_ru/en_us (новые ключи — в конец файла).
    only — префиксы имён: перекодировать только их (записи sounds.json и субтитры пишутся для всех)."""
    assert set(SFX) == set(SUBTITLES), set(SFX) ^ set(SUBTITLES)
    jobs = [(ffmpeg, name, v) for name, (fn, variants) in SFX.items() if not only or name.startswith(tuple(only)) for v in range(variants)]
    if len(jobs) > 12:  # п. 4.129: в три процесса — вся озвучка за пару минут
        with ProcessPoolExecutor(3) as pool:
            list(pool.map(bake, jobs, chunksize=4))
    else:
        for job in jobs:
            bake(job)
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
    only = sys.argv[1:]  # п. 4.101: префиксы звуков (entity.mossback …) — только они, без музыки
    if only and only[0] == "music":  # п. 4.127: музыка краёв и пластинки (дальше — какие; без имён — все)
        songs(ffmpeg, only[1:] or SONGS)
        return
    if only:
        sfx_sounds(ffmpeg, only)
        return
    encode(ffmpeg, wasteland_music(), OUT / "music" / "blight_wasteland.ogg", MUSIC_Q)
    encode(ffmpeg, guardian_music(), OUT / "music" / "threshold_guardian.ogg", MUSIC_Q)
    encode(ffmpeg, mother_music(), OUT / "music" / "mother_of_slime.ogg", MUSIC_Q)
    encode(ffmpeg, choir_music(), OUT / "music" / "silent_choir.ogg", MUSIC_Q)
    encode(ffmpeg, weaver_music(), OUT / "music" / "world_weaver.ogg", MUSIC_Q)
    encode(ffmpeg, hive_music(), OUT / "music" / "hive_queen.ogg", MUSIC_Q)
    encode(ffmpeg, mage_music(), OUT / "music" / "mad_mage.ogg", MUSIC_Q)
    songs(ffmpeg)
    for i in range(3):
        encode(ffmpeg, master(whisper(1740 + i * 7), "entity.whisperer.whisper"), OUT / "entity" / "whisperer" / f"whisper{i + 1}.ogg", SFX_Q)
    for i, pitch in enumerate((1.0, 0.85)):
        encode(ffmpeg, master(heartbeat(1760 + i * 7, pitch), "entity.tumor.pulse"), OUT / "entity" / "tumor" / f"pulse{i + 1}.ogg", SFX_Q)
    sfx_sounds(ffmpeg)


if __name__ == "__main__":
    main()
