# Builds media/uniqlock from the archive.org "uniqlock" item (original 960x540 Flash files)
# usage: python3 -I convert_ia.py <ia_download_root> <media/uniqlock_out> [old media/uniqlock for season 1/2 music]
# Layout: season{n}/{clip}.mp4, sound/{name}.mp3, uniqlock.json (manifest from swf/contents.xml)
import sys, os, re, json, shutil, subprocess, concurrent.futures as cf
import xml.etree.ElementTree as ET
raw, out = sys.argv[1], sys.argv[2]
old = sys.argv[3] if len(sys.argv) > 3 else None

def ff(args): return subprocess.run(['ffmpeg', '-nostdin', '-loglevel', 'error', '-y'] + args).returncode

def mp3(src, dst):
    probe = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'a', '-show_entries', 'stream=codec_name',
                            '-of', 'csv=p=0', src], capture_output=True, text=True).stdout.split()
    idx = probe.index('mp3') if 'mp3' in probe else 0
    ff(['-i', src, '-map', f'0:a:{idx}', '-c:a', 'copy', dst])

root = ET.parse(os.path.join(raw, 'swf/contents.xml')).getroot()
seasons, sounds, jobs = {}, {'day': [], 'night': [], 'hourDay': [], 'hourNight': []}, set()
for it in root:
    f, path = it.get('file'), (it.text or '').strip()
    if f == 'sound':
        name = path[:-4]
        key = ('hour' + it.get('mode').capitalize()) if it.get('type') == 'hour' else it.get('mode')
        sounds[key].append(name)
        jobs.add(('snd', os.path.join(raw, 'swf/sound', path), os.path.join(out, 'sound', name + '.mp3')))
    elif f == 'flv':
        s = it.get('season'); name = os.path.basename(path)[:-4]
        se = seasons.setdefault(s, {'day': [], 'night': [], 'hour': {}})
        if it.get('type') == 'hour': se['hour'][it.get('hour')] = name
        else: se[it.get('mode')].append(name)
        jobs.add(('vid', os.path.join(raw, 'swf/flv', path), os.path.join(out, 'season' + s, name + '.mp4')))

def run(j):
    kind, src, dst = j
    if os.path.exists(dst): return None
    if not os.path.exists(src): return src
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    tmp = dst + '.tmp.' + ('mp3' if kind == 'snd' else 'mp4')
    if kind == 'snd': mp3(src, tmp)
    else:
        # VP6 alpha: composite onto white (the UNIQLOCK stage colour)
        ff(['-i', src, '-filter_complex', 'color=white:s=960x540,format=yuv420p[bg];[0:v]scale=960:540:flags=lanczos[fg];[bg][fg]overlay=shortest=1,format=yuv420p',
            '-c:v', 'libx264', '-crf', '18', '-preset', 'slow', '-tag:v', 'avc1', '-an', '-movflags', '+faststart', tmp])
    if os.path.exists(tmp) and os.path.getsize(tmp) > 0: os.replace(tmp, dst); return None
    return src

with cf.ThreadPoolExecutor(os.cpu_count() or 4) as ex:
    fails = [r for r in ex.map(run, sorted(jobs)) if r]

# keep season 1/2's own soundtrack (from the original season sites) if available
own = {}
if old:
    for s in ('1', '2'):
        d = os.path.join(old, f'season{s}', 'sound')
        if os.path.isdir(d):
            nd = os.path.join(out, f'season{s}', 'sound'); os.makedirs(nd, exist_ok=True)
            names = sorted(n for n in os.listdir(d) if n.endswith('.mp3'))
            for n in names: shutil.copy2(os.path.join(d, n), os.path.join(nd, n))
            own[s] = [f'season{s}/sound/' + n[:-4] for n in names]

ok = lambda rel: os.path.exists(os.path.join(out, rel + '.mp4'))
for s, se in seasons.items():
    se['day'] = [n for n in se['day'] if ok(f'season{s}/{n}')]
    se['night'] = [n for n in se['night'] if ok(f'season{s}/{n}')]
    se['hour'] = {h: n for h, n in se['hour'].items() if ok(f'season{s}/{n}')}
    se['music'] = own.get(s, [])
json.dump({'seasons': seasons, 'sounds': sounds}, open(os.path.join(out, 'uniqlock.json'), 'w'), indent=1)
for s in sorted(seasons): print('season', s, len(seasons[s]['day']), 'day', len(seasons[s]['night']), 'night', len(seasons[s]['hour']), 'hours')
print('sounds', {k: len(v) for k, v in sounds.items()}, 'failed', fails)
