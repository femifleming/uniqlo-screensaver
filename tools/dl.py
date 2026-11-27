import sys, os, re, time, urllib.request, concurrent.futures as cf
cdx, out = sys.argv[1], sys.argv[2]
want = re.compile(r'(uniqlock/season[12]/clock/(flv/web/.*\.flv|sound/.*\.swf)|uniqlock/clock/(flv/web/.*\.flv|sound/.*\.swf)|uniqlock/swf/flv_blog_small/season\d/.*\.flv|uniqlock/swf/sound/.*\.swf)$')
jobs = {}
for line in open(cdx):
    p = line.split()
    if len(p) < 7 or p[4] != '200': continue
    url = p[2].replace(':80/', '/')
    m = want.search(url)
    if not m: continue
    rel = re.sub(r'^https?://[^/]+/', '', url).replace('uniqlock/', '', 1)
    rel = rel.replace('swf/flv_blog_small/', 'small/').replace('/clock/flv/web/', '/').replace('/clock/sound/', '/sound/')
    if rel.startswith('clock/'): rel = 'jpclock/' + rel[6:].replace('flv/web/', '').replace('sound/', 'sound/')
    jobs.setdefault(rel, (p[1], url))
def get(item):
    rel, (ts, url) = item
    dst = os.path.join(out, rel)
    if os.path.exists(dst) and os.path.getsize(dst) > 1000: return rel, 'cached'
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    for attempt in range(6):
        try:
            req = urllib.request.Request(f'https://web.archive.org/web/{ts if attempt % 2 == 0 else "2"}id_/{url}', headers={'User-Agent': 'archive-lookup/1.0'})
            data = urllib.request.urlopen(req, timeout=120).read()
            if data[:3] in (b'FLV', b'CWS', b'FWS'):
                open(dst, 'wb').write(data); return rel, 'ok'
        except Exception as e:
            pass
        time.sleep(3 * (attempt + 1))
    return rel, 'FAIL'
with cf.ThreadPoolExecutor(4) as ex:
    res = list(ex.map(get, sorted(jobs.items())))
fails = [r for r, s in res if s == 'FAIL']
print(len(res), 'files,', len(fails), 'failed', fails[:20])
