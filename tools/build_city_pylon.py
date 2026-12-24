"""Deterministic City Pylon authoring/export. Requires Python 3, Pillow and numpy.

The bbmodel is the editable deliverable; JSON parts are renderer inputs, not a
replacement for a BlockEntityRenderer. Run from any directory.
"""
from pathlib import Path
import base64
import json
import math
import uuid
import zipfile
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'art/city_pylon'
OUT.mkdir(parents=True, exist_ok=True)
NS = 'createcityexpansioncore'
ASSETS = OUT / 'runtime/assets' / NS
PARTS = ASSETS / 'models/block/city_pylon'
TEX = ASSETS / 'textures/block'
PARTS.mkdir(parents=True, exist_ok=True)
TEX.mkdir(parents=True, exist_ok=True)

def uid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'createcityexpansioncore/city_pylon/' + name))

def save(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')

# Each 16px tile uses the block's texel scale. Frame bevels and metal wear
# live on the atlas, leaving the raised parts for moving assemblies.
IRON = '1c1c23 2a2931 38383f 46454c 53535b 62636a 757579 90918e b4b2a1'
BRASS = '5b3325 85492f 9e613c bb7c43 d4954a e7aa56 f5c46b ffdb83 fff0a3'
OAK = '1c1517 30201b 432a1f 573720 6a472b 7d5531 906338 a57949 ba905a'
TEAL = '101e24 122c32 193d42 235057 317773 4cad98 6ed8b2 99f0c7 d8ffe0'
GLASS = '10151c 161e24 1a272d 23363a 2a4143 334f4d 3e5955 496160 56716b'
GLOW = {'screen', 'indicator', 'green', 'amber', 'red'}
atlas = Image.new('RGBA', (64, 64))
emissive = Image.new('RGBA', (64, 64))
tiles = {}

def tile(name, palette, rows, lit=None):
    tx, ty = len(tiles) % 4 * 16, len(tiles) // 4 * 16
    tiles[name] = (tx, ty)
    assert len(tiles) <= 16 and len(rows) <= 16 and max(map(len, rows)) <= 16
    for target, ramp in ((atlas, palette), (emissive, lit)):
        if not ramp:
            continue
        colors = [tuple(bytes.fromhex(c)) + (255,) for c in ramp.split()]
        for y in range(16):
            row = rows[y % len(rows)]
            for x in range(16):
                target.putpixel((tx+x, ty+y), colors[int(row[x % len(row)])])

tile('steel', IRON, [
    '55566654445565', '44334443334454', '43333454333434', '43344444334434',
    '44433333334444', '45333444333434', '44333333333344', '44445544334444',
    '43333444333334', '43444333344434', '44443334443334', '33334333333343',
    '33223333322233', '22212222222122'])
tile('brass', BRASS, ['5676655676','4544555445','3444445544','3233333433'])
tile('post', IRON, ['22','57','35','34','44','35','34','34','46','12'])
tile('dark', IRON, ['111121','011101','111111','211112'])
tile('oak', OAK, [
    '0111111110','1332232331','1243343431','1343243441','1333243431',
    '1243343341','1344343441','1343243431','1332232331','0111111110'])
tile('hatch', IRON, [
    '3565555653','4733333374','4311111134','4355445534','4311111134',
    '4344554434','4311111134','4333333334','3733333373','2333333332'])
tile('gear', BRASS, ['5665','4234','3323','2332'])
tile('shaft', '26282a 373a39 494d4b 5a5e5a 696f69 80877d 959a8b a9ada2 c2c3ad',
     ['7665','6434','5333','4322'])
# Crenellated city gate. The unpowered glass carries a faint etched silhouette.
tile('screen', GLASS, ['0111111110','2832882381','3766776671','2666336661',
                       '1552222551','0111111110'], TEAL)
tile('indicator', GLASS, ['5665','7876','6554','3443'], TEAL)
for name, dim, bright in (
        ('green','19342b 26533e 396d50','27945e 5ede96 b1ffbe'),
        ('amber','522d19 814420 ac6730','e28530 ffc552 fff199'),
        ('red','421e21 692a28 9f4133','b63432 f36044 ffab6e')):
    tile(name, dim, ['21','10'], bright)
tile('foot', IRON, ['46755555555764','37433344333473','12211111111221'])
tile('lip', BRASS, ['268765556872','145545545541','123332233321'])
tile('rim', BRASS, ['67','56','45','55','44','32'])
atlas.save(OUT / 'city_pylon.png')
emissive.save(OUT / 'city_pylon_emissive.png')
atlas.save(TEX / 'city_pylon.png')
emissive.save(TEX / 'city_pylon_emissive.png')

groups, nodes, elements, materials, membership = {}, {}, [], {}, {}
def group(name, parent=None, pivot=(8, 0, 8)):
    groups[name] = {'name': name, 'origin': list(pivot), 'rotation': [0, 0, 0],
                    'uuid': uid(name), 'export': True, 'isOpen': True,
                    'visibility': True, 'color': len(groups) % 8}
    nodes[name] = {'uuid': uid(name), 'isOpen': True, 'children': []}
    membership[name] = []
    if parent:
        nodes[parent]['children'].append(nodes[name])

group('city_pylon_root')
for name in ('base', 'main_body', 'front_panel', 'top_module', 'mechanical_section', 'side_details', 'back_panel'):
    group(name, 'city_pylon_root')
for name in ('screen_frame', 'screen_surface', 'status_lamp_green', 'status_lamp_amber', 'status_lamp_red', 'selector_knob'):
    group(name, 'front_panel', (4.5,4,1.5) if name == 'selector_knob' else (8,9,2))
group('top_ring', 'top_module', (8,13.75,8))
group('top_indicator', 'top_module', (8,14.75,8))
group('small_gear', 'mechanical_section', (8,7.5,8))

FACES = ('north', 'east', 'south', 'west', 'up', 'down')
def cube(g, name, a, b, mat, rotation=None, *, surfaces=None):
    dx, dy, dz = [b[i]-a[i] for i in range(3)]
    faces = {}
    for face in FACES:
        w, h = (dx, dy) if face in ('north', 'south') else (dz, dy) if face in ('east', 'west') else (dx, dz)
        tx, ty = tiles[(surfaces or {}).get(face, mat)]
        uv = [tx, ty, tx+max(w, 1), ty+max(h, 1)]
        if mat in ('green','amber','red'):
            uv = [tx,ty,tx+2,ty+2]
        elif mat == 'indicator':
            uv = [tx,ty,tx+4,ty+4]
        faces[face] = {'uv': uv, 'texture': 0}
    el = {'name': name, 'type': 'cube', 'uuid': uid(name), 'from': list(a), 'to': list(b),
          'autouv': 0, 'box_uv': False, 'rescale': False, 'locked': False,
          'rotation': rotation or [0, 0, 0], 'origin': list(groups[g]['origin']),
          'faces': faces, 'color': list(groups).index(g) % 8, 'visibility': True, 'export': True}
    elements.append(el)
    materials[el['uuid']] = mat
    nodes[g]['children'].append(el['uuid'])
    membership[g].append(el)

# A single cast foot and a recessed timber core. The 10px bays leave room
# for a full turn of both ends of the same horizontal axle.
cube('base', 'cast_foot', (1,0,1), (15,3,15), 'foot', surfaces={'up':'steel'})
cube('main_body', 'oak_core', (3.5,3,3), (12.5,12,13), 'oak')
cube('main_body', 'cap', (2,12,2), (14,13,14), 'lip', surfaces={'up':'steel'})
for x in (2,12):
    for z in (2,12):
        cube('main_body', f'post_{x}_{z}', (x,3,z), (x+2,12,z+2), 'post')
        cube('side_details', f'shoe_{x}_{z}', (x-.125,3,z-.125), (x+2.125,4,z+2.125), 'steel')
cube('back_panel', 'vent', (4,3,13), (12,12,13.75), 'hatch')
cube('back_panel', 'hatch_lock', (6,4,13.75), (10,6,14), 'brass')
cube('back_panel', 'latch', (7,4,14), (9,5,14.5), 'shaft')

# Recessed 10 x 6 glass, a cast brass bezel and a two-pixel switch panel.
cube('front_panel', 'instrument_case', (4,3,2), (12,12,3), 'dark')
cube('screen_frame', 'lintel', (2,12,1.5), (14,13,2), 'lip')
cube('screen_frame', 'sill', (2,5,1.5), (14,6,2), 'gear', surfaces={'up':'brass'})
for x in (2,13):
    cube('screen_frame', f'jamb_{x}', (x,6,1.5), (x+1,12,2), 'rim')
cube('screen_surface', 'gate_glass', (3,6,1.875), (13,12,2), 'screen')
cube('front_panel', 'switch_plate', (3,3,1.625), (13,5,2), 'dark')
cube('selector_knob', 'selector_axle', (3.75,3.25,1.375), (5.25,4.75,1.625), 'shaft')
cube('selector_knob', 'brass_grip', (3.5,3.625,1), (5.5,4.375,1.375), 'brass')
for name,x in (('green',10.25), ('amber',8.25), ('red',6.25)):
    cube('status_lamp_'+name, 'lens_'+name, (x,3.25,1.375), (x+1.5,4.75,1.625), name)

# Local X is the shaft axis. Separate teeth meet the wheel at the rim;
# the diagonal pair uses vanilla 45-degree element rotations.
for side in ('west', 'east'):
    def wheel_part(name, a, b, material, angle=0):
        if side == 'west':
            a,b = (16-b[0],a[1],a[2]), (16-a[0],b[1],b[2])
        cube('small_gear', side+'_'+name, a, b, material, [angle,0,0])

    wheel_part('wheel', (12.5,5.625,6.125), (13.5,9.375,9.875), 'gear')
    wheel_part('rim', (12.55,5.625,6.125), (13.45,9.375,9.875), 'gear', 45)
    for angle in (0,45):
        for i,(y,z,Y,Z) in enumerate(((9.25,7.25,11.125,8.75),(3.875,7.25,5.75,8.75),
                                      (6.75,9.75,8.25,11.625),(6.75,4.375,8.25,6.25))):
            wheel_part(f'tooth_{angle}_{i}', (12.625,y,z), (13.375,Y,Z), 'brass', angle)
    wheel_part('boss', (13.5,6.125,6.625), (13.875,8.875,9.375), 'dark')
    wheel_part('shaft', (13.875,6.5,7), (14.5,8.5,9), 'shaft')

# The ring turns on the roof around the stationary lantern. Its square
# opening clears the lens corners even with the ring at 45 degrees.
cube('top_module', 'thrust_plate', (4,13,4), (12,13.25,12), 'dark')
cube('top_module', 'beacon_seat', (6,13.25,6), (10,14,10), 'shaft')
cube('top_indicator', 'beacon_glass', (6.5,14,6.5), (9.5,15.5,9.5), 'indicator')
cube('top_module', 'beacon_cap', (6,15.5,6), (10,16,10), 'steel')
for name,x,z,X,Z in (('north',4,4,12,5),('south',4,11,12,12),
                      ('west',4,5,5,11),('east',11,5,12,11)):
    cube('top_ring', 'crown_'+name, (x,13.25,z), (X,14.25,Z), 'brass', surfaces={'up':'lip'})
cube('top_ring', 'crown_index', (7,14.25,4), (9,14.75,5), 'shaft')

texture = {'path':'city_pylon.png','name':'city_pylon.png','folder':'block','namespace':NS,
           'id':'0','uuid':uid('atlas'),'render_mode':'default','render_sides':'auto',
           'mode':'bitmap','saved':True,'relative_path':'city_pylon.png',
           'uv_width':64,'uv_height':64,'width':64,'height':64,
           'source':'data:image/png;base64,'+base64.b64encode((OUT/'city_pylon.png').read_bytes()).decode()}

def animation(name, length, loop, tracks):
    animators = {}
    for g, keys in tracks.items():
        frames = []
        for t, r in keys:
            frames.append({'channel':'rotation','data_points':[dict(zip(('x','y','z'),map(str,r)))],
                           'uuid':uid(f'{name}/{g}/{t}'),'time':t,'color':-1,'interpolation':'linear'})
        animators[uid(g)] = {'name':g,'type':'bone','keyframes':frames}
    return {'uuid':uid(name),'name':name,'loop':loop,'length':length,'snapping':20,
            'override':False,'animators':animators}

model = {'meta':{'format_version':'5.0','model_format':'free','box_uv':False},
         'name':'city_pylon','model_identifier':'city_pylon','visible_box':[1,1,0],
         'resolution':{'width':64,'height':64},'elements':elements,'groups':list(groups.values()),
         'outliner':[nodes['city_pylon_root']], 'textures':[texture],
         'animations':[
             animation('idle_mechanical_reference',60,'loop',{
                 'top_ring':[(0,[0,0,0]),(60,[0,360,0])],
                 'small_gear':[(0,[0,0,0]),(60,[-720,0,0])]}),
             animation('open_mechanical_reference',1.5,'once',{
                 'selector_knob':[(0,[0,0,0]),(.4,[0,0,22.5]),(1.5,[0,0,0])],
                 'top_ring':[(0,[0,0,0]),(1.5,[0,24,0])]}),
             animation('level_up_mechanical_reference',1.6,'once',{
                 'selector_knob':[(0,[0,0,0]),(.4,[0,0,-22.5]),(.8,[0,0,0]),(1.6,[0,0,0])]})]}
save(OUT/'city_pylon.bbmodel', model)

ANIMATED = ['screen_surface','status_lamp_green','status_lamp_amber','status_lamp_red',
            'top_ring','top_indicator','small_gear','selector_knob']
def java_element(el):
    # Emissive offsets must not move the source, preview or inventory cuboids.
    result = {'from':el['from'].copy(),'to':el['to'].copy(),'faces':{
        face:{'uv':[v/4 for v in data['uv']],'texture':'#atlas'} for face,data in el['faces'].items()}}
    for axis, angle in zip('xyz',el['rotation']):
        if angle:
            result['rotation'] = {'origin':el['origin'],'axis':axis,'angle':angle,'rescale':False}
    return result

def java_model(els, emissive_texture=False):
    parts = [java_element(e) for e in els]
    if emissive_texture:
        # Keep the cutout just in front of the solid glass. Block tessellation
        # samples world lighting, so bake full brightness into these quads.
        for part in parts:
            part['shade'] = False
            part['neoforge_data'] = {'block_light':15, 'sky_light':15, 'ambient_occlusion':False}
            for axis in (0,2):
                part['from'][axis] -= .01
                part['to'][axis] += .01
    return {'ambientocclusion':not emissive_texture,
            'textures':{'atlas':NS+':block/city_pylon'+('_emissive' if emissive_texture else ''),
                        'particle':NS+':block/city_pylon'},
            'elements':parts}

static = [e for g, els in membership.items() if g not in ANIMATED for e in els]
save(PARTS/'static_body.json',java_model(static))
for g in ANIMATED:
    save(PARTS/(g+'.json'),java_model(membership[g]))
    if all(materials[e['uuid']] in GLOW for e in membership[g]):
        save(PARTS/(g+'_emissive.json'),java_model(membership[g],True))
# Complete inventory/off-state fallback; runtime world rendering must use the parts.
inventory = java_model(elements)
inventory['gui_light'] = 'side'
inventory['display'] = {
    'gui':{'rotation':[30,225,0],'translation':[0,0,0],'scale':[.68,.68,.68]},
    'ground':{'rotation':[0,0,0],'translation':[0,3,0],'scale':[.3,.3,.3]},
    'fixed':{'rotation':[0,180,0],'translation':[0,0,0],'scale':[.65,.65,.65]},
    'thirdperson_righthand':{'rotation':[75,45,0],'translation':[0,2.5,0],'scale':[.375]*3},
    'firstperson_righthand':{'rotation':[0,45,0],'translation':[0,0,0],'scale':[.4]*3}}
save(PARTS/'inventory.json',inventory)
manifest = {'units':'1/16 block', 'front':'north (-Z)', 'bounds':[[1,0,1],[15,16,15]],
            'atlas_size':[64,64],'animated_groups':ANIMATED,
            'groups':{g:{'pivot':v['origin'],'cube_count':len(membership[g])} for g,v in groups.items()},
            'static_model':NS+':block/city_pylon/static_body',
            'runtime_parts':{g:NS+':block/city_pylon/'+g for g in ANIMATED},
            'emissive_groups':['screen_surface','status_lamp_green','status_lamp_amber','status_lamp_red','top_indicator']}
save(OUT/'integration_manifest.json',manifest)

# Orthographic, textured, depth-buffered render of the actual cube geometry.
# These are previews, not fabricated screenshots of Blockbench/Minecraft.
FACE_CORNERS = {'north':[0,1,2,3],'south':[5,4,7,6],'west':[4,0,3,7],
                'east':[1,5,6,2],'up':[3,2,6,7],'down':[4,5,1,0]}
def rotate(points, pivot, angles):
    points = np.array(points,float)-pivot
    for axis, degrees in enumerate(angles):
        t = math.radians(degrees)
        c,s = math.cos(t),math.sin(t)
        m = np.eye(3)
        j,k = [(1,2),(2,0),(0,1)][axis]
        m[j,j]=m[k,k]=c; m[j,k]=-s; m[k,j]=s
        points = points @ m.T
    return points+pivot

def render(filename, azimuth, elevation, active=True):
    W,H = 800,850
    color = np.zeros((H,W,3),dtype=np.uint8); color[:]=(27,33,37)
    depth = np.full((H,W),-np.inf)
    a,e = math.radians(azimuth),math.radians(elevation)
    right=np.array([-math.cos(a),0,math.sin(a)])
    toward=np.array([-math.sin(a)*math.cos(e),math.sin(e),-math.cos(a)*math.cos(e)])
    up=np.cross(toward,right)
    center=np.array([8,7.5,8]); scale=34
    base_tex=np.array(atlas)[:,:,:3]; glow_tex=np.array(emissive)[:,:,:3]
    light=np.array([-.4,.85,-.6]); light/=np.linalg.norm(light)
    for el in elements:
        x,y,z=el['from']; X,Y,Z=el['to']
        verts=rotate([[x,y,z],[X,y,z],[X,Y,z],[x,Y,z],[x,y,Z],[X,y,Z],[X,Y,Z],[x,Y,Z]],np.array(el['origin']),el['rotation'])
        for face, ids in FACE_CORNERS.items():
            vs=verts[ids]
            normal=np.cross(vs[1]-vs[0],vs[2]-vs[0]); normal/=np.linalg.norm(normal)
            # FACE_CORNERS have inward winding; invert for front-face culling.
            normal=-normal
            if normal@toward <= 0: continue
            shade=.63+.37*max(0,normal@light)
            mat=materials[el['uuid']]
            tex=glow_tex if active and mat in ('screen','green','indicator') else base_tex
            if active and mat in ('screen','green','indicator'): shade=1
            p=vs-center
            proj=np.stack([W/2+p@right*scale,H/2-p@up*scale,p@toward],axis=1)
            u,v,U,V=el['faces'][face]['uv']
            # The north face of a Java block runs from +X to -X.
            if face not in ('up','down'):
                u,U=U,u
            elif face == 'up':
                v,V=V,v
            uv=np.array([[u,V],[U,V],[U,v],[u,v]])
            for inds in ([0,1,2],[0,2,3]):
                tri=proj[inds]; tuv=uv[inds]
                xmin=max(0,int(np.floor(min(tri[:,0])))); xmax=min(W-1,int(np.ceil(max(tri[:,0]))))
                ymin=max(0,int(np.floor(min(tri[:,1])))); ymax=min(H-1,int(np.ceil(max(tri[:,1]))))
                if xmin>xmax or ymin>ymax: continue
                xx,yy=np.meshgrid(np.arange(xmin,xmax+1)+.5,np.arange(ymin,ymax+1)+.5)
                x0,y0=tri[0,:2]; x1,y1=tri[1,:2]; x2,y2=tri[2,:2]
                den=(y1-y2)*(x0-x2)+(x2-x1)*(y0-y2)
                if abs(den)<1e-8:continue
                w0=((y1-y2)*(xx-x2)+(x2-x1)*(yy-y2))/den
                w1=((y2-y0)*(xx-x2)+(x0-x2)*(yy-y2))/den; w2=1-w0-w1
                zz=w0*tri[0,2]+w1*tri[1,2]+w2*tri[2,2]
                section=depth[ymin:ymax+1,xmin:xmax+1]
                mask=(w0>=-1e-7)&(w1>=-1e-7)&(w2>=-1e-7)&(zz>section)
                uu=np.clip((w0*tuv[0,0]+w1*tuv[1,0]+w2*tuv[2,0]).astype(int),0,63)
                vv=np.clip((w0*tuv[0,1]+w1*tuv[1,1]+w2*tuv[2,1]).astype(int),0,63)
                section[mask]=zz[mask]
                color[ymin:ymax+1,xmin:xmax+1][mask]=(tex[vv,uu]*shade).astype(np.uint8)[mask]
    im=Image.fromarray(color)
    d=ImageDraw.Draw(im)
    try: font=ImageFont.truetype('C:/Windows/Fonts/consola.ttf',16)
    except OSError: font=ImageFont.load_default()
    d.text((28,25),'CITY PYLON / GEOMETRY PREVIEW',font=font,fill=(193,176,139))
    d.text((28,H-48),'64px atlas | '+('idle lighting reference' if active else 'unpowered')+' | 1 block',font=font,fill=(133,151,155))
    im.save(OUT/filename)

render('preview_front.png',0,0)
render('preview_isometric.png',35,25)
render('preview_back.png',-145,23,False)
render('preview_off.png',35,25,False)

# Validate partition, UVs, pivots and geometric envelope at all ring angles.
ids=[e['uuid'] for e in elements]
assert len(ids)==len(set(ids))
assert len(static)+sum(len(membership[g]) for g in ANIMATED)==len(elements)
assert not set(e['uuid'] for e in static)&set(e['uuid'] for g in ANIMATED for e in membership[g])
world_parts = [part for name in ['static_body', *ANIMATED]
               for part in json.loads((PARTS/(name+'.json')).read_text(encoding='utf-8'))['elements']]
assert sorted(map(json.dumps, world_parts)) == sorted(map(json.dumps, inventory['elements']))
assert all(0<=v<=64 for el in elements for f in el['faces'].values() for v in f['uv'])
for el in elements:
    a,b=el['from'],el['to']
    assert all(a[i]<b[i] for i in range(3))
    vs=rotate([[x,y,z] for x in (a[0],b[0]) for y in (a[1],b[1]) for z in (a[2],b[2])], np.array(el['origin']),el['rotation'])
    assert np.min(vs)>=0 and np.max(vs)<=16, el['name']
for g,axis,angles in (('top_ring',1,range(360)), ('small_gear',0,range(360)),
                      ('selector_knob',2,[-22.5,22.5,*range(-22,23)])):
    pivot = np.array(groups[g]['origin'])
    for el in membership[g]:
        a,b = el['from'],el['to']
        vs = rotate([[x,y,z] for x in (a[0],b[0]) for y in (a[1],b[1]) for z in (a[2],b[2])],
                    np.array(el['origin']),el['rotation'])
        for angle in angles:
            rotation = [0,0,0]
            rotation[axis] = angle
            points = rotate(vs,pivot,rotation)
            assert points.min()>=0 and points.max()<=16, el['name']
            if g == 'small_gear':
                assert points[:,2].min()>4.125 and points[:,2].max()<11.875
                assert points[:,1].min()>3 and points[:,1].max()<12
            if g == 'selector_knob':
                assert points[:,1].min()>3 and points[:,1].max()<5
report={'cube_count':len(elements),'groups':len(groups),'animated_groups':len(ANIMATED),
        'checks':['unique UUIDs','nondegenerate cuboids','all UVs inside 64x64 atlas',
                  'inventory matches all solid parts','static/dynamic partition without duplicates',
                  'rotated geometry inside block',
                  'ring and side wheels through 360 degrees, selector through +/-22.5 degrees'],
        'limitations':['Offline geometry checks do not test the Minecraft renderer']}
save(OUT/'validation.json',report)
print(json.dumps(report,ensure_ascii=False,indent=2))
