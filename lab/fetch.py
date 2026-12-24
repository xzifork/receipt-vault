"""Downloads shard I of N of the public photos named in ids.txt (and urls.txt) into the folder OUT."""
import io, os, subprocess, sys, tarfile, threading, urllib.request, zipfile, concurrent.futures as cf
i, n, out = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3]
here = os.path.dirname(os.path.abspath(__file__))
ids = [x for x in open(here + '/ids.txt').read().split('\n') if x][i::n]
os.makedirs(out, exist_ok=True)
name = lambda f: f.replace('/', '__')
def curl(url, to): subprocess.run(['curl', '-sSL', '--retry', '4', '-o', to, url], check=True)
def of(p): return {f for f in ids if f.startswith(p)}
H = 'https://huggingface.co/datasets/'
def wild():
    w = of('image_files/')
    if not w: return
    curl('https://download.openmmlab.com/mmocr/data/wildreceipt.tar', 'w.tar')
    t = tarfile.open('w.tar')
    for m in t:
        f = m.name.split('wildreceipt/')[-1]
        if f in w: open(f'{out}/{name(f)}', 'wb').write(t.extractfile(m).read())
def ee():
    if not of('ee/'): return
    curl('https://expressexpense.com/large-receipt-image-dataset-SRD.zip', 'e.zip')
    z = zipfile.ZipFile('e.zip'); w = {f.split('/')[-1]: f for f in of('ee/')}
    for m in z.namelist():
        b = m.split('/')[-1]
        if b in w and 'MACOSX' not in m: open(f'{out}/{name(w[b])}', 'wb').write(z.read(m))
def dj():
    if not of('dj/'): return
    import pyarrow.parquet as pq
    curl(H + 'docjay131/receipts-ocr-dataset/resolve/main/data/train-00000-of-00001.parquet', 'd.parquet')
    t = pq.read_table('d.parquet'); w = of('dj/')
    c = next(c for c in t.column_names if 'image' in c.lower())
    for k, r in enumerate(t.column(c).to_pylist()):
        f = f'dj/img/{k}.jpg'
        if f in w: open(f'{out}/{name(f)}', 'wb').write(r['bytes'])
class R(io.RawIOBase):
    U = H + 'T0rl/ReceiptBench/resolve/main/ReceiptBench_image_v1.zip'; SIZE = 5179804161
    def __init__(s): s.p = 0; s.buf = b''; s.o = -1
    def seekable(s): return True
    def readable(s): return True
    def tell(s): return s.p
    def seek(s, o, w=0): s.p = o if w == 0 else s.p + o if w == 1 else s.SIZE + o; return s.p
    def read(s, n=-1):
        if n < 0: n = s.SIZE - s.p
        if n == 0: return b''
        if not (s.o <= s.p and s.p + n <= s.o + len(s.buf)):
            e = min(s.SIZE, s.p + max(n, 1 << 18))
            for k in range(5):
                try:
                    q = urllib.request.Request(s.U, headers={'Range': 'bytes=%d-%d' % (s.p, e - 1)})
                    s.buf = urllib.request.urlopen(q, timeout=60).read(); s.o = s.p; break
                except Exception:
                    if k == 4: raise
        b = s.buf[s.p - s.o:s.p - s.o + n]; s.p += len(b); return b
def rb():
    w = {os.path.splitext(f.split('/')[-1])[0]: f for f in of('rb/')}
    z = zipfile.ZipFile(R())
    for m in z.infolist():
        k = os.path.splitext(m.filename.split('/')[-1])[0]
        if k in w and 'MACOSX' not in m.filename: open(f'{out}/{name(w[k])}', 'wb').write(z.read(m))
def urls():
    p = here + '/urls.txt'
    if not os.path.exists(p): return
    for l in [x for x in open(p).read().split('\n') if x][i::n]:
        f, u = l.split('\t')
        try:
            subprocess.run(['curl', '-fsSL', '--retry', '3', '-m', '90', '-o', 'x', u], check=True)
            if u.lower().endswith('.pdf'):
                subprocess.run(['pdftoppm', '-jpeg', '-r', '200', '-l', '1', '-singlefile', '-scale-to', '3000', 'x', 'y'], check=True)
                os.replace('y.jpg', f'{out}/{f}')
            elif u.lower().endswith(('.tif', '.tiff')):
                from PIL import Image
                Image.open('x').convert('RGB').save(f'{out}/{f}', quality=92)
            else: os.replace('x', f'{out}/{f}')
        except Exception as e: print(f, e)
with cf.ThreadPoolExecutor(5) as p:
    for g, r in [(g, p.submit(g)) for g in (wild, ee, dj, rb, urls)]:
        try: r.result()
        except Exception as e: print(g.__name__, 'FAILED', repr(e))
print(len(os.listdir(out)), 'of', len(ids))
