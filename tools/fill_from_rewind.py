# Fills the gaps in media/uniqlock from Uniqlock Rewind (github.com/MegaJerk/Uniqlock, assets/videos):
# clips the archive.org set lacks (season 1 #41/#44, season 3 day #49/#71-83, night #5-8, hour films 0-23),
# and splits season 5's midnight clips (MN) out of night. Rewind numbers its clips like the originals.
# usage: python3 -I fill_from_rewind.py <Uniqlock checkout> <media/uniqlock>
import sys, os, re, json, subprocess, concurrent.futures as cf
rw, out = sys.argv[1], sys.argv[2]
man = json.load(open(os.path.join(out, 'uniqlock.json')))
# our file prefix per season and kind -> Rewind kind
names = {'1': {'Day': '5sec_'}, '2': {'Day': '5sec_', 'Night': '5sec_night_'}, '3': {'Day': '5sec', 'Night': '5secN', 'Hour': 'hour_'},
         '4': {'Day': '5sec_uc4_', 'Night': '5sec_uc4_N'}, '5': {'Day': '5sec_uc5_', 'Night': '5sec_uc5_N'}, '6': {'Day': 'uniqlock6_5sec_'}}
jobs = []
for s, kinds in names.items():
    d = os.path.join(rw, 'assets/videos', f'Season {s}')
    if not os.path.isdir(d) or s not in man['seasons']: continue   # season not downloaded
    se = man['seasons'][s]
    for f in sorted(os.listdir(d)):
        m = re.match(rf'Season {s} - (Day|Night|Hour) - (\d+)\.webm$', f)
        if not m or m[1] not in kinds: continue
        n = int(m[2]); name = kinds[m[1]] + str(n)
        if os.path.exists(os.path.join(out, f'season{s}', name + '.mp4')): continue
        jobs.append((os.path.join(d, f), os.path.join(out, f'season{s}', name + '.mp4')))
        if m[1] == 'Hour': se['hour'][str(n)] = name
        else: se[m[1].lower()].append(name)

def conv(j):
    src, dst = j; tmp = dst + '.tmp.mp4'
    subprocess.run(['ffmpeg', '-nostdin', '-loglevel', 'error', '-y', '-i', src, '-vf', 'scale=960:540:flags=lanczos,format=yuv420p',
                    '-c:v', 'libx264', '-crf', '18', '-preset', 'slow', '-tag:v', 'avc1', '-an', '-movflags', '+faststart', tmp])
    if os.path.exists(tmp) and os.path.getsize(tmp) > 0: os.replace(tmp, dst); return None
    return src
with cf.ThreadPoolExecutor(os.cpu_count() or 4) as ex: fails = [r for r in ex.map(conv, jobs) if r]

key = lambda n: int(re.sub(r'\D', '', n.split('_')[-1]) or 0)
for s, se in man['seasons'].items():
    se.pop('music', None)
    se['midnight'] = [n for n in se['night'] if '_MN' in n]
    se['night'] = sorted((n for n in se['night'] if '_MN' not in n), key=key)
    se['day'] = sorted(se['day'], key=key)
json.dump(man, open(os.path.join(out, 'uniqlock.json'), 'w'), indent=1)
for s, se in sorted(man['seasons'].items()):
    print('season', s, len(se['day']), 'day', len(se['night']), 'night', len(se['midnight']), 'midnight', len(se['hour']), 'hours')
print('converted', len(jobs) - len(fails), 'failed', fails)
# Afterwards: keep the germ clips' originals in ../source/season3_germ, run germ_matte.py, and list them under
# seasons["3"]["germ"] in uniqlock.json (the player paints their germs in the hour colour).
