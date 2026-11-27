#!/usr/bin/env python3
"""Builds the screen saver's UNIQLOCK media from its public sources (the optional "build from sources" path;
the release downloads already include the media).

  1. the archive.org item "uniqlock" (original 960x540 Flash video + sound, swf/contents.xml playlist)
       -> convert_ia.py
  2. clips that item lacks, from Uniqlock Rewind (github.com/MegaJerk/Uniqlock, assets/videos)
       -> fill_from_rewind.py
  3. season 3 germ mattes (needs numpy) -> germ_matte.py
  4. the UniqloBold clock font (from Uniqlock Rewind's assets/fonts)

Needs ffmpeg + ffprobe on PATH. UNIQLO CALENDAR / WAKE UP are not built here (no public source for them).

usage: python3 fetch_media.py [--dest DIR] [--seasons 1,2,3,4,5,6] [--keep-cache] [--limit N]
  --dest     default: macOS ~/Library/Application Support/UNIQLO SCREENSAVER/media
                      Windows %LOCALAPPDATA%\\UNIQLO SCREENSAVER\\media
  --limit N  only N day/night clips and N hour films per season (quick test)
"""
import argparse, json, os, re, shutil, subprocess, sys, time, urllib.parse, urllib.request
import concurrent.futures as cf
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
IA = 'https://archive.org'
REWIND = 'MegaJerk/Uniqlock'
UA = {'User-Agent': 'uniqlo-screensaver-media-fetch/1.0'}
GERM = [f'5sec{n}' for n in range(71, 84)] + [f'5secN{n}' for n in range(5, 9)]


def default_dest():
    if sys.platform == 'darwin':
        return os.path.expanduser('~/Library/Application Support/UNIQLO SCREENSAVER/media')
    if os.name == 'nt':
        return os.path.join(os.environ.get('LOCALAPPDATA', os.path.expanduser('~')), 'UNIQLO SCREENSAVER', 'media')
    return os.path.expanduser('~/.local/share/uniqlo-screensaver/media')


def get(url, tries=6):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=120) as r:
                return r.read()
        except Exception as e:
            if i == tries - 1: raise
            print(f'  retry {url}: {e}'); time.sleep(3 * (i + 1))


def download(url, dst, size=None):
    if os.path.exists(dst) and (size is None or os.path.getsize(dst) == size): return None
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    try:
        data = get(url)
    except Exception as e:
        return f'{url}: {e}'
    if size is not None and len(data) != size: return f'{url}: got {len(data)} bytes, expected {size}'
    with open(dst + '.part', 'wb') as f: f.write(data)
    os.replace(dst + '.part', dst)
    return None


def fetch_all(jobs, what):
    print(f'downloading {len(jobs)} {what} files...')
    done = 0
    with cf.ThreadPoolExecutor(4) as ex:
        fails = []
        for r in ex.map(lambda j: download(*j), jobs):
            done += 1
            if r: fails.append(r)
            if done % 50 == 0: print(f'  {done}/{len(jobs)}')
    for f in fails: print('  FAILED', f)
    return fails


def run_tool(py, script, *args):
    cmd = [py, '-I', os.path.join(HERE, script)] + list(args)
    print('$', ' '.join(os.path.basename(c) if i < 3 else c for i, c in enumerate(cmd)))
    return subprocess.run(cmd).returncode


def numpy_python(cache):
    """A Python that can import numpy (this one, or a venv in the cache with numpy installed)."""
    if subprocess.run([sys.executable, '-c', 'import numpy'], capture_output=True).returncode == 0: return sys.executable
    venv = os.path.join(cache, 'venv')
    py = os.path.join(venv, 'Scripts' if os.name == 'nt' else 'bin', 'python')
    if not os.path.exists(py):
        print('numpy not found: installing it into', venv)
        if subprocess.run([sys.executable, '-m', 'venv', venv]).returncode != 0: return None
        if subprocess.run([py, '-m', 'pip', 'install', '-q', 'numpy']).returncode != 0: return None
    return py


def height(path):
    r = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=height', '-of', 'csv=p=0', path],
                       capture_output=True, text=True)
    try: return int(r.stdout.strip())
    except ValueError: return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--dest', default=default_dest())
    ap.add_argument('--seasons', default='1,2,3,4,5,6')
    ap.add_argument('--cache', default=None, help='download folder (default: <dest>/../download-cache)')
    ap.add_argument('--keep-cache', action='store_true')
    ap.add_argument('--limit', type=int, default=0)
    a = ap.parse_args()
    seasons = sorted({s.strip() for s in a.seasons.split(',') if s.strip()})
    dest = os.path.abspath(a.dest)
    cache = os.path.abspath(a.cache or os.path.join(os.path.dirname(dest), 'download-cache'))
    out = os.path.join(dest, 'uniqlock')
    for tool in ('ffmpeg', 'ffprobe'):
        if not shutil.which(tool): sys.exit(f'{tool} not found: install ffmpeg first (macOS: brew install ffmpeg; Windows: winget install Gyan.FFmpeg)')
    print('media ->', dest, '| seasons', ','.join(seasons), '| cache', cache)

    # 1. archive.org: playlist, then the files it lists for the chosen seasons
    raw = os.path.join(cache, 'ia')
    meta = json.loads(get(f'{IA}/metadata/uniqlock'))
    sizes = {f['name']: int(f.get('size', 0)) or None for f in meta['files']}
    os.makedirs(os.path.join(raw, 'swf'), exist_ok=True)
    root = ET.fromstring(get(f'{IA}/download/uniqlock/swf/contents.xml'))
    keep, counts, needed_sounds = [], {}, set()
    for it in list(root):
        f = it.get('file')
        if f == 'flv':
            s = it.get('season')
            if s not in seasons: continue
            kind = 'hour' if it.get('type') == 'hour' else it.get('mode')
            n = counts.get((s, kind), 0)
            if a.limit and n >= a.limit: continue
            counts[(s, kind)] = n + 1
            keep.append(it)
        elif f == 'sound':
            keep.append(it)
    for it in list(root): root.remove(it)
    for it in keep: root.append(it)
    ET.ElementTree(root).write(os.path.join(raw, 'swf', 'contents.xml'), encoding='utf-8', xml_declaration=True)
    jobs = []
    for it in keep:
        rel = ('swf/flv/' if it.get('file') == 'flv' else 'swf/sound/') + (it.text or '').strip()
        jobs.append((f'{IA}/download/uniqlock/{urllib.parse.quote(rel)}', os.path.join(raw, rel), sizes.get(rel)))
    fails = fetch_all(jobs, 'archive.org')
    if run_tool(sys.executable, 'convert_ia.py', raw, out) != 0: sys.exit('convert_ia.py failed')

    # 2. Uniqlock Rewind: only the clips the archive.org set lacks
    sha = json.loads(get(f'https://api.github.com/repos/{REWIND}/commits/main'))['sha']
    tree = json.loads(get(f'https://api.github.com/repos/{REWIND}/git/trees/{sha}?recursive=1'))['tree']
    names = {'1': {'Day': '5sec_'}, '2': {'Day': '5sec_', 'Night': '5sec_night_'}, '3': {'Day': '5sec', 'Night': '5secN', 'Hour': 'hour_'},
             '4': {'Day': '5sec_uc4_', 'Night': '5sec_uc4_N'}, '5': {'Day': '5sec_uc5_', 'Night': '5sec_uc5_N'}, '6': {'Day': 'uniqlock6_5sec_'}}
    rw = os.path.join(cache, 'rewind')
    jobs, counts = [], {}
    for t in tree:
        m = re.match(r'assets/videos/Season (\d)/Season \d - (Day|Night|Hour) - (\d+)\.webm$', t['path'])
        if not m or m[1] not in seasons or m[2] not in names[m[1]]: continue
        if os.path.exists(os.path.join(out, f'season{m[1]}', names[m[1]][m[2]] + str(int(m[3])) + '.mp4')): continue
        n = counts.get((m[1], m[2]), 0)
        if a.limit and n >= a.limit: continue
        counts[(m[1], m[2])] = n + 1
        jobs.append((f'https://raw.githubusercontent.com/{REWIND}/{sha}/{urllib.parse.quote(t["path"])}', os.path.join(rw, t['path']), t.get('size')))
    fails += fetch_all(jobs, 'Uniqlock Rewind')
    os.makedirs(os.path.join(rw, 'assets', 'videos'), exist_ok=True)
    if run_tool(sys.executable, 'fill_from_rewind.py', rw, out) != 0: sys.exit('fill_from_rewind.py failed')

    # 3. season 3 germ mattes: the germ clips converted from Rewind are still plain 960x540
    man_path = os.path.join(out, 'uniqlock.json')
    man = json.load(open(man_path))
    if '3' in man['seasons']:
        s3 = os.path.join(out, 'season3')
        todo = [n for n in GERM if os.path.exists(os.path.join(s3, n + '.mp4')) and height(os.path.join(s3, n + '.mp4')) == 540]
        if todo:
            py = numpy_python(cache)
            if py:
                src = os.path.join(cache, 'season3_germ'); os.makedirs(src, exist_ok=True)
                for n in todo: shutil.copy2(os.path.join(s3, n + '.mp4'), os.path.join(src, n + '.mp4'))
                run_tool(py, 'germ_matte.py', s3, src)
            else:
                print('numpy unavailable: season 3 germs keep their original black colour')
        man['seasons']['3']['germ'] = [n for n in GERM if os.path.exists(os.path.join(s3, n + '.mp4')) and height(os.path.join(s3, n + '.mp4')) == 1080]
        json.dump(man, open(man_path, 'w'), indent=1)

    # 4. the clock font
    font = os.path.join(dest, 'fonts', 'UniqloBold.ttf')
    r = download(f'https://raw.githubusercontent.com/{REWIND}/{sha}/assets/fonts/7_UniqloBold.ttf', font)
    if r: fails.append(r)

    if not a.keep_cache and not fails: shutil.rmtree(cache, ignore_errors=True)
    for s, se in sorted(man['seasons'].items()):
        print(f'season {s}: {len(se["day"])} day, {len(se["night"])} night, {len(se.get("midnight", []))} midnight, '
              f'{len(se["hour"])} hour films, {len(se.get("germ", []))} germ')
    if fails:
        print(f'{len(fails)} downloads failed; run again to retry (finished files are kept)')
        sys.exit(1)
    print('done:', dest)


if __name__ == '__main__':
    main()
