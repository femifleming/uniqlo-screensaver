# Converts downloaded UNIQLOCK FLV/SWF into the app's media/uniqlock layout. Idempotent.
import sys, os, re, subprocess, glob
raw, out = sys.argv[1], sys.argv[2]
def kind(name):
    if 'hour' in name: return 'hour'
    if 'night' in name or re.search(r'_N\d+$', name): return 'night'
    return 'day'
def run(args):
    subprocess.run(['ffmpeg', '-nostdin', '-loglevel', 'error', '-y'] + args, check=False)
def mp3(src, dst):
    # SWF sound files hold the mp3 either as the 2nd audio stream (after a pcm stub) or the only one
    probe = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'a', '-show_entries', 'stream=codec_name', '-of', 'csv=p=0', src], capture_output=True, text=True).stdout.split()
    idx = probe.index('mp3') if 'mp3' in probe else 0
    run(['-i', src, '-map', f'0:a:{idx}', '-c:a', 'copy', dst])
jobs = []
for season, srcs, small in [(1, ['season1'], False), (2, ['season2', 'jpclock'], False),
                            (3, ['small/season3'], True), (4, ['small/season4'], True),
                            (5, ['small/season5'], True), (6, ['small/season6'], True)]:
    for src in srcs:
        for f in sorted(glob.glob(os.path.join(raw, src, '*.flv'))):
            name = os.path.splitext(os.path.basename(f))[0]
            k = kind(name)
            if k == 'hour': name = re.sub(r'^hour_(uc\d_)?', 'hour_', name)
            dst = os.path.join(out, f'season{season}', k, name + '.mp4')
            jobs.append((f, dst, small))
# seasons 1-2: fill gaps in the full-size set with the small web versions
have = {os.path.basename(d) for _, d, _ in jobs}
for season in (1, 2):
    for f in sorted(glob.glob(os.path.join(raw, f'small/season{season}', '*.flv'))):
        name = os.path.splitext(os.path.basename(f))[0]
        k = kind(name)
        if k == 'hour': name = re.sub(r'^hour_(uc\d_)?', 'hour_', name)
        if name + '.mp4' in have: continue
        jobs.append((f, os.path.join(out, f'season{season}', k, name + '.mp4'), True))
for f, dst, small in jobs:
    if os.path.exists(dst): continue
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    vf = 'format=yuv420p'
    if small: vf = 'scale=640:360:flags=lanczos,unsharp=5:5:0.5,format=yuv420p'
    run(['-i', f, '-vf', vf, '-c:v', 'libx264', '-crf', '20', '-preset', 'slow', '-tag:v', 'avc1', '-an', '-movflags', '+faststart', dst])
# music
sounds = [(1, 'season1/sound/sound.swf', 'sound'),] + \
         [(2, f'season2/sound/sound_{i}.swf', f'sound_{i}') for i in range(5)]
for season, src, name in sounds:
    p = os.path.join(raw, src); dst = os.path.join(out, f'season{season}', 'sound', name + '.mp3')
    if os.path.exists(p) and not os.path.exists(dst):
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        mp3(p, dst)
# shared UNIQLOCK sounds (used by the web/blog versions of every season) -> seasons 3-6
for p in sorted(glob.glob(os.path.join(raw, 'swf/sound/sound[0-9]*.swf'))):
    dst = os.path.join(out, 'shared_sound', os.path.basename(p)[:-4] + '.mp3')
    if not os.path.exists(dst):
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        mp3(p, dst)
for d in sorted(p for p in glob.glob(os.path.join(out, '*', '*')) if os.path.isdir(p)):
    print(len(os.listdir(d)), os.path.relpath(d, out))
