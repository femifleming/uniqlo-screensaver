# Season 3 "germ" clips: the original Flash painted the little black creatures in the clock's colour for the hour.
# This bakes a germ matte under each germ clip (a 960x1080 video: picture on top, matte below);
# the player then adds matte * hour colour to the picture (Uniqlock.swift).
# Day clips (71-83): the germs are the only near-black things, so they are keyed directly.
# Night clips (N5-N8) are dark all over: there the germs are found by comparing with their germ-free twin.
# usage: python3 -I germ_matte.py <media/uniqlock/season3> <originals dir (germ clips as converted from Rewind)>
import sys, os, subprocess, numpy as np
d, src = sys.argv[1], sys.argv[2]
W, H = 960, 540
DAY = {f'5sec{n}': None for n in range(71, 84)}
NIGHT = {'5secN5': ('5secN4', 1), '5secN6': ('5secN1', -2), '5secN7': ('5secN2', 1), '5secN8': ('5secN3', 0)}  # twin, frame offset @24fps

def read(path, fps=None):
    vf = (f'fps={fps},' if fps else '') + f'scale={W}:{H}'
    b = subprocess.run(['ffmpeg', '-nostdin', '-v', 'error', '-i', path, '-vf', vf, '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], capture_output=True).stdout
    return np.frombuffer(b, np.uint8).reshape(-1, H, W, 3)

def shift_max(a, r):            # binary dilation by r px (square)
    out = a.copy()
    for dy in range(-r, r + 1):
        for dx in range(-r, r + 1):
            out |= np.roll(np.roll(a, dy, 0), dx, 1)
    return out

def shift_min(a, r): return ~shift_max(~a, r)

def blur(m):                    # 3x3 box
    acc = np.zeros_like(m)
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1): acc += np.roll(np.roll(m, dy, 0), dx, 1)
    return acc / 9

def matte(g, twin=None):
    mx = g.max(axis=2).astype(np.float32) / 255
    core = mx <= 0.07
    if twin is not None:          # night: only where the twin (no germs) is clearly brighter
        tmx = twin.max(axis=2).astype(np.float32) / 255
        core &= (tmx - mx) > 0.035
        # keep only solid blobs (germ bodies), then grow them back inside the key so their thin legs stay;
        # thin lines left by tiny misalignments with the twin (shelf edges) have no body and go
        seed = shift_max(shift_min(core, 4), 4) & core
        for _ in range(12): seed = shift_max(seed, 1) & core
        core = seed
    near = shift_max(core, 2)
    ramp = np.clip((0.32 - mx) / (0.32 - 0.07), 0, 1)  # antialiased edge: how much of the pixel is germ
    m = np.where(core, 1.0, np.where(near, ramp, 0.0))
    return blur(m.astype(np.float32))

for name in list(DAY) + list(NIGHT):
    g_path = os.path.join(src, name + '.mp4')
    if not os.path.exists(g_path): continue          # not downloaded (or already done)
    T = None
    if name in NIGHT:
        tw, off = NIGHT[name]
        if not os.path.exists(os.path.join(d, tw + '.mp4')): print(f'{name}: no twin {tw}, skipped'); continue
        T = read(os.path.join(d, tw + '.mp4'), fps=24)
    G = read(g_path)
    out = os.path.join(d, name + '.mp4.tmp.mp4')
    enc = subprocess.Popen(['ffmpeg', '-nostdin', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W}x{H*2}', '-r', '24', '-i', '-',
                            '-c:v', 'libx264', '-crf', '16', '-preset', 'slow', '-pix_fmt', 'yuv420p', '-tag:v', 'avc1', '-movflags', '+faststart', out],
                           stdin=subprocess.PIPE)
    cover = []
    for i, g in enumerate(G):
        t = None
        if T is not None:   # the twin frame that matches best near the expected one
            cands = [min(max(i + off + k, 0), len(T) - 1) for k in (-2, -1, 0, 1, 2)]
            small = lambda a: a[::8, ::8].astype(np.int16)
            j = min(cands, key=lambda c: np.abs(small(T[c]) - small(g)).mean())
            t = T[j]
        m = matte(g, t)
        cover.append(float((m > 0.5).mean()))
        mm = (np.power(m, 1 / 2.2) * 255).astype(np.uint8)     # stored gamma-encoded: the player reads it in linear light
        enc.stdin.write(np.concatenate([g, np.repeat(mm[:, :, None], 3, 2)], 0).tobytes())
    enc.stdin.close(); enc.wait()
    os.replace(out, os.path.join(d, name + '.mp4'))
    print(f'{name}: {len(G)} frames, germs cover up to {max(cover)*100:.1f}% of the picture')
