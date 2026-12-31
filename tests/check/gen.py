#!/usr/bin/env python3
"""Writes the track checker's test tracks: one small oval, and copies of it each with one thing wrong."""
import os, struct, sys, zlib

OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), 'cases')

def png(path, rgb=(128, 128, 128), size=2):
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
    row = b'\x00' + bytes(rgb) * size
    data = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 2, 0, 0, 0)) \
        + chunk(b'IDAT', zlib.compress(row * size)) + chunk(b'IEND', b'')
    with open(path, 'wb') as f:
        f.write(data)

def num(name, val, unit=None):
    return '<attnum name="%s"%s val="%s"/>' % (name, ' unit="%s"' % unit if unit else '', val)

def text(name, val):
    return '<attstr name="%s" val="%s"/>' % (name, val)

def section(name, *lines):
    out = ['<section name="%s">' % name]
    for line in lines:
        for part in (line if isinstance(line, list) else [line]):
            out.extend('  ' + p for p in part.split('\n'))
    out.append('</section>')
    return '\n'.join(out)

def surface(name, texture):
    return section(name, num('color R1', 0.5), num('color G1', 0.5), num('color B1', 0.5),
        text('texture name', texture), text('texture type', 'discrete'), num('texture size', 10, 'm'),
        num('friction', 1.1), num('rolling resistance', 0.001), num('roughness', 0, 'm'), num('roughness wavelength', 1, 'm'))

def grip(name, texture, friction=1.1, rolling=0.001, roughness=0, wavelength=1):
    """a surface with the given grip values; None leaves one out"""
    values = [('friction', friction, None), ('rolling resistance', rolling, None), ('roughness', roughness, 'm'), ('roughness wavelength', wavelength, 'm')]
    return section(name, num('color R1', 0.5), num('color G1', 0.5), num('color B1', 0.5),
        text('texture name', texture), text('texture type', 'discrete'), num('texture size', 10, 'm'),
        *[num(key, val, unit) for key, val, unit in values if val is not None])

def side(which, start=4, end=4, border=None, barrier=None):
    return [section(which + ' Side', num('start width', start, 'm'), num('end width', end, 'm'), text('surface', 'grass')),
        section(which + ' Border', *(border or [num('width', 0.5, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')])),
        section(which + ' Barrier', *(barrier or [num('width', 0.25, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'wall')]))]

def strips(*each):
    """a border's (or a side's) "Strips" section: each strip a list of its keys, numbered from 1"""
    return section('Strips', *[section(str(i + 1), *keys) for i, keys in enumerate(each)])

def straight(name, length=100, extra=(), left=None, right=None, surface='road'):
    return section(name, text('type', 'str'), num('lg', length, 'm'), text('surface', surface), *extra,
        *(left or side('Left')), *(right or side('Right')))

def curve(name, arc=180, radius=50, kind='rgt', extra=(), left=None, right=None):
    return section(name, text('type', kind), num('arc', arc, 'deg'), num('radius', radius, 'm'), text('surface', 'road'), *extra,
        *(left or side('Left')), *(right or side('Right')))

def camera(name, segment, start, end, to_start=10, height=5):
    return section(name, text('segment', segment), num('to right', -5, 'm'), num('to start', to_start, 'deg' if segment.startswith('turn') else 'm'),
        num('height', height, 'm'), text('fov start', start), text('fov end', end))

def track(name, segments=None, cameras=None, surfaces=None, objects='', pits='', main_extra=(), terrain='', graphic_extra=(),
        main_width=10, category='road', header_extra=(), root_extra=()):
    segments = segments if segments is not None else [straight('front'), curve('turn 1'), straight('back'), curve('turn 2')]
    cameras = cameras if cameras is not None else [camera('cam 1', 'front', 'front', 'back'), camera('cam 2', 'back', 'back', 'front')]
    surfaces = surfaces if surfaces is not None else [surface('road', 'road.png'), surface('grass', 'grass.png'),
        surface('curb', 'curb.png'), surface('wall', 'wall.png')]
    main_side = lambda which: [section(which + ' Side', num('width', 4, 'm'), text('surface', 'grass')),
        section(which + ' Border', num('width', 0.5, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')),
        section(which + ' Barrier', num('width', 0.25, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'wall'))]
    body = '\n'.join([
        section('Surfaces', *surfaces),
        section('Objects', objects) if objects else '<section name="Objects"/>',
        section('Header', text('name', name), text('category', category), num('version', 4), text('author', 'track checker tests'),
            text('description', 'A test track'), *header_extra),
        *root_extra,
        section('Graphic', text('3d description', name + '.ac'), *graphic_extra,
            section('Terrain Generation', terrain) if terrain else '<section name="Terrain Generation"/>',
            '<section name="Environment Mapping"/>'),
        section('Main Track', num('width', main_width, 'm'), num('profil steps length', 4, 'm'), text('surface', 'road'), *main_extra,
            *main_side('Left'), *main_side('Right'),
            section('Pits', pits) if pits else '<section name="Pits"/>',
            section('Track Segments', *segments)),
        section('Cameras', *cameras) if cameras else '<section name="Cameras"/>'])
    return '<?xml version="1.0" encoding="UTF-8"?>\n<!-- A test track for the track checker: written by gen.py -->\n' \
        '<params name="%s" type="param" mode="mw">\n%s\n</params>\n' % (name, '\n'.join('  ' + l for l in body.split('\n')))

def write(case, args, xml, name='oval', files=('road.png', 'grass.png', 'curb.png', 'wall.png'), ac=True, where='', out=None):
    out = out or OUT
    folder = os.path.join(out, case, where, name)
    os.makedirs(folder, exist_ok=True)
    with open(os.path.join(folder, name + '.xml'), 'w', newline='\n') as f:
        f.write(xml)
    for file in files:
        png(os.path.join(folder, file))
    if ac:
        with open(os.path.join(folder, name + '.ac'), 'w', newline='\n') as f:
            f.write('AC3Db\nOBJECT world\nkids 0\n')
    with open(os.path.join(out, case, 'args.txt'), 'w', newline='\n') as f:
        f.write(args + '\n')

def crack_side(border=None, width=4, rise=1):
    """a left side reaching width m out from its border, its outer edge rise m up all along"""
    return [section('Left Side', num('width', width, 'm'), num('start height', rise, 'm'), num('end height', rise, 'm'), text('surface', 'grass')),
        section('Left Border', *(border or [num('width', 0.5, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')])),
        section('Left Barrier', num('width', 0.25, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'wall'))]

def raised_side(which, start=None, end=None, start_width=4, end_width=4):
    """a side 4 m wide (or as wide as given at its ends), its outer edge start and end m up at its ends (None: no height there)"""
    heights = ([num('start height', start, 'm')] if start is not None else []) + ([num('end height', end, 'm')] if end is not None else [])
    return [section(which + ' Side', num('start width', start_width, 'm'), num('end width', end_width, 'm'), *heights, text('surface', 'grass')),
        section(which + ' Border', num('width', 0.5, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')),
        section(which + ' Barrier', num('width', 0.25, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'wall'))]

# the oval on the earth: its start at 30 N, 97 W, its x axis east (y north), as Imagery.Frame has it
GEO = section('Georeference', num('latitude', 30, 'deg'), num('longitude', -97, 'deg'), num('altitude', 100, 'm'), num('heading', 90, 'deg'))

def kept_ground(ground=-2):
    """an import's kept files (the track's source folder): the ground 100 m up under the road (the track's road is at
    0, so its heights are 100 m lower), and the wall along front's left side's outer edge (y 9.5) from x 10 to 90 with
    the ground at it ground m off the road's level"""
    import math
    ky = 6378137 * math.pi / 180
    kx = ky * math.cos(math.radians(30))
    at = lambda x, y: (30 + y / ky, -97 + x / kx)
    road = ', '.join('[%.7f, %.7f, 100.000]' % at(x, 0) for x in range(5, 100, 10))
    wall = [at(x, 9.5) for x in range(10, 91, 2)]
    heights = '{\n"source": "test",\n"credit": "made up for the checker\'s tests",\n"spacing": 2.000,\n"road": [%s],\n"ways": [{"id": 1, "points": [%s]}]\n}\n' % (
        road, ', '.join('[%.7f, %.7f, %.3f]' % (lat, lon, 100 + ground) for lat, lon in wall))
    barriers = '{"elements": [{"type": "way", "id": 1, "tags": {"barrier": "wall"}, "geometry": [%s]}]}\n' % ', '.join(
        '{"lat": %.7f, "lon": %.7f}' % p for p in wall)
    return {'oval/source/osm_elevations.json': heights, 'oval/source/osm_barriers.json': barriers}

def long_oval(straights=300, right='invisible', left='wall'):
    """an oval of two straights 40 m apart, their right sides on the inside: with a wall, or an invisible barrier as an
    import gives a side it finds no barrier for"""
    one = lambda which, style: side(which, barrier=None if style == 'wall' else [num('width', 0, 'm'), num('height', 0, 'm'), text('style', style)])
    sides = lambda: {'left': one('Left', left), 'right': one('Right', right)}
    return [straight('front', straights, **sides()), curve('turn 1', radius=20, **sides()), straight('back', straights, **sides()),
        curve('turn 2', radius=20, **sides())]

def imported_barriers(drawn=False):
    """an import's kept barriers (one far away), and with drawn an invisible one drawn in the 2D view all along the middle
    of long_oval, between its straights"""
    import math
    ky = 6378137 * math.pi / 180
    kx = ky * math.cos(math.radians(30))
    files = {'oval/source/osm_barriers.json': '{"elements": [{"type": "way", "id": 1, "tags": {"barrier": "wall"}, "geometry": ['
        '{"lat": 30.01, "lon": -97}, {"lat": 30.01, "lon": -96.99}]}]}\n'}
    if drawn:
        files['oval/source/invisible_barriers.json'] = '{"lines": [{"by": "you", "lat": [%.8f, %.8f], "lon": [%.8f, %.8f]}], "removed": []}\n' % (
            30 - 20 / ky, 30 - 20 / ky, -97 - 15 / kx, -97 + 315 / kx)
    return files

def oval(front=None, turn1=None, back=None, turn2=None):
    return [front or straight('front'), turn1 or curve('turn 1'), back or straight('back'), turn2 or curve('turn 2')]

def figure_eight(climb=0):
    """front crosses back halfway along both: front east, a left turn of 270 degrees, back south, a right turn of 270
    degrees back to the start. With a climb, turn 1 climbs it and turn 2 comes down again, so back crosses over front."""
    heights = lambda start, end: [num('z start', start, 'm'), num('z end', end, 'm')]
    return [straight('front', extra=heights(0, 0)), curve('turn 1', arc=270, kind='lft', extra=heights(0, climb)),
        straight('back', extra=heights(climb, climb)), curve('turn 2', arc=270, extra=heights(climb, 0))]

def raised_oval(front_right=None, back_right=None, rise=5):
    """an oval whose back is rise m higher than its front, turn 1 climbing to it and turn 2 coming down again"""
    heights = lambda start, end: [num('z start', start, 'm'), num('z end', end, 'm')]
    return oval(front=straight('front', extra=heights(0, 0), right=front_right), turn1=curve('turn 1', extra=heights(0, rise)),
        back=straight('back', extra=heights(rise, rise), right=back_right), turn2=curve('turn 2', extra=heights(rise, 0)))

def hill(grade, linear=False):
    """an oval whose front climbs the grade (%) on average over its 100 m and whose back comes down again. The
    game's spline profile is steepest halfway, at one and a half times the average; a linear one keeps the grade
    and bends where each straight meets a curve: a crest at the top, a dip at the bottom"""
    profil = [text('profil', 'linear')] if linear else []
    heights = lambda start, end: [num('z start', start, 'm'), num('z end', end, 'm')] + profil
    return oval(front=straight('front', extra=heights(0, grade)), turn1=curve('turn 1', extra=heights(grade, grade)),
        back=straight('back', extra=heights(grade, 0)), turn2=curve('turn 2', extra=heights(0, 0)))

def with_default_surfaces(xml):
    """the track includes the game's default surfaces, as the games' own tracks do"""
    xml = xml.replace('<params name=', '<!DOCTYPE params SYSTEM "../../../src/libs/tgf/params.dtd" [\n'
        '<!ENTITY default-surfaces SYSTEM "../../../data/tracks/surfaces.xml">\n]>\n<params name=', 1)
    return xml.replace('<section name="Surfaces">', '<section name="Surfaces">\n    &default-surfaces;', 1)

def pit_section(**changes):
    values = {'side': 'right', 'entry': 'turn 2', 'start': 'front', 'end': 'front', 'exit': 'turn 1',
        'length': 10, 'width': 5, 'pit style': 1}
    values.update(changes)
    lines = []
    for key, value in values.items():
        if value is None:
            continue
        lines.append(num(key, value, 'm') if key in ('length', 'width') else num(key, value) if key == 'pit style' else text(key, value))
    return '\n'.join(lines)

SD = '--game sd oval/oval.xml'
IN_GAME = '--game sd game/tracks/road/oval/oval.xml'

# the least a game's data folder has: the default surfaces and objects, here none
DATA_FOLDER = {'game/data/tracks/surfaces.xml': '<section name="Default Surfaces"/>\n', 'game/data/tracks/objects.xml': '<section name="Default Objects"/>\n'}

CASES = [
    # (case, the checker's arguments, the track, other files to leave out or add)
    ('clean', SD, track('oval')),
    ('clean-torcs', '--game torcs oval/oval.xml', track('oval')),
    ('clean-csr', '--game csr oval/oval.xml', track('oval')),
    # CSR's version 4 loader: a border can widen along a segment, like a side; the editor uses it with --experimental
    ('border-variable-width-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('start width', 0.5, 'm'), num('end width', 2, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    ('border-variable-width-off-csr', '--game csr oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('start width', 0.5, 'm'), num('end width', 2, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # the track's half widths (an import's): CSR's version 4 track with --experimental; else the Main Track width all round
    ('track-variable-width-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        extra=[num('width start left', 5, 'm'), num('width start right', 5, 'm'), num('width end left', 7, 'm'), num('width end right', 6, 'm')]),
        turn1=curve('turn 1', extra=[num('width end left', 5, 'm'), num('width end right', 5, 'm')])))),
    ('track-variable-width-off-csr', '--game csr oval/oval.xml', track('oval', oval(front=straight('front',
        extra=[num('width start left', 5, 'm'), num('width start right', 5, 'm'), num('width end left', 7, 'm'), num('width end right', 6, 'm')]),
        turn1=curve('turn 1', extra=[num('width end left', 5, 'm'), num('width end right', 5, 'm')])))),
    ('track-variable-width-torcs', '--game torcs oval/oval.xml', track('oval', oval(front=straight('front',
        extra=[num('width end left', 7, 'm')])))),
    # a half width that steps where segments meet: turn 1 starts narrower than the front straight ends, and the
    # front straight starts wider than the last segment ends (at the start line)
    ('track-width-jump-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        extra=[num('width end left', 7, 'm')]),
        turn1=curve('turn 1', extra=[num('width start left', 6, 'm'), num('width start right', 4, 'm')])))),
    ('track-width-jump-start-line-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        extra=[num('width start left', 6, 'm'), num('width end left', 5, 'm')])))),
    # the Georeference: TORCS reads it, CSR's file carries it for tools (experimental); both need the latitude and the longitude
    ('georeference-csr', '--game csr --experimental oval/oval.xml', track('oval', root_extra=[section('Georeference',
        num('latitude', 30.1335687, 'deg'), num('longitude', -97.6423095, 'deg'), num('altitude', 154.9, 'm'), num('heading', 128, 'deg'))])),
    ('georeference-latitude-only-csr', '--game csr --experimental oval/oval.xml', track('oval', root_extra=[section('Georeference',
        num('latitude', 30.1335687, 'deg'))])),
    # without the experimental option CSR's Georeference isn't checked
    ('georeference-latitude-only-csr-not-experimental', '--game csr oval/oval.xml', track('oval', root_extra=[section('Georeference',
        num('latitude', 30.1335687, 'deg'))])),
    ('georeference-latitude-only-torcs', '--game torcs oval/oval.xml', track('oval', root_extra=[section('Georeference',
        num('latitude', 30.1335687, 'deg'))])),
    # a border's width is both of its widths, so CSR doesn't read a start or end width with it
    ('border-width-and-start-end-csr', '--game csr --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 1, 'm'), num('start width', 0.5, 'm'), num('end width', 2, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # a tapered curb whose segment sets "height" keeps the slope of its wide end: 0.1 m in 1 m here, as the 0.05 m in 0.5 m curb after it
    # (of another surface, so it is another border: one of the same surface would step from 1 m to 0.5 m)
    ('curb-taper-slope-matches-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('start width', 0.25, 'm'), num('end width', 1, 'm'), num('height', 0.1, 'm'), text('surface', 'grass'), text('style', 'curb')]))))),
    # it narrows from 1 m to 0.5 m, 0.05 m high: 5%, but the 0.05 m in 0.5 m curb (of another surface) after it is 10%
    ('curb-taper-slope-differs-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('start width', 1, 'm'), num('end width', 0.5, 'm'), num('height', 0.05, 'm'), text('surface', 'grass'), text('style', 'curb')]))))),
    # a border's height can change along a segment too: 0.05 m to 0.1 m here, meeting the curbs on both sides
    ('border-variable-height-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('start height', 0.05, 'm'), num('end height', 0.1, 'm'), text('surface', 'curb'), text('style', 'curb')])),
        turn1=curve('turn 1', left=side('Left', border=[num('width', 0.5, 'm'), num('height', 0.1, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # it rises to 0.1 m, but the 0.05 m curb after it doesn't
    ('border-variable-height-differs-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 0.5, 'm'), num('start height', 0.05, 'm'), num('end height', 0.1, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # CSR: a border that meets the next segment's of the same surface shouldn't step: 1 m wide here, the curbs either side 0.5 m
    ('border-step-width-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 1, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # 0.1 m high here, the curbs either side 0.05 m
    ('border-step-height-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('height', 0.1, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # the same, but a border of another surface is another border: no step
    ('border-step-other-surface-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 1, 'm'), num('height', 0.1, 'm'), text('surface', 'grass'), text('style', 'curb')]))))),
    # it widens from 0.5 m to 1 m, so it meets the 0.5 m curb before it but steps at the one after it
    ('border-step-tapered-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('start width', 0.5, 'm'), num('end width', 1, 'm'), num('start height', 0.05, 'm'), num('end height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # a start and an end height are used as they are, even the same and with widths that differ: 0.05 m all along,
    # which at 1 m wide is 5%, not the 10% of the curb after it; saved as start and end heights, as a height would taper
    ('curb-start-end-height-same-widths-differ-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('start width', 0.5, 'm'), num('end width', 1, 'm'), num('start height', 0.05, 'm'), num('end height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # the same start and end height is saved as the height
    ('border-start-end-height-same-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('start height', 0.05, 'm'), num('end height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # a border's height is both of its heights, so CSR doesn't read a start or end height with it
    ('border-height-and-start-end-csr', '--game csr --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('height', 0.05, 'm'), num('start height', 0.02, 'm'), num('end height', 0.1, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # the right border of the right turn widens to 12 m, so at the turn's end its side reaches past the curve's center
    # CSR: where a run-off ends square beside a curb, the side beyond starts further in where the curb is, its ground
    # sloping out to the same outer edge from a different place: the sides' surfaces don't meet, a crack the sky
    # shows through. Front's left border is a 3 m run-off, the curbs either side 0.5 m; every left side reaches 4.5 m
    # out, 1 m up at its outer edge
    ('side-crack-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(
        front=straight('front', left=crack_side(border=[num('width', 3, 'm'), text('surface', 'road'), text('style', 'plan')], width=1.5)),
        turn1=curve('turn 1', left=crack_side()), back=straight('back', left=crack_side()), turn2=curve('turn 2', left=crack_side())))),
    # the same with the sides flat: they meet, no crack
    ('side-crack-flat-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(
        front=straight('front', left=crack_side(border=[num('width', 3, 'm'), text('surface', 'road'), text('style', 'plan')], width=1.5, rise=0)),
        turn1=curve('turn 1', left=crack_side(rise=0)), back=straight('back', left=crack_side(rise=0)), turn2=curve('turn 2', left=crack_side(rise=0))))),
    # CSR: front's left side is 3 mm wider than the sides either side of it, so the terrain's left edge steps 3 mm
    # at front's ends: trackgen's easymesh can fail on a step that small ("cannot recover the boundary side")
    ('side-step-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front', left=side('Left', start=4.003, end=4.003))))),
    # a step of 2 cm is meant (a side meeting a barrier, say): not reported
    ('side-step-large-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front', left=side('Left', start=4.02, end=4.02))))),
    # CSR, experimental: the ground's heights an import kept (Import features with side heights), 2 m below the road
    # along front's left wall; front's left side is flat, its outer edge at the road's level, 2 m above the ground there
    ('sides-off-ground-csr', '--game csr --experimental oval/oval.xml', track('oval', root_extra=[GEO]), {'top': kept_ground()}),
    # the left sides 2 m down at their outer edge, as the import gives them: on the ground
    ('sides-on-ground-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front', left=raised_side('Left', -2, -2)),
        turn1=curve('turn 1', left=raised_side('Left', -2, -2)), back=straight('back', left=raised_side('Left', -2, -2)),
        turn2=curve('turn 2', left=raised_side('Left', -2, -2))), root_extra=[GEO]), {'top': kept_ground()}),
    # the same as the first without the experimental preference: CSR's side heights aren't checked
    ('sides-off-ground-not-experimental-csr', '--game csr oval/oval.xml', track('oval', root_extra=[GEO]), {'top': kept_ground()}),
    # CSR, experimental: the left sides 1.5 m down at their outer edge, but turn 1's three pieces flat where they meet, the
    # middle one with none: the shape the import's side heights gave a hairpin's zipped sides when it split segments off
    # the ground before it kept them (a hump in the barrier), and give sides it finds no ground's heights for
    ('sides-flattened-csr', '--game csr --experimental oval/oval.xml', track('oval', [straight('front', left=raised_side('Left', -1.5, -1.5)),
        curve('turn 1', arc=60, left=raised_side('Left', -1.5, 0)), curve('turn 1b', arc=60, left=raised_side('Left')),
        curve('turn 1c', arc=60, left=raised_side('Left', 0, -1.5)), straight('back', left=raised_side('Left', -1.5, -1.5)),
        curve('turn 2', left=raised_side('Left', -1.5, -1.5))])),
    # two pieces flat where they meet and no more: the ground can be there (a wall at the road's level); not reported
    ('sides-flat-where-two-meet-csr', '--game csr --experimental oval/oval.xml', track('oval', [straight('front', left=raised_side('Left', -1.5, -1.5)),
        curve('turn 1', arc=90, left=raised_side('Left', -1.5, 0)), curve('turn 1b', arc=90, left=raised_side('Left', 0, -1.5)),
        straight('back', left=raised_side('Left', -1.5, -1.5)), curve('turn 2', left=raised_side('Left', -1.5, -1.5))])),
    # the same at a hairpin's zipper: its widths there kept to a tenth of a millimetre, as the zipper keeps them
    ('sides-flat-zipped-csr', '--game csr --experimental oval/oval.xml', track('oval', [straight('front', left=raised_side('Left', -1.5, -1.5)),
        curve('turn 1', arc=90, left=raised_side('Left', -1.5, 0, end_width=4.0015)), curve('turn 1b', arc=90, left=raised_side('Left', 0, -1.5, start_width=4.0015)),
        straight('back', left=raised_side('Left', -1.5, -1.5)), curve('turn 2', left=raised_side('Left', -1.5, -1.5))])),
    # front in three pieces flattened so along its left wall, the ground an import kept 2 m below the road all along
    ('sides-flattened-off-ground-csr', '--game csr --experimental oval/oval.xml', track('oval', [straight('front', 40, left=raised_side('Left', -2, 0)),
        straight('front b', 20, left=raised_side('Left')), straight('front c', 40, left=raised_side('Left', 0, -2)),
        curve('turn 1', left=raised_side('Left', -2, -2)), straight('back', left=raised_side('Left', -2, -2)), curve('turn 2', left=raised_side('Left', -2, -2))],
        root_extra=[GEO]), {'top': kept_ground()}),
    # the ground at the road's level all along: flat is where it is (only the pieces' slopes down to front's ends are off it)
    ('sides-flattened-on-ground-csr', '--game csr --experimental oval/oval.xml', track('oval', [straight('front', 40, left=raised_side('Left', -2, 0)),
        straight('front b', 20, left=raised_side('Left')), straight('front c', 40, left=raised_side('Left', 0, -2)),
        curve('turn 1', left=raised_side('Left', -2, -2)), straight('back', left=raised_side('Left', -2, -2)), curve('turn 2', left=raised_side('Left', -2, -2))],
        root_extra=[GEO]), {'top': kept_ground(0)}),
    # CSR, experimental: an imported track out and back 40 m apart, 726 m round, with no barrier between the two: too long
    # for the import to zip as a hairpin, so barriers need to be added
    ('barriers-missing-csr', '--game csr --experimental oval/oval.xml', track('oval', long_oval(), root_extra=[GEO]), {'top': imported_barriers()}),
    # one drawn between them in the 2D view; walls there; a lap short enough to be zipped (366 m); no import: not reported
    ('barriers-missing-drawn-csr', '--game csr --experimental oval/oval.xml', track('oval', long_oval(), root_extra=[GEO]), {'top': imported_barriers(drawn=True)}),
    ('barriers-missing-walls-csr', '--game csr --experimental oval/oval.xml', track('oval', long_oval(right='wall'), root_extra=[GEO]), {'top': imported_barriers()}),
    ('barriers-missing-short-csr', '--game csr --experimental oval/oval.xml', track('oval', long_oval(120), root_extra=[GEO]), {'top': imported_barriers()}),
    ('barriers-missing-not-imported-csr', '--game csr --experimental oval/oval.xml', track('oval', long_oval(), root_extra=[GEO])),
    # no barriers at all: said once for the track, however short
    ('barriers-none-csr', '--game csr --experimental oval/oval.xml', track('oval', long_oval(120, left='invisible'), root_extra=[GEO]), {'top': imported_barriers()}),
    # without the experimental preference the import zips nothing: not reported
    ('barriers-missing-not-experimental-csr', '--game csr oval/oval.xml', track('oval', long_oval(), root_extra=[GEO]), {'top': imported_barriers()}),
    # CSR builds a track in doubles when its header asks for it: saving keeps it with the experimental preference on
    ('loader-precision-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', header_extra=[text('loader precision', 'double')])),
    # and without it: the game builds the track with it, so saving keeps it whenever a track has it
    ('loader-precision-not-experimental-csr', '--game csr --show saving oval/oval.xml', track('oval', header_extra=[text('loader precision', 'double')])),
    # Speed Dreams doesn't read it: saving for Speed Dreams removes it
    ('loader-precision-sd', '--game sd --show saving oval/oval.xml', track('oval', header_extra=[text('loader precision', 'double')])),
    # CSR, experimental: the walls square to the sides' edges; kept for CSR, removed for the others
    ('wall-width-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', header_extra=[text('wall width', 'edge')])),
    ('wall-width-sd', '--game sd --show saving oval/oval.xml', track('oval', header_extra=[text('wall width', 'edge')])),
    ('border-variable-width-past-curve-center-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(turn1=curve('turn 1', radius=20,
        right=side('Right', border=[num('start width', 0.5, 'm'), num('end width', 12, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'curb')])),
        turn2=curve('turn 2', radius=20)))),
    # CSR, experimental: a border's strips (BorderStrip), laid out from the road's edge: the border's own curb up to the first
    # strip's distance, a plan, a wall with a fence on its middle, the pit stands' plan, a second wall, and the last strip out to
    # the border's outer edge (a pit wall); kept on saving
    ('border-strips-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 6, 'm'), num('height', 0.05, 'm'), text('surface', 'road'), text('style', 'curb'), strips(
            [num('start distance', 0.5, 'm'), num('start width', 1, 'm'), text('surface', 'road')],
            [text('style', 'wall'), num('start width', 0.3, 'm'), num('start height', 1, 'm'), text('surface', 'wall'), num('fence height', 2.5, 'm'),
                text('fence position', 'middle')],
            [num('start width', 2, 'm'), text('surface', 'road')],
            [text('style', 'wall'), num('start width', 0.3, 'm'), num('start height', 1, 'm'), text('surface', 'wall')],
            [text('surface', 'grass')])]))))),
    # a curb strip and a standalone fence (no width: the strip after it starts where it stands); kept on saving
    ('border-strips-curb-fence-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [num('start distance', 1, 'm'), text('style', 'curb'), num('start width', 0.5, 'm'), num('end width', 0.8, 'm'), num('start height', 0.05, 'm'),
                text('surface', 'curb')],
            [num('start width', 1, 'm'), text('surface', 'road')],
            [text('style', 'fence'), num('fence height', 2, 'm'), text('fence style', 'fence2'), text('fence surface', 'wall')],
            [text('surface', 'grass')])]))))),
    # distances on a strip other than the first, a strip without widths that isn't the last, and a last strip with widths
    ('border-strips-layout-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [num('start distance', 0.5, 'm'), text('surface', 'road')],
            [num('start distance', 1, 'm'), num('start width', 1, 'm'), text('surface', 'road')],
            [num('start width', 1, 'm'), text('surface', 'grass')])]))))),
    # a style, a fence style and a fence position the game doesn't know, and keys a style doesn't use
    ('border-strips-unknown-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [text('style', 'kerb'), num('start width', 0.5, 'm'), text('surface', 'curb')],
            [text('style', 'wall'), num('start width', 0.3, 'm'), num('fence height', 2, 'm'), text('fence style', 'net'), text('fence position', 'top')],
            [num('start width', 1, 'm'), num('start height', 0.1, 'm'), num('fence height', 2, 'm'), text('fence position', 'front')],
            [text('style', 'fence'), num('start width', 1, 'm'), text('surface', 'road')],
            [text('surface', 'grass')])]))))),
    # a wall's fence keys with no fence height (no fence), and sizes less than 0
    ('border-strips-negative-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [num('start distance', -0.5, 'm'), num('end distance', 0.5, 'm'), num('start width', -1, 'm'), num('end width', 1, 'm')],
            [text('style', 'wall'), num('start width', 0.3, 'm'), num('start height', -1, 'm'), text('fence surface', 'wall')],
            [text('style', 'fence'), num('fence height', -2, 'm')],
            [text('surface', 'grass')])]))))),
    # strips past the border's outer edge, and a wall with no side beyond it
    ('border-strips-past-edge-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', start=0, end=0, border=[num('width', 2, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [num('start distance', 0.5, 'm'), num('start width', 1, 'm'), num('end width', 3, 'm')],
            [text('style', 'wall'), num('start width', 0.5, 'm')],
            [text('surface', 'grass')])]))))),
    # sizes less than 0: a border width and a curb border's height
    ('border-width-negative', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', -1, 'm'), num('height', -0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    # a curb sinking below the road (an FIA negative kerb): only CSR's experimental track builds one whole;
    # elsewhere it's reported, as is a wall border below the road in any game
    # a side's widths and a wall barrier's width less than 0, and a half width of the track's (CSR's variable track width)
    ('side-width-negative', SD, track('oval', oval(front=straight('front',
        right=side('Right', start=-2, end=4, barrier=[num('width', -0.5, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'wall')]))))),
    ('track-half-width-negative-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        extra=[num('width start left', -1, 'm'), num('width start right', 5, 'm'), num('width end left', 5, 'm'), num('width end right', 5, 'm')])))),
    ('border-height-negative-sd', SD, track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 1, 'm'), num('height', -0.05, 'm'), text('surface', 'curb'), text('style', 'curb')]))))),
    ('border-height-negative-wall-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('height', -1, 'm'), text('surface', 'wall'), text('style', 'wall')]))))),
    # a border's strips without the experimental preference: reported once, dropped on saving
    ('border-strips-not-experimental-csr', '--game csr oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [text('style', 'wall'), num('start distance', 1, 'm'), num('start width', 0.3, 'm')], [text('surface', 'grass')])]))))),
    # the run-off curb, wall and catch fence keys a border had before strips: no longer read, so saving removes them
    ('border-old-keys-csr', '--game csr --experimental --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), num('curb start width', 0.5, 'm'),
            num('wall start width', 1, 'm'), num('wall height', 1, 'm'), num('wall start distance', 2, 'm'), num('fence height', 2, 'm'),
            num('fence start distance', 2, 'm')]))))),
    # in games that don't build them (only CSR's version 4 track does): the editor doesn't read them, saving removes them
    ('border-strips-sd', '--game sd --show saving oval/oval.xml', track('oval', oval(front=straight('front',
        right=side('Right', border=[num('width', 4, 'm'), text('surface', 'road'), text('style', 'plan'), strips(
            [text('style', 'wall'), num('start distance', 1, 'm'), num('start width', 0.3, 'm')], [text('surface', 'grass')])]))))),

    # segments
    ('straight-no-length', SD, track('oval', oval(front=section('front', text('type', 'str'), text('surface', 'road'), *side('Left'), *side('Right'))))),
    ('straight-negative-length', SD, track('oval', oval(front=straight('front', -100)))),
    ('curve-radius-zero', SD, track('oval', oval(turn1=curve('turn 1', radius=0)))),
    ('curve-no-arc', SD, track('oval', oval(turn1=section('turn 1', text('type', 'rgt'), num('radius', 50, 'm'), text('surface', 'road'), *side('Left'), *side('Right'))))),
    ('curve-radius-less-than-half-width', SD, track('oval', oval(turn1=curve('turn 1', radius=3)))),
    ('curve-more-than-a-full-turn', SD, track('oval', oval(turn1=curve('turn 1', arc=540)))),
    ('curve-arc-over-limit', SD, track('oval', oval(turn1=curve('turn 1', arc=1980)))),
    ('steps-length-negative', SD, track('oval', oval(front=straight('front', extra=[num('profil steps length', -1, 'm')])))),
    ('steps-length-too-short', SD, track('oval', oval(front=straight('front', extra=[num('profil steps length', 0.01, 'm')])))),
    ('main-width-zero', SD, track('oval', main_width=0)),
    ('unknown-segment-type', SD, track('oval', oval(front=section('front', text('type', 'zigzag'), num('lg', 100, 'm'), text('surface', 'road'), *side('Left'), *side('Right'))))),

    # heights and banking
    ('height-start-and-left-right', SD, track('oval', oval(front=straight('front', extra=[num('z start', 0, 'm'), num('z start left', 1, 'm'), num('z start right', 1, 'm')])))),
    ('height-end-does-not-match-next', SD, track('oval', oval(front=straight('front', extra=[num('z start', 0, 'm'), num('z end', 5, 'm')]),
        turn1=curve('turn 1', extra=[num('z start', 2, 'm'), num('z end', 0, 'm')])))),
    ('height-last-does-not-match-first', SD, track('oval', oval(turn2=curve('turn 2', extra=[num('z end', 3, 'm')])))),
    ('banking-and-left-right-heights', SD, track('oval', oval(front=straight('front', extra=[num('banking start', 5, 'deg'), num('z start left', 1, 'm'), num('z start right', 0, 'm')])))),
    ('grade-and-end-heights', SD, track('oval', oval(front=straight('front', extra=[num('grade', 2, '%'), num('z end left', 1, 'm'), num('z end right', 1, 'm')])))),

    # sides, borders and barriers
    ('border-plan-with-height', SD, track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('height', 0.2, 'm'), text('surface', 'curb'), text('style', 'plan')]))))),
    ('border-style-unknown', SD, track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 0.5, 'm'), num('height', 0.05, 'm'), text('surface', 'curb'), text('style', 'kerb')]))))),
    ('barrier-fence-with-width', SD, track('oval', oval(front=straight('front',
        right=side('Right', barrier=[num('width', 0.5, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'fence')]))))),
    ('barrier-style-unknown', SD, track('oval', oval(front=straight('front',
        right=side('Right', barrier=[num('width', 0.25, 'm'), num('height', 1, 'm'), text('surface', 'wall'), text('style', 'hedge')]))))),
    ('barrier-wall-after-fence-no-width', SD, track('oval', oval(
        front=straight('front', right=side('Right', barrier=[num('height', 1, 'm'), text('surface', 'wall'), text('style', 'fence')])),
        turn1=curve('turn 1', right=side('Right', barrier=[num('height', 1, 'm'), text('surface', 'wall'), text('style', 'wall')]))))),
    ('side-reaches-curve-center', SD, track('oval', oval(turn1=curve('turn 1', radius=8, right=side('Right', start=10, end=10))))),
    # the terrain's edge crossing itself (CSR's and Speed Dreams' trackgen can't build it): the straights' right
    # sides, on the inside of the oval, reach past each other (the straights are 100 m apart): front's is 48 m wide,
    # back's widens from 30 to 65 m, so their outer edges cross. Back is 5 m higher, so the crossing check (sides less
    # than 2.5 m apart in height) doesn't report them
    ('terrain-edge-crosses-csr', '--game csr oval/oval.xml', track('oval', raised_oval(front_right=side('Right', start=48, end=48),
        back_right=side('Right', start=30, end=65)))),
    # the two straights' right sides meeting on the oval's middle line (as a hairpin's zipper has its
    # legs' sides meet), the back straight 5 m higher: their shared corners at two heights, a wall
    ('seam-step-csr', '--game csr oval/oval.xml', track('oval', raised_oval(front_right=side('Right', start=44.5, end=44.5),
        back_right=side('Right', start=44.5, end=44.5)))),
    # the two straights' right sides overlapping by 2 m in the oval's middle, the back straight 1 m
    # higher: each side's outer edge runs over or under the other's, a step the game shows
    ('side-overlap-csr', '--game csr oval/oval.xml', track('oval', raised_oval(front_right=side('Right', start=45.5, end=45.5),
        back_right=side('Right', start=45.5, end=45.5), rise=1))),
    # the same, with no barrier on front's right side: trackgen leaves that side out of the terrain's edge
    ('terrain-edge-no-barrier-csr', '--game csr oval/oval.xml', track('oval', raised_oval(
        front_right=side('Right', start=48, end=48, barrier=[text('style', 'no barrier')]), back_right=side('Right', start=30, end=65)))),
    # geometry an import or an edit gets wrong (regressions): a segment left a few centimetres long by a split
    ('segment-too-short', SD, track('oval', [straight('front', length=99.98), straight('tiny', length=0.02), curve('turn 1'),
        straight('back'), curve('turn 2')])),
    # a side whose outer edge is 6 m above the road 4 m out, all round: a cliff
    ('side-too-steep-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(*[kind(name, left=crack_side(rise=6))
        for kind, name in ((straight, 'front'), (curve, 'turn 1'), (straight, 'back'), (curve, 'turn 2'))]))),
    # a side's width measured to the wrong barrier, or none
    ('side-too-wide', SD, track('oval', oval(front=straight('front', left=side('Left', 150, 150))))),
    # front's and back's sides in the infield 0.2 m apart (fences, with no width): trackgen's terrain goes round both
    # edges as one outline, with a sliver between them it can't fill (an import keeps them 0.3 m apart)
    ('sides-too-near', SD, track('oval', oval(front=straight('front', right=side('Right', 44.4, 44.4, barrier=[text('style', 'fence')])),
        back=straight('back', right=side('Right', 44.4, 44.4, barrier=[text('style', 'fence')]))))),
    # 0.3 m apart
    ('sides-near-enough', SD, track('oval', oval(front=straight('front', right=side('Right', 44.35, 44.35, barrier=[text('style', 'fence')])),
        back=straight('back', right=side('Right', 44.35, 44.35, barrier=[text('style', 'fence')]))))),
    # their sides meeting, as a hairpin's zipper's do (no barrier: trackgen leaves them out of the terrain's outline): not too near
    ('sides-zipped-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(
        front=straight('front', right=side('Right', 44.5, 44.5, barrier=[text('style', 'no barrier')])),
        back=straight('back', right=side('Right', 44.5, 44.5, barrier=[text('style', 'no barrier')]))))),
    # CSR, experimental: a border is a few metres wide, a run-off wider than a car paved
    ('border-too-wide-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 8, 'm'), text('surface', 'asphalt'), text('style', 'plan')]))),
        surfaces=[surface('road', 'road.png'), surface('grass', 'grass.png'), surface('curb', 'curb.png'), surface('wall', 'wall.png'),
            surface('asphalt', 'road.png')])),
    ('runoff-border-not-paved-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 3, 'm'), text('surface', 'grass'), text('style', 'plan')]))))),
    # the pit side from the pit entry to the exit is the exception; a paved run-off may be wider than a car
    ('border-wide-pit-side-csr', '--game csr --experimental oval/oval.xml', track('oval', oval(front=straight('front',
        left=side('Left', border=[num('width', 3, 'm'), text('surface', 'asphalt'), text('style', 'plan')]),
        right=side('Right', border=[num('width', 8, 'm'), text('surface', 'grass'), text('style', 'plan')]))),
        surfaces=[surface('road', 'road.png'), surface('grass', 'grass.png'), surface('curb', 'curb.png'), surface('wall', 'wall.png'),
            surface('asphalt', 'road.png')], pits=pit_section())),
    # grip: a barrier with no grip isn't reported, a road with none is
    ('surface-no-grip', SD, track('oval', surfaces=[grip('road', 'road.png', friction=0), surface('grass', 'grass.png'),
        surface('curb', 'curb.png'), grip('wall', 'wall.png', friction=0)])),
    ('surface-low-friction', SD, track('oval', surfaces=[grip('road', 'road.png', friction=0.1), surface('grass', 'grass.png'),
        surface('curb', 'curb.png'), grip('wall', 'wall.png', friction=0.1)])),
    ('surface-no-friction', SD, track('oval', surfaces=[surface('road', 'road.png'), grip('grass', 'grass.png', friction=None, rolling=None),
        grip('curb', 'curb.png', rolling=None), surface('wall', 'wall.png')])),
    ('surface-absurd-grip-values', SD, track('oval', surfaces=[grip('road', 'road.png', rolling=2), grip('grass', 'grass.png', roughness=-1, wavelength=0),
        grip('curb', 'curb.png', rolling=-0.1), surface('wall', 'wall.png')])),
    # a value too large to be a number (1e999: the games read it as infinity too), and a huge one
    # (a camera's height has no check of its own, and the pit style is a whole number)
    ('value-too-large', SD, track('oval', oval(front=straight('front', length='1e300'), turn1=curve('turn 1', radius='1e999')),
        [camera('cam 1', 'front', 'front', 'back', height='1e999'), camera('cam 2', 'back', 'back', 'front')], pits=pit_section(**{'pit style': '1e999'}))),
    ('value-not-a-number', SD, track('oval', cameras=[camera('cam 1', 'front', 'front', 'back', height='nan'), camera('cam 2', 'back', 'back', 'front')])),
    ('surface-not-defined', SD, track('oval', oval(front=section('front', text('type', 'str'), num('lg', 100, 'm'), text('surface', 'gravel'), *side('Left'), *side('Right'))))),

    # names
    ('segment-name-twice', SD, track('oval', [straight('front'), curve('turn'), straight('back'), curve('turn')],
        [camera('cam 1', 'front', 'front', 'back'), camera('cam 2', 'back', 'back', 'front')])),
    ('segment-name-with-slash', SD, track('oval', [straight('front/a'), curve('turn 1'), straight('back'), curve('turn 2')],
        [camera('cam 1', 'back', 'back', 'back')])),
    ('surface-name-twice', SD, track('oval', surfaces=[surface('road', 'road.png'), surface('grass', 'grass.png'),
        surface('curb', 'curb.png'), surface('wall', 'wall.png'), surface('road', 'road.png')])),

    # cameras
    ('no-cameras', SD, track('oval', cameras=[])),
    ('camera-no-segment', SD, track('oval', cameras=[section('cam 1', num('to right', -5, 'm'), num('to start', 10, 'm'), num('height', 5, 'm'),
        text('fov start', 'front'), text('fov end', 'front'))])),
    ('camera-unknown-segment', SD, track('oval', cameras=[camera('cam 1', 'hairpin', 'front', 'front')])),
    ('camera-below-ground', SD, track('oval', cameras=[camera('cam 1', 'front', 'front', 'front', height=-2)])),
    ('camera-no-height', SD, track('oval', cameras=[section('cam 1', text('segment', 'front'), num('to right', -5, 'm'), num('to start', 10, 'm'),
        text('fov start', 'front'), text('fov end', 'front'))])),
    ('camera-length-on-a-curve', SD, track('oval', cameras=[section('cam 1', text('segment', 'turn 1'), num('to right', -5, 'm'),
        num('to start', 40, 'm'), num('height', 5, 'm'), text('fov start', 'front'), text('fov end', 'front'))])),
    ('camera-past-the-end-of-a-curve', SD, track('oval', cameras=[section('cam 1', text('segment', 'turn 1'), num('to right', -5, 'm'),
        num('to start', 270, 'deg'), num('height', 5, 'm'), text('fov start', 'front'), text('fov end', 'front'))])),
    ('camera-never-used', SD, track('oval', cameras=[camera('cam 1', 'front', 'front', 'back'), camera('cam 2', 'back', 'front', 'front')])),
    ('camera-covers-part-of-the-lap', SD, track('oval', cameras=[camera('cam 1', 'front', 'front', 'back')])),

    # pits
    ('pits', SD, track('oval', pits=pit_section())),
    ('pit-no-entry', SD, track('oval', pits=pit_section(entry=None))),
    ('pit-unknown-start', SD, track('oval', pits=pit_section(start='paddock'))),
    ('pit-no-side', SD, track('oval', pits=pit_section(side=None))),
    ('pit-side-unknown', SD, track('oval', pits=pit_section(side='middle'))),
    ('pit-segments-out-of-order', SD, track('oval', pits=pit_section(entry='turn 1', exit='turn 2'))),
    ('pits-on-a-curve', SD, track('oval', pits=pit_section(entry='front', start='turn 1', end='turn 1', exit='back'))),
    # the pit side widens along the pits
    ('pits-not-parallel', SD, track('oval', oval(front=straight('front', right=side('Right', start=4, end=8))), pits=pit_section())),

    # files
    ('background-image-missing', SD, track('oval', graphic_extra=[text('background image', 'background.png')])),
    # in a game's data folder, as the game has it, the surfaces' textures are looked for too
    ('texture-missing', IN_GAME, track('oval'), {'omit': ['grass.png'], 'where': 'game/tracks/road', 'top': DATA_FOLDER}),
    ('texture-in-data-folder', IN_GAME, track('oval'), {'omit': ['grass.png'], 'where': 'game/tracks/road', 'top': dict(DATA_FOLDER, **{'game/data/textures/grass.png': None})}),
    # a default surface can't be changed in the editor: the message is about the first segment that uses it
    ('surface-default-no-grip', IN_GAME, with_default_surfaces(track('oval', oval(back=straight('back', surface='barrier')))),
        {'where': 'game/tracks/road', 'top': dict(DATA_FOLDER, **{'game/data/tracks/surfaces.xml':
            '<?xml version="1.0" encoding="UTF-8"?>\n<!-- the default surfaces: a barrier has no grip on purpose -->\n'
            + grip('barrier', 'barrier.png', friction=0) + '\n', 'game/data/textures/barrier.png': None})}),
    ('texture-full-path', SD, track('oval', surfaces=[surface('road', '/somewhere/else/road.png'), surface('grass', 'grass.png'),
        surface('curb', 'curb.png'), surface('wall', 'wall.png')])),
    ('3d-description-missing', SD, track('oval'), {'ac': False}),
    ('relief-file-missing', SD, track('oval', terrain=text('relief file', 'oval-relief.ac'))),
    # a building's relief line across front's right side, outside the lap (the side's outer edge is
    # trackgen's y = 100 there): trackgen can't build the terrain
    ('relief-crosses-terrain-edge-csr', '--game csr oval/oval.xml', track('oval', terrain=text('relief file', 'oval-relief.ac')),
        {'add': {'oval-relief.ac': 'AC3Db\nMATERIAL "" rgb 0 0 1  amb 0.2 0.2 0.2  emis 0 0 0  spec 0.5 0.5 0.5  shi 10  trans 0\nOBJECT world\nkids 1\nOBJECT poly\nname "osm-building-way-1"\ndata 8\nexterior\nnumvert 5\n100 0 -98\n104 0 -98\n104 0 -102\n100 0 -102\n100 0 -98.5\nnumsurf 1\nSURF 0x02\nmat 0\nrefs 5\n0 0 0\n1 0 0\n2 0 0\n3 0 0\n4 0 0\nkids 0\n'}}),
    # two relief lines outside the lap crossing each other
    ('relief-lines-cross-csr', '--game csr oval/oval.xml', track('oval', terrain=text('relief file', 'oval-relief.ac')),
        {'add': {'oval-relief.ac': 'AC3Db\nMATERIAL "" rgb 0 0 1  amb 0.2 0.2 0.2  emis 0 0 0  spec 0.5 0.5 0.5  shi 10  trans 0\nOBJECT world\nkids 2\nOBJECT poly\nname "line-a"\ndata 8\nexterior\nnumvert 2\n100 0 -80\n110 0 -90\nnumsurf 1\nSURF 0x02\nmat 0\nrefs 2\n0 0 0\n1 0 0\nkids 0\nOBJECT poly\nname "line-b"\ndata 8\nexterior\nnumvert 2\n100 0 -90\n110 0 -80\nnumsurf 1\nSURF 0x02\nmat 0\nrefs 2\n0 0 0\n1 0 0\nkids 0\n'}}),
    # accc's group distances (Export ACC): they have to rise from group 1 to group 3, each more than 0
    ('acc-group-distances-not-rising', SD, track('oval', terrain='\n'.join([num('acc group 1 distance', 500, 'm'),
        num('acc group 2 distance', 300, 'm'), num('acc group 3 distance', 1000, 'm')]))),
    ('acc-group-distance-zero', SD, track('oval', terrain=num('acc group 1 distance', 0, 'm'))),
    ('object-map-missing', SD, track('oval', terrain=section('Object Maps', section('map 1', text('object map', 'object-map1.png'))))),
    ('object-model-missing', SD, track('oval', objects=section('tree', text('object', 'tree.ac'), num('color', '0x00FF00'), text('orientation type', 'random')))),
    ('object-color-twice', SD, track('oval', objects=section('tree', text('object', 'tree.ac'), num('color', '0x00FF00')) + '\n'
        + section('bush', text('object', 'tree.ac'), num('color', '0x00FF00'))), {'add': {'tree.ac': 'AC3Db\nOBJECT world\nkids 0\n'}}),
    # a multi-texture (.acc) model, as accc writes it: its texture is the base layer's (missing here); the empty
    # layers are accc's unquoted placeholder, and the games draw neither normal nor specular layers
    # an .acc object's base layer is its texture, not the last layer, and placeholder layers aren't textures
    ('texture-layers-acc', '--game sd --show objects oval/oval.xml', track('oval', objects=section('tree', text('object', 'tree.acc'), num('color', '0x00FF00')),
        terrain=section('Object Maps', section('map 1', text('object map', 'object-map1.png')))),
        {'green': ['object-map1.png'], 'add': {'broken.png': 'not a png\n', 'tree.acc': 'AC3Db\nMATERIAL "m" rgb 1 1 1 amb 1 1 1 emis 0 0 0 spec 0 0 0 shi 0 trans 0\nOBJECT world\nkids 1\n'
            'OBJECT poly\nname "leaf"\ntexture "broken.png" base\ntexture empty_texture_no_mapping tiled\ntexture empty_texture_no_mapping skids\n'
            'texture empty_texture_no_mapping shad\ntexture empty_texture_no_mapping normal\ntexture empty_texture_no_mapping specular\n'
            'numvert 3\n0 0 0\n1 0 0\n0 1 0\nnumsurf 1\nSURF 0x20\nmat 0\nrefs 3\n0 0 0\n1 1 0\n2 0 1\nkids 0\n'}}),
    ('texture-not-an-image', '--game sd --show objects oval/oval.xml', track('oval', objects=section('tree', text('object', 'tree.ac'), num('color', '0x00FF00')),
        terrain=section('Object Maps', section('map 1', text('object map', 'object-map1.png')))),
        {'green': ['object-map1.png'], 'add': {'broken.png': 'not a png\n', 'tree.ac': 'AC3Db\nMATERIAL "m" rgb 1 1 1 amb 1 1 1 emis 0 0 0 spec 0 0 0 shi 0 trans 0\nOBJECT world\nkids 1\n'
            'OBJECT poly\nname "leaf"\ntexture "broken.png"\nnumvert 3\n0 0 0\n1 0 0\n0 1 0\nnumsurf 1\nSURF 0x20\nmat 0\nrefs 3\n0 0 0\n1 1 0\n2 0 1\nkids 0\n'}}),

    # files the checker can't read, and what it reads differently than they say
    ('not-xml', SD, 'this is not a track file\n'),
    ('empty-file', SD, ''),
    ('no-main-track', SD, '<?xml version="1.0" encoding="UTF-8"?>\n<params name="oval" type="param" mode="mw">\n'
        '  <section name="Header">\n    <attstr name="name" val="oval"/>\n    <attstr name="category" val="road"/>\n    <attnum name="version" val="4"/>\n  </section>\n</params>\n'),
    ('number-written-as-text', SD, track('oval').replace('<attnum name="lg" unit="m" val="100"/>', '<attstr name="lg" val="100"/>', 1)),
    ('number-not-a-number', SD, track('oval').replace('<attnum name="lg" unit="m" val="100"/>', '<attnum name="lg" unit="m" val="long"/>', 1)),
    ('key-twice', SD, track('oval').replace('<attnum name="lg" unit="m" val="100"/>', '<attnum name="lg" unit="m" val="100"/>\n        <attnum name="lg" unit="m" val="120"/>', 1)),

    # where the track crosses itself
    ('crossing-flat', SD, track('oval', figure_eight())),
    ('crossing-climbs-over', SD, track('oval', figure_eight(climb=6))),
    ('crossing-bridge-torcs', '--game torcs oval/oval.xml', track('oval', figure_eight(climb=6))),
    ('crossing-too-low-for-a-bridge-torcs', '--game torcs oval/oval.xml', track('oval', figure_eight(climb=3),
        terrain=num('crossing bridge thickness', 2.5, 'm'))),
    # a loop of exactly a full turn, flat, between front and turn 1: it ends where it starts
    ('crossing-full-turn', SD, track('oval', [straight('front'), curve('loop', arc=360, radius=30, kind='lft'), curve('turn 1'),
        straight('back'), curve('turn 2')])),

    # whether it can be driven: grade, banking, crests and dips
    ('profile-too-steep-dirt', SD, track('oval', hill(45), category='dirt')),
    ('profile-steep-dirt', SD, track('oval', hill(25), category='dirt')),
    ('profile-crest-and-dip', SD, track('oval', hill(15, linear=True))),
    # the back straight banks to 20 degrees and back again in 10 m each way
    ('profile-banking-changes-fast', SD, track('oval', [straight('front'), curve('turn 1'), straight('back', 80),
        straight('bank', 10, extra=[num('banking start', 0, 'deg'), num('banking end', 20, 'deg')]),
        straight('unbank', 10, extra=[num('banking start', 20, 'deg'), num('banking end', 0, 'deg')]), curve('turn 2')])),
    ('profile-banking', SD, track('oval', oval(turn1=curve('turn 1', extra=[num('banking start', 40, 'deg'), num('banking end', 40, 'deg')])))),

    # the track menu's pictures
    ('menu-map-missing-torcs', '--game torcs oval/oval.xml', track('oval'), {'omit': ['oval.png']}),
    ('menu-map-not-an-image-torcs', '--game torcs oval/oval.xml', track('oval'), {'omit': ['oval.png'], 'add': {'oval.png': 'not a png\n'}}),
    ('menu-pictures-missing', SD, track('oval'), {'omit': ['oval.png', 'outline.png']}),
    ('menu-preview-jpg', SD, track('oval'), {'omit': ['oval.png'], 'add': {'oval.jpg': 'not a jpg\n'}}),

    # the checker's options
    ('option-unknown', '--game sd --bogus oval/oval.xml', track('oval')),
    ('option-game-unknown', '--game monaco oval/oval.xml', track('oval')),
    ('no-track-file', '--game sd missing/missing.xml', track('oval')),
    ('pattern', '--game sd */*.xml', track('oval')),
    ('show-saving', '--game sd --show saving oval/oval.xml', track('oval', main_extra=[num('friction bonus', 2)])),
    ('format-github', '--game sd --format github oval/oval.xml', track('oval', oval(turn1=curve('turn 1', radius=0)), cameras=[])),
    ('baseline', '--game sd --baseline known.txt oval/oval.xml', track('oval', oval(turn1=curve('turn 1', radius=3)), cameras=[]),
        {'top': {'known.txt': '# Track editor check baseline 2: one message per line, the track (the category its file has, its folder and file), a tab, then the message\n'
            'road/oval/oval.xml\tNo cameras. The game\'s TV views will show the cars from 120 m above the track.\n'}}),
]

if __name__ == '__main__':
    names = set()
    for entry in CASES:
        case, args, xml = entry[:3]
        options = entry[3] if len(entry) > 3 else {}
        assert case not in names, case
        names.add(case)
        # the textures, and the track menu's pictures: TORCS's map oval.png (also Speed Dreams' and CSR's
        # preview) and Speed Dreams' and CSR's outline.png
        files = [f for f in ('road.png', 'grass.png', 'curb.png', 'wall.png', 'oval.png', 'outline.png') if f not in options.get('omit', ())]
        write(case, args, xml, files=files, ac=options.get('ac', True), where=options.get('where', ''),
            out=OUT + '-waiting' if options.get('waiting') else None)
        for file in options.get('green', ()):
            png(os.path.join(OUT, case, 'oval', file), (0, 255, 0), 1)
        for file, content in options.get('add', {}).items():
            with open(os.path.join(OUT, case, 'oval', file), 'w', newline='\n') as f:
                f.write(content)
        for file, content in options.get('top', {}).items():
            path = os.path.join(OUT, case, file)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            if content is None:
                png(path)
                continue
            with open(path, 'w', newline='\n') as f:
                f.write(content)
    print('%d cases written to %s' % (len(CASES), OUT))
