"""score.py ANSWERS SET OUT [OLD] [-l N]: how many totals, dates and names in OUT (run.sh) are right.

SET is dev or unseen. With OLD, an earlier output, it also counts what got better and worse; -l N lists N of each.
A name is right when it is part of the printed one or the other way round."""
import argparse, json, re

p = argparse.ArgumentParser(); p.add_argument('answers'); p.add_argument('set'); p.add_argument('out')
p.add_argument('old', nargs='?'); p.add_argument('-l', type=int, default=0); a = p.parse_args()
answers = json.load(open(a.answers))
letters = lambda s: re.sub('[^a-z0-9]', '', s.lower())

def read(path):
    photos = {}
    for line in open(path, encoding='utf8').read().split('\n'):
        photo, name, date, date_unsure, total, total_unsure, _ = line.split('\x01')
        x = answers.get(photo)
        if not x or x['set'] != a.set: continue
        right = {}
        if x['total']: right['total'] = bool(total) and any(abs(abs(float(total)) - abs(t)) < .005 for t in x['total'])
        if re.fullmatch(r'\d{4}-\d\d-\d\d', x['date']): right['date'] = date == x['date']
        if x['name']: right['name'] = bool(letters(name)) and (letters(name) in letters(x['name']) or letters(x['name']) in letters(name))
        photos[photo] = dict(values=dict(total=total, date=date, name=name), right=right,
                             sure=dict(total=bool(total) and total_unsure == 'false', date=bool(date) and date_unsure == 'false'))
    return photos

new, old = read(a.out), read(a.old) if a.old else {}
for f in ('total', 'date', 'name'):
    known = {k: v for k, v in new.items() if f in v['right']}; n = sum(v['right'][f] for v in known.values())
    text = f'{f:5} right {n}/{len(known)} {n / max(1, len(known)):.1%}, wrong {sum(bool(v["values"][f]) and not v["right"][f] for v in known.values())}, empty {sum(not v["values"][f] for v in known.values())}'
    if f != 'name':
        sure = [v['right'][f] for v in known.values() if v['sure'][f]]
        text += f'; without "?" right {sum(sure)}/{len(sure)} {sum(sure) / max(1, len(sure)):.1%}'
    print(text)
    if old:
        for label, was in (('better', False), ('worse', True)):
            changed = [k for k in known if k in old and old[k]['right'][f] == was and known[k]['right'][f] != was]
            print(f'      {label} {len(changed)}')
            for k in changed[:a.l]: print('       ', k, '|', old[k]['values'][f], '->', known[k]['values'][f], '| printed', answers[k][f])
