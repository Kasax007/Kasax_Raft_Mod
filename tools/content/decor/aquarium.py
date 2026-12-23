"""The aquarium (3.4.17): tanks that touch join to one big tank.

The block has a yes/no property for each of the six sides (a tank there), four corner flags and two flags for the whole
tank (real fish / real decorations in it: the painted ones go, and the water in front of them gets clearer). Its
multipart model is put together from the small parts written here into models/block/aquarium/. An empty tank on its own
shows exactly the faces of the full model block/aquarium, which stays for the item (check_single() makes sure of it).

A corner flag means one of two things (see AquariumShape.java, which sets them):
  - tanks on both sides of the corner, none across it: an inner corner, it needs a post;
  - no tank on the side before the corner (north_east -> north, clockwise), but one below this tank and one below that
    side: the wall stands on the lid of a lower part and gets a brass rail at its foot.
"""
import json
import math
import random
from collections import OrderedDict

from PIL import Image

from bclib import assets as A
from bclib import tex

from content.decor import art
from content.decor.art import P
from content.decor.mdl import Model, M, rid, shape

SIDES = ('north', 'east', 'south', 'west')
CORNERS = ('north_east', 'south_east', 'south_west', 'north_west')
ROT = {'north': 0, 'east': 90, 'south': 180, 'west': 270}

GLASS = ('glass', 'glass_plain', 'glass_top', 'glass_top_plain', 'glass_deep', 'surface')
BACK = ('glass_plain', 'glass_top_plain', 'glass_deep', 'surface')
TEXTURES = OrderedDict([(k, f'block/aquarium_{k}') for k in GLASS + tuple(k + '_clear' for k in GLASS) + tuple(k + '_back' for k in BACK)] + [
    ('frame', 'block/decor_teak'), ('brass', 'block/decor_brass'), ('sand', 'minecraft:block/sand'),
    ('fish', 'block/aquarium_fish'), ('grass', 'minecraft:block/seagrass'), ('coral', 'minecraft:block/tube_coral_fan')])

WATER_TOP, WATER_BOTTOM = '#7ad0f0', '#2a78c0'
# a tank with something in it: clear water in front of it, so that its colours shine through, and blue water behind it
WATER_BLUE = '#1482ff'
CLEAR = 0.6, 0.45
BEHIND = 1.15, 0.5


# ================================================================================================= textures
def highlight(im):
    for i in range(3, 9):
        P(im, i - 2, i, (230, 250, 255, 190))
    return im


def water(im, look):
    """The same water with another strength and more blue in it."""
    strength, blue = look
    im = im.copy()
    for y in range(im.height):
        for x in range(im.width):
            c = im.getpixel((x, y))
            im.putpixel((x, y), tex.mix(c, WATER_BLUE, blue)[:3] + (round(c[3] * strength),))
    return im


def gradient(alpha0, alpha1, depth=1.0):
    """Water behind glass: lighter at the top. depth: how far down the colour goes (1 = as deep as a single tank)."""
    im = art.img()
    for y in range(16):
        for x in range(16):
            c = tex.mix(WATER_TOP, WATER_BOTTOM, y / 15 * depth)
            im.putpixel((x, y), c[:3] + (round(alpha0 + (alpha1 - alpha0) * y / 15),))
    return im


def surface(frames=16):
    """The water seen from above through the lid of a joined tank: a net of light that moves slowly (tiles)."""
    out = []
    for f in range(frames):
        t = f / frames * 2 * math.pi
        im = art.img()
        for y in range(16):
            for x in range(16):
                a, b = x / 16 * 2 * math.pi, y / 16 * 2 * math.pi
                v = math.sin(a + 1.3 * math.sin(b + t) + 0.6) + math.sin(b + 1.2 * math.sin(a - t) + 2.1) \
                    + 0.7 * math.sin(a - b + math.sin(t) * 0.9)
                line = max(0.0, 1.0 - abs(v) * 2.1)
                c = tex.mix(tex.mix(WATER_TOP, WATER_BOTTOM, 0.45), '#dff6ff', line * 0.55)
                im.putpixel((x, y), c[:3] + (round(104 + 40 * line),))
        out.append(im)
    return out


def textures():
    # water + glass (translucent, blue tint, bright edge highlights)
    wg = art.img()
    for y in range(16):
        for x in range(16):
            a = 96 + (y * 3)
            c = tex.mix(WATER_TOP, WATER_BOTTOM, y / 15)
            wg.putpixel((x, y), c[:3] + (min(170, a),))
    glass = {'glass': highlight(wg.copy()), 'glass_plain': wg}
    # tanks of several floors: the top floor gets darker more slowly, the floors below keep its lowest colour
    top = gradient(96, 120, 0.72)
    glass['glass_top_plain'] = top
    glass['glass_top'] = highlight(top.copy())
    deep = art.img()
    for y in range(16):
        for x in range(16):
            deep.putpixel((x, y), top.getpixel((0, 15)))
    glass['glass_deep'] = deep
    for name, im in glass.items():
        art.save(im, 'block/aquarium_' + name)
        art.save(water(im, CLEAR), f'block/aquarium_{name}_clear')
        if name in BACK:
            art.save(water(im, BEHIND), f'block/aquarium_{name}_back')
    light = surface()
    for name, look in (('', None), ('_clear', CLEAR), ('_back', BEHIND)):
        art.save_anim([water(im, look) if look else im for im in light], 'block/aquarium_surface' + name, frametime=4, interpolate=True)
    # fish swimming (animated), transparent background
    frames = []
    fishes = [(2, 4, '#ff8a2a', '#fff2e0', 1), (9, 9, '#3ab8ff', '#ffe23a', -1), (5, 12, '#ffd23a', '#2a2a3a', 1)]
    for f in range(16):
        im = art.img()
        for (x0, y0, body, stripe, d) in fishes:
            x = (x0 + f * d) % 16
            pts = [(0, 0, body), (1, 0, stripe), (2, 0, body), (-1, -1, body), (-1, 1, body), (1, -1, body),
                   (1, 1, body), (3, 0, '#1a1a1a')] if d > 0 else \
                  [(0, 0, body), (-1, 0, stripe), (-2, 0, body), (1, -1, body), (1, 1, body), (-1, -1, body),
                   (-1, 1, body), (-3, 0, '#1a1a1a')]
            for (dx, dy, c) in pts:
                P(im, (x + dx) % 16, y0 + dy, c)
        frames.append(im)
    art.save_anim(frames, 'block/aquarium_fish', frametime=3)


# ================================================================================================= the window
FISH_ICON = ['................',
             '................',
             '................',
             '......###.......',
             '.....#####......',
             '.#..########....',
             '.##.#########...',
             '.###########o#..',
             '.#############..',
             '.##.#########...',
             '.#..########....',
             '......####......',
             '.......##.......',
             '................',
             '................',
             '................']
CORAL_ICON = ['................',
              '................',
              '.......#........',
              '..#....#...#....',
              '..#.#..#...#....',
              '..#.#..##.##.#..',
              '..###...#.#..#..',
              '....#.#.#.#..#..',
              '..#.###.#.####..',
              '..###.###.#.....',
              '....#...###.....',
              '....#######.....',
              '......###.......',
              '.....#####......',
              '................',
              '................']


def icon(rows, colour, eye):
    im = art.img()
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c != '.':
                im.putpixel((x, y), eye if c == 'o' else colour)
    return im


def inset(dark, light, fill):
    """A slot of 18x18 pixels that is pressed into the picture (vanilla form, other colours, see-through)."""
    im = Image.new('RGBA', (18, 18), fill)
    for i in range(17):
        im.putpixel((i, 0), dark)
        im.putpixel((0, i), dark)
        im.putpixel((i + 1, 17), light)
        im.putpixel((17, i + 1), light)
    return im


def tank_picture(rows):
    """The tank behind the slots: brass frame, water that gets darker towards the bottom, sand for the lower slots."""
    w, h = 166, 36 * rows + 11
    im = Image.new('RGBA', (w, h), (0, 0, 0, 255))
    rnd = random.Random(40 + rows)
    ground = 5 + 18 * rows                                    # where the sand begins
    for y in range(h):
        for x in range(w):
            t = (y - 2) / (ground - 2)
            edge = ground + round(math.sin(x / 13.0 + 1) * 0.9 + math.sin(x / 5.3) * 0.5)
            if y < edge:
                c = tex.mix('#8fdcf2', '#2f86c4', min(1.0, max(0.0, t)))
                # light falls in from the top
                ray = max(0.0, math.sin((x + y * 0.55) / 11.0) * 0.6 + math.sin((x + y * 0.55) / 4.7 + 2) * 0.4)
                c = tex.mix(c, '#e8fbff', ray * 0.22 * max(0.0, 1.0 - t * 1.1))
            else:
                deep = (y - edge) / max(1, h - 2 - edge)
                c = tex.mix('#f0e0ae', '#cdb477', min(1.0, 0.15 + deep * 0.85))
                if y == edge:
                    c = tex.mix(c, '#fff8dc', 0.55)
                n = rnd.random()
                c = tex.mix(c, '#a88f56', 0.35) if n < 0.07 else tex.mix(c, '#fffbe6', 0.4) if n > 0.95 else c
            im.putpixel((x, y), c[:3] + (255,))
    # painted plants and bubbles at both ends, beside the slots of a small tank
    plants = ((9, 13, art.LEAF), (14, 9, art.LEAF), (20, 6, art.dye_ramp('pink')), (w - 11, 12, art.LEAF),
              (w - 17, 7, art.dye_ramp('orange')), (w - 23, 10, art.LEAF))
    if rows == 1:
        plants += ((31, 8, art.LEAF), (37, 5, art.dye_ramp('purple')), (w - 34, 6, art.LEAF), (w - 41, 9, art.LEAF))
    for x0, high, shades in plants if rows < 3 else ():
        for i in range(high):
            x = x0 + round(math.sin(i * 0.8 + x0) * 1.1)
            im.putpixel((x, ground - i), shades[3 if i % 3 else 4])
            if i % 2 == 0 and i < high - 1:
                im.putpixel((x + (1 if i % 4 else -1), ground - i), shades[2])
    for i in range(10 if rows < 3 else 0):
        x = rnd.choice((rnd.randint(8, 25), rnd.randint(w - 27, w - 9)))
        y = rnd.randint(6, ground - 8)
        im.putpixel((x, y), (236, 252, 255, 255))
        im.putpixel((x + 1, y + 1), (150, 212, 238, 255))
    # the frame: dark outside, brass, and a shadow on the water
    b = art.BRASS
    for i in range(w):
        for (y, c) in ((0, b[0] if i in (0, w - 1) else b[3]), (1, b[2]), (h - 2, b[2]), (h - 1, b[0] if i in (0, w - 1) else b[1])):
            im.putpixel((i, y), c)
    for i in range(1, h - 1):
        for (x, c) in ((0, b[3]), (1, b[2]), (w - 2, b[2]), (w - 1, b[1])):
            im.putpixel((x, i), c)
    for (x, y) in ((1, 1), (w - 2, 1), (1, h - 2), (w - 2, h - 2)):
        im.putpixel((x, y), b[5])
    for x in range(2, w - 2):
        im.putpixel((x, 2), tex.mix(im.getpixel((x, 2)), '#1c5f92', 0.4))
    for y in range(2, h - 2):
        im.putpixel((2, y), tex.mix(im.getpixel((2, y)), '#3a3020', 0.3))
    return im


def gui():
    """aquarium.png: the pieces of the window (AquariumScreen.java puts them together for one to three rows of slots of
    each kind); aquarium_tank.png: the picture behind the slots for one, two and three rows, one below the other."""
    chest = tex.load('minecraft:gui/container/generic_54')
    im = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    im.paste(chest.crop((0, 0, 176, 17)), (0, 0))
    im.paste(chest.crop((0, 10, 176, 11)), (0, 17))
    im.paste(chest.crop((0, 126, 176, 222)), (0, 18))
    im.paste(inset((22, 74, 118, 235), (206, 242, 255, 235), (20, 70, 120, 92)), (176, 0))
    im.paste(inset((122, 98, 52, 235), (255, 248, 220, 235), (120, 92, 44, 84)), (194, 0))
    # arrows to turn the page: normal, under the mouse, nothing there; to the left and to the right
    for row, colour in enumerate(((64, 64, 64, 255), (255, 255, 255, 255), (160, 160, 160, 255))):
        for i in range(4):
            for y in range(4 - i, 5 + i):
                im.putpixel((176 + 5 - i + 1, 18 + row * 9 + y), colour)
                im.putpixel((186 + 1 + i, 18 + row * 9 + y), colour)
    # turn the triangles round: the left one points to the left
    left = im.crop((176, 18, 186, 45)).transpose(Image.FLIP_LEFT_RIGHT)
    right = im.crop((186, 18, 196, 45)).transpose(Image.FLIP_LEFT_RIGHT)
    im.paste(left, (176, 18))
    im.paste(right, (186, 18))
    art.save(im, 'gui/container/aquarium')
    tank = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    y = 0
    for rows in (1, 2, 3):
        picture = tank_picture(rows)
        tank.paste(picture, (0, y))
        y += picture.height
    art.save(tank, 'gui/container/aquarium_tank')
    art.save(icon(FISH_ICON, (214, 243, 255, 88), (20, 70, 120, 120)), 'gui/sprites/container/slot/aquarium_fish')
    art.save(icon(CORAL_ICON, (124, 96, 48, 104), None), 'gui/sprites/container/slot/aquarium_decoration')


# ================================================================================================= the full model (item)
def full_model():
    m = Model({'glass': 'block/aquarium_glass', 'frame': 'block/decor_teak', 'sand': 'minecraft:block/sand',
               'fish': 'block/aquarium_fish', 'grass': 'minecraft:block/seagrass', 'coral': 'minecraft:block/tube_coral_fan',
               'brass': 'block/decor_brass'}, particle='block/aquarium_glass')
    m.box((0, 0, 0), (16, 2, 16), 'frame', cull=True)
    for (a, b) in (((0, 15, 0), (16, 16, 1)), ((0, 15, 15), (16, 16, 16)), ((0, 15, 1), (1, 16, 15)), ((15, 15, 1), (16, 16, 15))):
        m.box(a, b, 'brass', cull=True, collide=False)
    for (x, z) in ((0, 0), (15, 0), (0, 15), (15, 15)):
        m.box((x, 2, z), (x + 1, 15, z + 1), 'brass', cull=True, collide=False)
    m.box((1, 2, 1), (15, 3.5, 15), 'sand', collide=False)
    plants(m)
    fish_z(m, 1.5, 14.5)
    fish_x(m, 1.5, 14.5)
    m.box((0.5, 2, 0.5), (15.5, 15, 15.5), 'glass', light=6, faces={'down': None}, collide=False)
    m.write('aquarium')
    shape('aquarium', [(0, 0, 0, 16, 16, 16)])


def plants(m):
    m.cross(4, 11.5, 2.5, 3.5, 13, 'grass')
    m.cross(11.5, 4.5, 2, 3.5, 7.5, 'coral')


def fish_z(m, x0, x1):
    """The painted fish on the plane across the tank; the picture goes on from cell to cell (u = 16 - x)."""
    m.plane_z(x0, 5, x1, 13, 8, 'fish', uv=[16 - x1, 2, 16 - x0, 10])


def fish_x(m, z0, z1):
    """The second plane, along z (u = z - 1.5, wrapped)."""
    u = (z0 - 1.5) % 16
    m.plane_x(z0, 6, z1, 12, 6.5, 'fish', uv=[int(v) if v == int(v) else v for v in (u, 6, u + z1 - z0, 12)])


# ================================================================================================= parts
def part(name, build, *textures_used):
    m = Model(OrderedDict((k, TEXTURES[k]) for k in textures_used), particle='block/aquarium_glass')
    build(m)
    m.write('aquarium/' + name)
    return rid('block/aquarium/' + name)


def bits(*flags):
    return ''.join('1' if f else '0' for f in flags)


def yes(b):
    return 'true' if b else 'false'


def combos(n):
    for k in range(1 << n):
        yield tuple(bool(k >> i & 1) for i in range(n))


def drop(*faces):
    return {f: None for f in faces}


def base_part(m):
    m.box((0, 0, 0), (16, 2, 16), 'frame', cull=True)


def sand_part(n, e, s, w):
    """The sand, up to the edge on the sides with a tank (those faces are left out where the sand goes on there)."""
    def build(m):
        d = m.box((0 if w else 1, 2, 0 if n else 1), (16 if e else 15, 3.5, 16 if s else 15), 'sand', collide=False)
        for side, joined in zip(SIDES, (n, e, s, w)):
            if joined:
                d['faces'][side]['cullface'] = side
    return build


def lid_part(n, e, s, w, tex_key, back):
    """The surface of the water. back: what one sees of it from below, through a wall; it ends at the rails, whose lower
    sides lie in the same plane (the two would flicker)."""
    def build(m):
        def box(edge):
            return (0 if w else edge, 15, 0 if n else edge), (16 if e else 16 - edge, 15, 16 if s else 16 - edge)
        m.box(*box(0.5), tex_key, only=('up',), light=6, collide=False)
        if back:
            m.box(*box(1), back, only=('down',), light=6, collide=False)
    return build


def rail_z(z):
    """The rails along x (north and south edge), as long as the block."""
    def build(m):
        m.box((0, 15, z), (16, 16, z + 1), 'brass', cull=True, collide=False)
    return build


def rail_x(x, n, s):
    """The rails along z (west and east edge), between the others; up to the edge where the tank goes on."""
    def build(m):
        m.box((x, 15, 0 if n else 1), (x + 1, 16, 16 if s else 15), 'brass', cull=True, collide=False)
    return build


CORNER_AT = {'north_east': (15, 0), 'south_east': (15, 15), 'south_west': (0, 15), 'north_west': (0, 0)}


def post_part(corner, up, down, inner):
    """A brass post. Outer posts stand on the corners of the tank, inner ones where two walls meet in an L. A post goes
    through where a tank follows above (up) or below (down: down to the lid of the floor below, which may reach further).
    The faces of an inner post are never left out: the tanks beside it are joined, but the post can be seen from outside.
    Where the tank goes down beside it, it stands in the cut edge of the sand: a hair's breadth before it, or the two
    would flicker."""
    x, z = CORNER_AT[corner]

    def build(m):
        d = m.box((x, -1 if down else 2, z), (x + 1, 16 if up or inner else 15, z + 1), 'brass', cull=not inner,
                  collide=False)
        for face in d['faces'].values():
            if face.get('cullface') in ('up', 'down'):
                del face['cullface']
        if inner and not up:
            d['faces']['up']['cullface'] = 'up'
        if inner and not down:
            for axis, at in ((0, x), (2, z)):
                if at == 0:
                    d['from'][axis] -= 0.02
                else:
                    d['to'][axis] += 0.02
    return build


def step_part(side):
    """The brass rail at the foot of a wall that stands on the lid of a lower part of the tank."""
    box = {'north': ((0, -1, 0), (16, 0, 1)), 'south': ((0, -1, 15), (16, 0, 16)),
           'west': ((0, -1, 0), (1, 0, 16)), 'east': ((15, -1, 0), (16, 0, 16))}[side]

    def build(m):
        m.box(*box, 'brass', collide=False)
    return build


def glass_part(tex_key, left, right, up, down, back):
    """The north wall (the others are the same, turned). left / right as seen from outside: the tank goes on there.
    back: what one sees of it from inside, when it is the wall behind what is in the tank."""
    def build(m):
        box = (0 if right else 0.5, 0 if down else 2, 0.5), (16 if left else 15.5, 16 if up else 15, 0.5)
        m.box(*box, tex_key, only=('north',), light=6, collide=False)
        if back:
            m.box(*box, back, only=('south',), light=6, collide=False)
    return build


def when(**kw):
    return OrderedDict((k, yes(v)) for k, v in kw.items())


def with_contents(cond, contents):
    """The condition, and: there is something in the tank / there is nothing in it."""
    if contents:
        return OrderedDict(AND=[cond, OrderedDict(OR=[when(fish=True), when(decoration=True)])])
    return OrderedDict(cond, **when(fish=False, decoration=False))


def parts():
    sel = []

    def add(cond, model, y=0):
        a = OrderedDict(model=model)
        if y:
            a['y'] = y
        sel.append(OrderedDict(when=cond, apply=a))

    add(when(down=False), part('base', base_part, 'frame'))
    for n, e, s, w in combos(4):
        c = when(north=n, east=e, south=s, west=w)
        add(OrderedDict(when(down=False), **c), part('sand_' + bits(n, e, s, w), sand_part(n, e, s, w), 'sand'))
        for contents in (False, True):
            key = ('surface' if n or e or s or w else 'glass') + ('_clear' if contents else '')
            back = ['surface_back'] if contents else []
            add(with_contents(OrderedDict(when(up=False), **c), contents),
                part(f'lid_{bits(n, e, s, w)}' + ('_clear' if contents else ''), lid_part(n, e, s, w, key, *back or [None]),
                     key, *back))
    for side, z in (('north', 0), ('south', 15)):
        add(when(**{'up': False, side: False}), part('rail_' + side, rail_z(z), 'brass'))
    for side, x in (('west', 0), ('east', 15)):
        for n, s in combos(2):
            add(when(**{'up': False, side: False, 'north': n, 'south': s}),
                part(f'rail_{side}_{bits(n, s)}', rail_x(x, n, s), 'brass'))
    for i, corner in enumerate(CORNERS):
        a, b = SIDES[i], SIDES[(i + 1) % 4]
        for up, down in combos(2):
            add(when(**{a: False, b: False, 'up': up, 'down': down}),
                part(f'post_{corner}_{bits(up, down)}', post_part(corner, up, down, False), 'brass'))
            add(when(**{a: True, b: True, corner: True, 'up': up, 'down': down}),
                part(f'inner_{corner}_{bits(up, down)}', post_part(corner, up, down, True), 'brass'))
        # the flag of the corner clockwise after a side: the wall on that side stands on a lid
        add(when(**{a: False, 'down': True, corner: True}), part('step_' + a, step_part(a), 'brass'))
    walls = {}
    for contents in (False, True):
        for left, right, up, down in combos(4):
            key = 'glass_deep' if up else 'glass_top' if down else 'glass'
            back = [(key if up else key + '_plain') + '_back'] if contents else []
            key += ('_plain' if left and not up else '') + ('_clear' if contents else '')
            walls[left, right, up, down, contents] = part(f'wall_{bits(left, right, up, down)}' + ('_clear' if contents else ''),
                                                          glass_part(key, left, right, up, down, *back or [None]), key, *back)
    for i, side in enumerate(SIDES):
        # from outside, the left end of the north wall is its east end
        lside, rside = SIDES[(i + 1) % 4], SIDES[(i + 3) % 4]
        for (left, right, up, down, contents), model in walls.items():
            add(with_contents(when(**{side: False, lside: left, rside: right, 'up': up, 'down': down}), contents), model,
                ROT[side])
    # the painted fish and plants, as long as there are no real ones
    add(when(fish=False), part('fish_z', lambda m: fish_z(m, 1.5, 14.5), 'fish'))
    add(when(fish=False), part('fish_x', lambda m: fish_x(m, 1.5, 14.5), 'fish'))
    add(when(fish=False, west=True), part('fish_west', lambda m: fish_z(m, 0, 1.5), 'fish'))
    add(when(fish=False, east=True), part('fish_east', lambda m: fish_z(m, 14.5, 16), 'fish'))
    add(when(fish=False, north=True), part('fish_north', lambda m: fish_x(m, 0, 1.5), 'fish'))
    add(when(fish=False, south=True), part('fish_south', lambda m: fish_x(m, 14.5, 16), 'fish'))
    painted = part('plants', plants, 'grass', 'coral')
    alone = when(north=False, east=False, south=False, west=False)
    add(OrderedDict(when(decoration=False, down=False), **alone), painted)
    turned = [OrderedDict(model=painted)] + [OrderedDict(model=painted, y=y) for y in (90, 180, 270)]
    sel.append(OrderedDict(when=OrderedDict(AND=[when(decoration=False, down=False),
                                                 OrderedDict(OR=[when(**{s: True}) for s in SIDES])]), apply=turned))
    return sel


# ================================================================================================= check
def _faces(elements):
    """Every face of a model as (element box, rotation, light, face, texture, uv, cullface), hidden doubles kept."""
    out = []
    for e in elements:
        for f, d in e['faces'].items():
            box = list(e['from']) + list(e['to'])
            # the glass walls and the lid are written as flat boxes: compare the plane of the face, not the whole box
            axis = {'west': (0, 3), 'east': (3, 0), 'down': (1, 4), 'up': (4, 1), 'north': (2, 5), 'south': (5, 2)}[f]
            box[axis[1]] = box[axis[0]]
            out.append((tuple(round(float(v), 3) for v in box), json.dumps(e.get('rotation'), sort_keys=True),
                        e.get('light_emission', 0), e.get('shade_direction_override'), f, d['texture'],
                        tuple(round(float(v), 3) for v in d['uv']), d.get('cullface'), d.get('rotation', 0)))
    return sorted(out, key=str)


_TURN = {'north': 'east', 'east': 'south', 'south': 'west', 'west': 'north', 'up': 'up', 'down': 'down'}


def _turned(e, quarter):
    """An unrotated element turned clockwise (seen from above) by quarter * 90 degrees, as the block state does it."""
    e = json.loads(json.dumps(e))
    for _ in range(quarter):
        (x0, y0, z0), (x1, y1, z1) = e['from'], e['to']
        e['from'], e['to'] = [16 - z1, y0, x0], [16 - z0, y1, x1]
        e['faces'] = {_TURN[f]: dict(d, cullface=_TURN[d['cullface']]) if 'cullface' in d else d for f, d in e['faces'].items()}
    return e


def _applies(cond, state):
    if 'OR' in cond:
        return any(_applies(c, state) for c in cond['OR'])
    if 'AND' in cond:
        return all(_applies(c, state) for c in cond['AND'])
    return all(state[k] == v for k, v in cond.items())


def load_model(ident):
    from bclib.paths import module_dir
    import os
    with open(os.path.join(module_dir(M), 'assets', 'raft', 'models', *(ident.split(':')[1] + '.json').split('/'))) as f:
        return json.load(f)


def elements_of(state, selectors):
    """The elements a state shows (the first of several random models)."""
    out = []
    for s in selectors:
        if _applies(s['when'], state):
            a = s['apply'][0] if isinstance(s['apply'], list) else s['apply']
            model = load_model(a['model'])
            for e in model['elements']:
                e = _turned(e, a.get('y', 0) // 90)
                for d in e['faces'].values():
                    d['texture'] = model['textures'][d['texture'][1:]]
                out.append(e)
    return out


def check_single(selectors):
    """A tank on its own must look as it always did: the same faces as the full model."""
    state = {k: 'false' for k in SIDES + CORNERS + ('up', 'down', 'fish', 'decoration')}
    full = load_model(rid('block/aquarium'))
    for e in full['elements']:
        for d in e['faces'].values():
            d['texture'] = full['textures'][d['texture'][1:]]
    was, now = _faces(full['elements']), _faces(elements_of(state, selectors))
    if was != now:
        raise SystemExit('aquarium: a single tank does not look as before:\n  only before: '
                         + '\n    '.join(map(str, [f for f in was if f not in now])) + '\n  only now: '
                         + '\n    '.join(map(str, [f for f in now if f not in was])))


# ================================================================================================= what goes in
FISH = [f'minecraft:{a}_bucket' for a in ('cod', 'salmon', 'tropical_fish', 'pufferfish', 'axolotl', 'tadpole')]


def _stone(name, *kinds):
    """A building stone with those of its shapes that exist: 'x' and e.g. x_stairs, x_slab, x_wall (bricks: brick_...)."""
    stem = name[:-1] if name.endswith('bricks') else name
    return [name] + [f'{stem}_{k}' for k in kinds]


DECORATIONS = (
    # the reef
    [f'minecraft:{dead}{kind}_coral{form}' for form in ('', '_fan', '_block') for dead in ('', 'dead_')
     for kind in ('tube', 'brain', 'bubble', 'fire', 'horn')]
    + ['minecraft:sea_pickle', 'minecraft:seagrass', 'minecraft:kelp', 'minecraft:sponge', 'minecraft:wet_sponge']
    + ['glow_kelp', 'sea_grapes', 'sea_anemone_red', 'sea_anemone_purple', 'sea_anemone_glow', 'tube_worms', 'coral_vase',
       'giant_clam', 'sea_urchin', 'barnacles', 'bubble_vent']
    # shells and starfish, also those of Naturalist and This Rocks (#c:starfish has them)
    + ['#c:starfish'] + [f'glowing_starfish_{c}' for c in ('blue', 'orange', 'pink', 'purple', 'red')]
    + ['seashell', 'conch_shell', 'ember_shell', 'pearl', 'sea_glass_shard', 'minecraft:nautilus_shell',
       {'id': 'rocks:seashell', 'required': False}]
    # treasure and what sank with the ship
    + ['treasure_chest', 'gold_coin', 'gold_coin_pile', 'ship_anchor', 'raft_anchor', 'ship_wheel', 'ship_bell', 'ship_cannon',
       'cannonball', 'figurehead', 'rum_bottles', 'message_in_a_bottle', 'supply_barrel', 'diving_helmet', 'shark_tooth',
       'ancient_crystal', 'ancient_broken_ring', 'leviathan_scale', 'tide_seal', 'minecraft:heart_of_the_sea',
       'minecraft:trident', 'minecraft:decorated_pot', 'minecraft:skeleton_skull']
    # stones and ruins
    + [f'minecraft:{b}' for n in ('prismarine', 'prismarine_bricks', 'dark_prismarine')
       for b in _stone(n, 'stairs', 'slab', *(['wall'] if n == 'prismarine' else []))]
    + ['minecraft:sea_lantern', 'minecraft:prismarine_shard', 'minecraft:prismarine_crystals', 'minecraft:conduit']
    + [f'minecraft:{b}' for n in ('mossy_cobblestone', 'mossy_stone_bricks') for b in _stone(n, 'stairs', 'slab', 'wall')]
    + ['minecraft:cracked_stone_bricks', 'minecraft:chiseled_stone_bricks', 'minecraft:pointed_dripstone',
       'minecraft:mangrove_roots']
    + _stone('coral_stone', 'stairs', 'slab', 'wall') + _stone('mossy_coral_stone_bricks', 'stairs', 'slab', 'wall')
    + _stone('tidestone', 'stairs', 'slab', 'wall') + _stone('mossy_tidestone_bricks', 'stairs', 'slab', 'wall')
    + ['tidestone_pillar', 'chiseled_tidestone', 'glowing_tidestone', 'pumice'])

LANG = {
    'container.raft.aquarium': 'Aquarium',
    'container.raft.aquarium.large': 'Large Aquarium',
    'container.raft.aquarium.fish_hint': 'For animals in water buckets',
    'container.raft.aquarium.decoration_hint': 'For corals, plants, shells, treasure ...',
    'tag.item.raft.aquarium_fish': 'Aquarium Animals',
    'tag.item.raft.aquarium_decorations': 'Aquarium Decorations',
    'tooltip.raft.aquarium': 'Put in fish buckets, corals, shells or treasure',
    'tooltip.raft.aquarium.1': 'Tanks that touch join to one big tank',
    'jei.raft.info.aquarium': 'Right-click it with a bucket of fish, an axolotl or a tadpole: the animal swims in the tank, and the '
                              'bucket waits in its slot. Corals, sea plants, shells, starfish, treasure and ruins go on the sand '
                              'the same way. Right-click with anything else to open the tank: it has 3 slots for animals and 3 '
                              'for decorations. Aquariums that touch, side by side or on top of each other, join to one big '
                              'tank with the slots of all of them. A hopper fills or empties the block it touches, a comparator '
                              'shows how full the whole tank is. As long as nothing is inside, you see the painted fish and '
                              'plants.',
}


# ================================================================================================= main
def build():
    textures()
    gui()
    full_model()
    selectors = parts()
    check_single(selectors)
    A.blockstate(M, 'aquarium', multipart=selectors)
    A.block_item(M, 'aquarium')
    A.tag(M, 'item', 'raft:aquarium_fish', FISH)
    A.tag(M, 'item', 'raft:aquarium_decorations', DECORATIONS)
    A.lang(M, LANG)
