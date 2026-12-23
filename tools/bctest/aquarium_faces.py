"""Do the parts of the aquarium fit together, whatever shape a tank has? Builds random heaps of tanks out of the finished
block state and model files (joined as AquariumShape.java does it) and looks for
  - faces that would flicker: two in one plane, looking the same way, with other colours and nothing solid before them;
  - holes: whoever looks at a heap from outside must never see something solid (wood, brass, sand) from behind.
The painted plants are left out.

usage: python3 tools/bctest/aquarium_faces.py [heaps] [seed]      (exit code 1 if there is something)
"""
import json
import os
import random
import sys
from collections import Counter, defaultdict

import numpy as np
from PIL import Image

ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'src', 'main', 'modules', 'decor', 'assets', 'raft')
STEP = {'north': (0, 0, -1), 'east': (1, 0, 0), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}
AXIS = {'north': 2, 'south': 2, 'east': 0, 'west': 0, 'up': 1, 'down': 1}
AHEAD = {'south': 1, 'east': 1, 'up': 1, 'north': -1, 'west': -1, 'down': -1}
TURN = {'north': 'east', 'east': 'south', 'south': 'west', 'west': 'north', 'up': 'up', 'down': 'down'}
SIDES = ('north', 'east', 'south', 'west')
CORNERS = ('north_east', 'south_east', 'south_west', 'north_west')
SOLID = ('block/decor_teak', 'block/decor_brass', 'block/sand')
files, pictures, looks = {}, {}, {}


def read(path):
    if path not in files:
        with open(os.path.join(ASSETS, *path.split('/'))) as f:
            files[path] = json.load(f)
    return files[path]


def applies(when, state):
    if 'AND' in when:
        return all(applies(w, state) for w in when['AND'])
    if 'OR' in when:
        return any(applies(w, state) for w in when['OR'])
    return all(state[k] == v for k, v in when.items())


def join(tanks, pos):
    """AquariumShape.join"""
    def has(dx, dy, dz):
        return (pos[0] + dx, pos[1] + dy, pos[2] + dz) in tanks
    side = [has(*STEP[d]) for d in SIDES]
    state = dict(zip(SIDES, side), up=has(0, 1, 0), down=has(0, -1, 0))
    for i, corner in enumerate(CORNERS):
        a, b = STEP[SIDES[i]], STEP[SIDES[(i + 1) & 3]]
        state[corner] = side[(i + 1) & 3] and not has(a[0] + b[0], 0, a[2] + b[2]) if side[i] else state['down'] and has(a[0], -1, a[2])
    return state


def look(state, contents):
    """The faces of one block (direction, from, to, texture, cullface, part, how it is written) and its solid boxes."""
    key = tuple(sorted(state.items())), contents
    if key in looks:
        return looks[key]
    words = {k: str(v).lower() for k, v in dict(state, fish=contents, decoration=contents).items()}
    faces, boxes = [], []
    for part in read('blockstates/aquarium.json')['multipart']:
        apply = part['apply']
        if isinstance(apply, list) or not applies(part['when'], words):
            continue
        model = read('models/' + apply['model'].split(':')[1] + '.json')
        quarters = apply.get('y', 0) // 90
        for e in model['elements']:
            if e.get('rotation'):
                continue
            box, solid = (tuple(e['from']), tuple(e['to'])), False
            for _ in range(quarters):
                (x0, y0, z0), (x1, y1, z1) = box
                box = (16 - z1, y0, x0), (16 - z0, y1, x1)
            for d, face in e['faces'].items():
                texture = model['textures'][face['texture'][1:]]
                cull, seen = face.get('cullface'), d
                for _ in range(quarters):
                    seen, cull = TURN[seen], cull and TURN[cull]
                solid |= texture.endswith(SOLID)
                faces.append((seen, *box, texture, cull, apply['model'].split('/')[-1], (d, e['from'], e['to'], face['uv'], quarters)))
            if solid:
                boxes.append(box)
    looks[key] = faces, boxes
    return looks[key]


def heap(tanks, contents):
    """All faces and solid boxes in pixels of the world, without those the game leaves out (AquariumBlock.skipRendering)."""
    states = {p: join(tanks, p) for p in tanks}
    faces, boxes = [], []

    def moved(box, p):
        return tuple(tuple(16 * p[i] + corner[i] for i in range(3)) for corner in box)
    for p, s in states.items():
        mine, solid = look(s, contents)
        boxes += [moved(b, p) for b in solid]
        for d, a, b, texture, cull, part, written in mine:
            beside = cull and states.get(tuple(x + y for x, y in zip(p, STEP[cull])))
            if beside and (s['down'] or not beside['down']) and (s['up'] or not beside['up']):
                continue
            faces.append((d, *moved((a, b), p), texture, part, p, written))
    return faces, boxes


def pixel(face, at):
    """The colour of a face at a place of the world; for the game's own textures only which one it is."""
    texture, p, (d, a, b, uv, quarters) = face[3], face[5], face[6]
    if not texture.startswith('raft:'):
        return texture
    if texture not in pictures:
        pictures[texture] = Image.open(os.path.join(ASSETS, 'textures', *(texture[5:] + '.png').split('/'))).convert('RGBA')
    q = [at[i] - 16 * p[i] for i in range(3)]
    for _ in range(-quarters % 4):
        q = [16 - q[2], q[1], q[0]]
    x, y, z = ((q[i] - a[i]) / (b[i] - a[i]) if a[i] != b[i] else 0 for i in range(3))
    u, v = {'north': (1 - x, 1 - y), 'south': (x, 1 - y), 'west': (z, 1 - y), 'east': (1 - z, 1 - y), 'up': (x, z), 'down': (x, 1 - z)}[d]
    return pictures[texture].getpixel(tuple(min(15, max(0, int(c))) for c in (uv[0] + (uv[2] - uv[0]) * u, uv[1] + (uv[3] - uv[1]) * v)))


def flicker(faces, boxes):
    planes = defaultdict(list)
    for f in faces:
        planes[f[0], round(f[2 if AHEAD[f[0]] > 0 else 1][AXIS[f[0]]], 3)].append(f)
    for (d, plane), together in planes.items():
        u, v = (i for i in range(3) if i != AXIS[d])
        together.sort(key=lambda f: f[1][u])
        for i, f in enumerate(together):
            for g in together[i + 1:]:
                if g[1][u] >= f[2][u]:
                    break
                lo, hi = [[pick(f[k][c], g[k][c]) for c in (u, v)] for k, pick in ((1, max), (2, min))]
                if min(hi[0] - lo[0], hi[1] - lo[1]) < 0.05:
                    continue
                n = [max(1, int(2 * (hi[k] - lo[k]))) for k in (0, 1)]
                for k in range(n[0] * n[1]):
                    at = [0, 0, 0]
                    at[AXIS[d]] = plane
                    at[u] = lo[0] + (k % n[0] + 0.5) * (hi[0] - lo[0]) / n[0]
                    at[v] = lo[1] + (k // n[0] + 0.5) * (hi[1] - lo[1]) / n[1]
                    before = list(at)
                    before[AXIS[d]] += 0.05 * AHEAD[d]
                    if pixel(f, at) != pixel(g, at) and not any(all(a[c] <= before[c] <= b[c] for c in range(3)) for a, b in boxes):
                        yield f'{f[4]} and {g[4]} ({d})', at
                        break


def holes(faces, tanks, rays, rng):
    faces = [f for f in faces if f[3].endswith(SOLID)]
    axis = np.array([AXIS[f[0]] for f in faces])
    ahead = np.array([AHEAD[f[0]] for f in faces])
    a, b = (np.array([f[k] for f in faces], float) for k in (1, 2))
    plane = np.where(ahead > 0, b[np.arange(len(faces)), axis], a[np.arange(len(faces)), axis])
    lo, hi = (np.array([pick(p[k] for p in tanks) * 16 + more for k in range(3)], float) for pick, more in ((min, -1), (max, 17)))
    out = rng.normal(size=(rays, 3))
    out *= ((np.linalg.norm(hi - lo) / 2 + 40) * rng.uniform(0.7, 2.5, rays) / np.linalg.norm(out, axis=1))[:, None]
    eye = (lo + hi) / 2 + out
    way = rng.uniform(lo, hi, (rays, 3)) - eye
    along = way[:, axis]
    t = (plane - eye[:, axis]) / np.where(np.abs(along) < 1e-9, 1e-9, along)
    at = eye[:, None] + t[..., None] * way[:, None]
    hit = t > 0
    for k in range(3):
        hit &= (axis == k) | (at[..., k] > a[:, k]) & (at[..., k] < b[:, k])
    first = np.where(hit, t, np.inf).argmin(1)
    ray = np.arange(rays)
    behind = hit[ray, first] & (along[ray, first] * ahead[first] > 0)
    for i in ray[behind]:
        f, p = faces[first[i]], at[i, first[i]]
        # (not where two faces meet: rounding)
        if all(k == AXIS[f[0]] or min(p[k] - f[1][k], f[2][k] - p[k]) > 0.03 for k in range(3)):
            yield f'{f[4]} ({f[0]})', [round(float(c), 2) for c in p]


def main():
    heaps = int(sys.argv[1]) if len(sys.argv) > 1 else 200
    rnd = random.Random(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
    rng = np.random.default_rng(rnd.randrange(1 << 30))
    found, example, joins = Counter(), {}, set()
    for _ in range(heaps):
        size = rnd.choice([(1, 1, 1), (2, 1, 1), (2, 2, 2), (3, 3, 3), (4, 2, 4), (3, 4, 3), (5, 1, 5)])
        fill = rnd.choice([0.3, 0.5, 0.7, 0.9, 1])
        tanks = {(x, y, z) for x in range(size[0]) for y in range(size[1]) for z in range(size[2]) if rnd.random() < fill} or {(0, 0, 0)}
        joins |= {tuple(join(tanks, p).values()) for p in tanks}
        faces, boxes = heap(tanks, rnd.random() < 0.5)
        for kind, places in (('flickers', flicker(faces, boxes)), ('hole', holes(faces, tanks, 3000, rng))):
            for what, at in places:
                found[kind, what] += 1
                if (kind, what) not in example or len(tanks) < len(example[kind, what][0]):
                    example[kind, what] = sorted(tanks), at
    print(f'{heaps} heaps, {len(joins)} different joins: ' + ('nothing flickers, no holes' if not found else ''))
    for (kind, what), count in found.most_common():
        print(f'{kind} {count}x: {what}, for example at {example[kind, what][1]} in {example[kind, what][0]}')
    return 1 if found else 0


if __name__ == '__main__':
    sys.exit(main())
