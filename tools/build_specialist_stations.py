"""Generate the three specialist workstations and their editable Blockbench sources."""
from pathlib import Path
import base64
import copy
import json
import math
import struct
import uuid
import zlib

import build_trade_counters as art

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/createcityexpansioncore"
DATA = ROOT / "src/main/resources/data"
NS = "createcityexpansioncore:"
materials = {
    "brass": ("bf9458","metal"), "dark_iron": ("393f44","metal"),
    "steel": ("a0abb1","metal"), "rim": ("cdd0c3","metal"),
    "cream": ("ddd4b8","metal"), "blue": ("566e80","metal"),
    "oak": ("866044","wood"), "walnut": ("594133","wood"),
    "copper": ("b46b42","metal"), "verdigris": ("528479","metal"),
    "felt": ("894c49","cloth"), "linen": ("cebfa0","cloth"),
    "amber": ("daa044","metal"), "berry": ("a24960","metal"),
    "plum": ("654c76","metal"), "milk": ("eee4c9","metal"),
    "coal": ("332f30","metal"), "fire": ("ed8a38","metal"),
    "lens": ("acc5c0","metal"), "leather": ("765039","cloth")
}
art.TEXTURES = ASSETS / "textures/block/specialist"
for name,(color,pattern) in materials.items():
    art.texture(name,color,pattern)

def printed_plate(name, paper, ink, accent, strokes):
    """Paint a 32-pixel screen-printed plate, including its worn enamel rim."""
    size = 32
    pixels = [[paper for _ in range(size)] for _ in range(size)]
    for i in range(2, size-2):
        pixels[2][i] = pixels[-3][i] = pixels[i][2] = pixels[i][-3] = accent
    for path in strokes:
        for (x,y),(end_x,end_y) in zip(path,path[1:]):
            steps = max(abs(end_x-x),abs(end_y-y))
            for i in range(steps+1):
                pixels[round(y+(end_y-y)*i/steps)][round(x+(end_x-x)*i/steps)] = ink
    rows = b"".join(b"\x00"+bytes.fromhex("".join(row)) for row in pixels)
    def chunk(kind,data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))
    png = b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",size,size,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(rows))+chunk(b"IEND",b"")
    (art.TEXTURES/(name+".png")).write_bytes(png)

printed_plate("dairy_seal","e8ddba","335d60","83a99a",[
    [(15,5),(10,12),(9,16),(10,19),(13,21),(18,21),(21,18),(21,14),(15,5)],
    [(12,15),(12,17),(14,19)],[(7,25),(24,25)]])
printed_plate("arsenal_stamp","344956","f3daa4","9db2ab",[
    [(5,21),(5,12),(9,8),(13,12),(13,21),(5,21)],[(6,17),(12,17)],
    [(17,10),(25,10)],[(17,14),(22,14)],[(17,18),(25,18)],[(6,25),(25,25)]])

def kettle_textures():
    # Small clusters of chased highlights, patina at worn edges, cast-iron scale and hot coals.
    import random
    for name, palette in {
        "planished_copper": ("82432e","a65332","b96137","c97244","d88951","e99d65"),
        "lid_copper": ("ac603c","b86a43","c4744a","ce8051","d38555","d98d5e"),
        "stove_casting": ("343037","39333a","433b40","4b4245","584b49","655451"),
        "coal_bed": ("3b2630","6d2a26","a03723","d74a25","f77d2e","ffc45b")
    }.items():
        rng=random.Random(name)
        cells=[[rng.choice((1,2,2,3,3,4)) for _ in range(16)] for _ in range(16)]
        rows=bytearray()
        for y in range(32):
            rows.append(0)
            for x in range(32):
                tone=cells[y//2][x//2]
                if name=="coal_bed":
                    tone=(tone+2 if (x+2*y)%13<4 else tone-1)
                elif name=="planished_copper":
                    tone+=int((x+y//3)%11<3)-int((x+y//3)%11>8)
                elif name=="lid_copper":
                    tone=1+(x//8 if x<24 else 2)+int(tone==4)
                else:
                    tone+=rng.choice((0,0,0,-1,1))
                rows.extend(bytes.fromhex(palette[max(0,min(5,tone))]))
        def chunk(kind,data):
            return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))
        (art.TEXTURES/(name+".png")).write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",32,32,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(rows))+chunk(b"IEND",b""))

# Each stamp is a cross-section of the ingredient as seen through the jar.
# Dots leave the tinted liquid showing between fruit, seeds and pickles.
jar_contents = {
    "cherries": ("771e39","ad2941","e95056",[".oo.o.","ohhhoo","ohhooo",".oooo.","..oo.."]),
    "citrus": ("a35326","f19b37","ffe397",[".hhhh.","hooooh","hohhoh","hohooh",".hhhh."]),
    "plums": ("503454","875189","c98da6",["..oo..",".ohho.","ohhooo","ohoooo",".oooo.","..oo.."]),
    "gherkins": ("536239","849646","bbca73",["....oo","...oho","..ohho",".ooho.","ohoo..","ooo..."]),
    "peaches": ("a24d36","df8546","ffca75",["...hh.","..hhho",".hhhoo","ohhoo.",".ooo.."]),
    "peppers": ("8f4228","cf472a","fc9351",["oooo..",".ohoo.","..ohoo","...oho","....oo"])
}

def jar_texture(name,liquid,fruit,light,stamp):
    rows=bytearray()
    for y in range(16):
        rows.append(0)
        for x in range(16):
            color=liquid
            for ox,oy in ((1,2),(9,5),(3,10)):
                u,v=x-ox,y-oy
                if 0<=v<len(stamp) and 0<=u<len(stamp[v]):
                    color={"o":fruit,"h":light}.get(stamp[v][u],color)
            if x==2 and y in (2,3,4,7):
                color="f4ddba"
            if y==0 and 2<=x<=13:
                color=light
            rows.extend(bytes.fromhex(color))
    def chunk(kind,data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))
    (art.TEXTURES/("jar_"+name+".png")).write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",16,16,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(rows))+chunk(b"IEND",b""))

for ingredient,artwork in jar_contents.items():
    jar_texture(ingredient,*artwork)

def preserving_emblem(name, motif, palette, ground, edge, trim):
    """Center the hand-pixelled enamel motif inside a stepped, two-tone border."""
    ink_columns = [x for row in motif for x, pixel in enumerate(row) if pixel in palette]
    left, right = min(ink_columns), max(ink_columns)
    offset_x = (32 - (right - left + 1)) // 2 - left
    rows=bytearray()
    for y in range(32):
        rows.append(0)
        for x in range(32):
            dx,dy=min(x,31-x),min(y,31-y)
            color=ground
            if min(dx,dy)==0 or dx+dy<4:
                color=edge
            elif (min(dx,dy)==2 and dx+dy>5) or (dx==3 and dy==3):
                color=trim
            u,v=x-offset_x,y-(32-len(motif))//2
            if 0<=v<len(motif) and 0<=u<len(motif[v]):
                color=palette.get(motif[v][u],color)
            rows.extend(bytes.fromhex(color))
    def chunk(kind,data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))
    (art.TEXTURES/(name+".png")).write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",32,32,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(rows))+chunk(b"IEND",b""))

preserving_emblem("preserve_sign",[
    "     ddddddddddd","    dooooooooaood","    daaaaoaaoaaad","     ddddddddddd",
    "      kpppppppk","     kpppppppppk","    kpPpppppppppk","   kpPpppppppppppk",
    "   kpPrrrrrrrrrbpk","   kpRrrRRrrrrrbpk","   kpRrrrrrrrrrbpk","   kpreeeeeeeerbpk",
    "   kpreelllelerbpk","   kpreelllleerbpk","   kpreerRreeerbpk","   kpreerreeeerbpk",
    "   kpreeeeeeeerbpk","   kpRrrrrrrrrrbpk","   kpRrrrrrrrrrbpk","   kpprrrrrrrbbppk",
    "    kpppppppppppk","     kkkkkkkkkkk"
],dict(d="603c35",o="bd683f",a="f3bd6e",k="584744",p="a5b9a0",P="fff3ce",
       r="ac2845",R="e65056",b="791d39",e="f4d99d",l="567747"),
    "eed9ab","98684d","b37355")

preserving_emblem("kettle_berry_badge",[
    "             ss","            st","    gggg   st  gggg","    glllg st  glllg",
    "     gLllgst gllLg","      glllssglllg","       gggssgggg","         ss s",
    "       bbb   bbb","      bhrrb bhrRb","     bhRRrrbhRRrrb","     brRrrrbrrrrrb",
    "      brrrb  brrb","       bbbbbb bb","         bhRrb","        bhRRrrb",
    "        brrrrrb","         brrrb","          bbb"
],dict(s="534b32",t="8d753f",g="39563a",l="64823e",L="a6ab59",b="80273a",
       h="ff9a77",r="c4354a",R="e95457"),"dbad63","865934","f3d18a")
preserving_emblem("dairy_herd",[
    "                  h    h",
    "                 nhn  nhn",
    "                nnnnnnnn",
    "              nnnwwnnNNnn",
    "    nnnnnnnnnnnNNwwNNknNnn",
    "   nNNwwwNNNNNwwwNNNNNNNnnn",
    "  nNNwwwNNNNNNwwNNNNnnnwwwn",
    "  nNNNNNNwwwNNNNNNNn   nnnn",
    "  nnNNNNwwwNNNNNNNn",
    "  nnNNNNwwNNNNNNNNn",
    "  n nNNNNNNNNNNNNNn",
    " nn nNNNNnnnnnNNNNn",
    " nn nNnnNn    nNnnNn",
    "    nNn nn    nNn nn",
    "    nNn nn    nNn nn",
    "    nn   nn   nn   nn",
    "    kk   kk   kk   kk"
],dict(n="455974",N="688199",w="bbc2bc",k="333f52",h="ab9269"),"ecdbb3","92816a","77899a")
printed_plate("dairy_tube","ecdbb3","455974","a7aba1",[
    [(11,6),(20,6),(20,8),(11,8),(11,6)],[(13,9),(13,22),(15,25),(17,25),(19,22),(19,9)],
    [(14,16),(18,16)],[(15,18),(15,22)]])
printed_plate("dairy_cheese","ecdbb3","455974","a7aba1",[
    [(5,15),(20,8),(26,13),(26,22),(5,23),(5,15),(26,13)],[(10,18),(11,18),(11,19),(10,19)],
    [(17,16),(18,16)],[(20,20),(21,20),(21,19)],[(17,11),(19,11)]])
preserving_emblem("armory_pennant",[
    "                gg",
    "gggggggggggggggggggggg",
    " gyyyyyyyyyyyyyyyyyyg",
    "  gggggyyyyyyyyyyyyg",
    "       ggyyyyyyyggg",
    "         gyyyyyg",
    "          gyyyg",
    "          gyyyg",
    "         gyyyyyg",
    "       ggyyyyyyygg",
    "      ggggggggggggg"
],dict(g="bb8c4c",y="f6d597"),"773e43","533038","c09a5c")
preserving_emblem("inspection_record",[
    "iiiiii      ii ii",
    "iiiiii      ii ii",
    "",
    "i  iiiiiiiiiiiiii",
    "   iiiii",
    "i  iiiiiiiii",
    "   iiiii",
    "i  iiiiii    ssss",
    "           ss    ss",
    "iiiiiiiii ss ssss ss",
    "          s    s   s",
    "ii iiiii  s s s    s",
    "          ss s    ss",
    "           ss    ss",
    "             ssss"
],dict(i="64717a",s="943c48"),"eddbb0","bdab87","c5b38f")
kettle_textures()

def build(name):
    pieces=[]
    def box(label,x,y,z,w,h,d,mat,angle=0,axis="z"):
        a=[round(n,3) for n in (x,y,z)]
        b=[round(n,3) for n in (x+w,y+h,z+d)]
        faces={}
        for f in art.FACES:
            u,v = (w,h) if f in ("north","south") else (d,h) if f in ("east","west") else (w,d)
            faces[f]={"uv":[0,0,min(16,u*2),min(16,v*2)],"texture":"#"+mat}
        e={"name":label,"from":a,"to":b,"faces":faces}
        if angle:e["rotation"]={"axis":axis,"angle":angle,"origin":[(i+j)/2 for i,j in zip(a,b)]}
        pieces.append(e)
    def roundel(label,x,y,z,w,h,d,mat):
        # Three adjoining strips form chamfered corners without coplanar top faces.
        cut=min(w,d)*.17
        box(label,x+cut,y,z,w-2*cut,h,cut,mat)
        box(label,x,y,z+cut,w,h,d-2*cut,mat)
        box(label,x+cut,y,z+d-cut,w-2*cut,h,cut,mat)
    def pull(x,y,z):
        for xx in (x,x+1.65):box("Handle lug",xx,y,z,.3,.45,.48,"brass")
        box("Handle",x,y+.12,z-.24,1.95,.27,.26,"brass")
    def dial(x,y,z):
        box("Gauge bezel",x,y,z,2.1,2.1,.4,"brass")
        box("Porcelain dial",x+.17,y+.17,z-.08,1.76,1.76,.1,"cream")
        for a,b in ((.29,.94),(.49,1.45),(1,1.62),(1.55,1.38)):
            box("Scale tick",x+a,y+b,z-.12,.14,.19,.05,"coal")
        box("Needle",x+.89,y+.73,z-.18,.13,.9,.06,"felt",-45)
    dairy=name=="dairy_bench"; kettle=name=="preserving_kettle"
    surface="cream" if dairy else "oak" if kettle else "walnut"
    for x in (.48,13.8):
        for z in (.55,13.65):
            box("Cast foot",x,0,z,1.72,.84,1.72,"dark_iron")
            box("Corner post",x+.17,.84,z+.17,1.38,6.96,1.38,"stove_casting" if kettle else "steel" if dairy else "walnut")
            box("Ferrule",x+.10,5.85,z+.1,1.52,.56,1.52,"brass")
    box("Bottom shelf",.45,1.05,.6,15.1,.62,14.8,"stove_casting" if kettle else surface)
    if kettle:
        box("Side preparation board",9.04,6.82,.28,6.78,.75,15.42,"oak")
    else:
        box("Work surface",.18,7.45,.28,15.64,.78,15.42,surface)
    if not kettle:
        box("Cabinet carcass",.86,1.67,1.12,14.28,5.77,13.82,surface)
        for x in (1.07,8.09):
            for y,h in (((5.12,1.91),) if dairy else ((1.94,2.95),(5.12,1.91))):
                box("Drawer shadow",x,y,.94,6.84,h,.22,"dark_iron")
                box("Drawer face",x+.10,y+.10,.84,6.64,h-.20,.17,surface)
                pull(x+2.4,y+h*.52,.49)
        if dairy:
            box("Backboard",.52,8.23,14.44,14.96,6.74,1.0,surface)
            box("Capped rail",.4,14.97,14.31,15.2,.5,1.25,"brass")
    if dairy:
        def enamel(face,texture):
            pieces[-1]["faces"][face]={"uv":[0,0,16,16],"texture":"#"+texture}

        box("Lower door recess",1.08,1.85,.88,13.82,3.19,.27,"blue")
        for x,w in ((1.19,3.21),(4.55,6.88),(11.58,3.21)):
            box("Cream enamel door",x,1.97,.71,w,2.93,.22,"cream")
        box("Herd cartouche",6.55,2.10,.60,2.65,2.65,.15,"cream")
        enamel("north","dairy_herd")
        for x in (3.62,11.84):
            box("Door latch",x,3.20,.43,.42,1.07,.31,"brass")
        for x,face in ((.66,"west"),(15.11,"east")):
            box("Side access panel",x,2.05,2.23,.23,4.43,11.45,"blue")
            xx=x+(-.09 if face=="west" else .15)
            box("Recessed enamel insert",xx,2.23,2.44,.18,4.06,11.04,"cream")
            plate_x=xx-.09 if face=="west" else xx+.16
            box("Side herd cartouche",plate_x,2.41,6.95,.11,3.68,3.68,"cream")
            enamel(face,"dairy_herd")
        box("Side towel rail",.26,6.15,3.84,.36,.36,5.65,"brass")
        box("Linen over rail",.18,3.17,4.57,.21,3.32,3.83,"linen")
        for y in (3.43,3.82):
            box("Woven blue stripe",.12,y,4.59,.07,.19,3.79,"blue")

        # Offset the churns in depth so the rear lid shows above the smaller one.
        for cx,cz,diam,height in ((3.20,10.80,4.68,6.60),(7.85,8.98,3.55,5.18)):
            bottom=8.23
            def course(label,width,portion,finish):
                nonlocal bottom
                thick=height*portion
                roundel(label,cx-width/2,bottom,cz-width/2,width,thick,width,finish)
                bottom+=thick
            for label,relative,portion,finish in (
                    ("Rolled base",1.0,.06,"rim"),("Churn body",.98,.53,"steel"),
                    ("Rounded shoulder",.92,.085,"rim"),("Tapered shoulder",.79,.075,"steel"),
                    ("Narrow neck",.66,.13,"steel"),("Lid seam",.73,.04,"dark_iron"),
                    ("Locking lid",.80,.08,"rim")):
                course(label,diam*relative,portion,finish)
            for xx in (cx-.76,cx+.47):
                box("Lid grip lug",xx,bottom,cz-.20,.29,.44,.42,"brass")
            box("Raised lid grip",cx-.76,bottom+.44,cz-.2,1.52,.25,.42,"brass")
            box("Front clasp",cx-.24,8.23+height*.72,cz-diam*.42,.48,height*.22,.24,"brass")
            badge_size=height*.35
            box("Herd maker mark",cx-badge_size/2,8.23+height*.17,cz-diam*.49-.10,badge_size,badge_size,.13,"cream")
            enamel("north","dairy_herd")
            # Two standoffs and an outer bow leave daylight inside each bail.
            for sign in (-1,1):
                side=cx+sign*diam*.49
                outer=side+sign*.65
                for yy in (.43,.66):
                    box("Bail bracket",min(outer,side)-.09,8.23+height*yy,cz-.22,.83,.24,.44,"brass")
                box("Bail bow",outer-.115,8.23+height*.43+.24,cz-.22,.23,height*.23-.24,.44,"brass")
        for i,icon in enumerate(("dairy_seal","dairy_tube","dairy_cheese")):
            box("Milk assay pictogram",12.48-2.53*i,12.12,14.04,2.48,2.51,.30,"cream")
            enamel("north",icon)
        box("Sample rack",9.55,8.23,9.12,5.32,.37,2.25,"oak")
        for i in range(4):
            x=9.94+i*1.18
            box("Milk sample",x,8.6,9.65,.68,2.04,.68,"milk")
            box("Tube neck",x,10.64,9.65,.68,.52,.68,"lens")
            box("Cork",x-.04,11.16,9.61,.76,.28,.76,"oak")
        box("Rack crossbar",9.58,9.32,9.35,5.26,.31,.3,"brass")
        roundel("Balance base",8.7,8.23,2.1,5.4,.54,2.9,"dark_iron")
        box("Balance upright",11.15,8.77,3.32,.44,3.25,.44,"brass")
        box("Scale beam",8.8,11.9,3.3,5.24,.26,.42,"brass")
        for x in (8.97,13.41):
            box("Pan hanger",x,10.22,3.38,.16,1.75,.17,"brass")
            roundel("Weighing dish",x-.76,10.03,2.64,1.76,.25,1.62,"brass")
        box("Record book",2.5,8.23,2.4,3.7,.36,2.9,"leather",-22.5,"y")
        box("Cream tile stripe",.6,12.42,14.35,14.8,.29,.12,"blue")
        # Enamel splashback, instrument rail and dairy thermometer.
        box("Sage enamel apron",.32,6.92,.40,15.36,.49,.52,"verdigris")
        box("Rolled worktop lip",.21,7.79,.12,15.58,.32,.18,"rim")
        box("Thermometer case",5.45,10.58,13.91,1.68,3.92,.58,"verdigris")
        box("Thermometer ivory scale",5.66,10.86,13.79,1.25,3.36,.16,"cream")
        box("Mercury column",6.02,11.15,13.68,.23,2.07,.13,"felt")
        for i in range(6):
            box("Temperature graduation",6.38,11.13+i*.48,13.72,.32 if i%2==0 else .19,.11,.10,"blue")
        box("Balance pivot housing",10.72,11.77,3.16,1.38,.82,.68,"blue")
        dial(10.30,9.17,2.87)
        for x in (8.97,13.41):
            for angle in (-22.5,22.5):
                box("Dish sling",x+(.36 if angle>0 else -.36),10.23,3.28,.11,1.65,.15,"steel",angle)
        box("Weight rack",1.18,8.23,6.10,4.8,.36,1.27,"blue")
        for i in range(3):
            x=1.46+i*1.47
            roundel("Calibration weight",x,8.59,6.21,1.02,.54+i*.22,1.02,"brass")
            box("Weight grip",x+.32,9.13+i*.22,6.55,.40,.27,.40,"rim")
    elif kettle:
        # The front aperture is physically open, with fuel and flames behind the door frame.
        iron="stove_casting"
        box("Ash drawer plinth",.24,1.67,.58,8.82,.89,12.75,iron)
        for x in (.36,7.72):
            box("Cast firebox jamb",x,2.56,.73,1.23,3.67,12.40,iron)
        box("Dark firebrick back",1.59,2.56,8.82,6.13,3.67,4.31,"coal")
        box("Ember bed",1.59,2.56,1.71,6.13,.48,7.11,"coal_bed")
        for x,h,z in ((1.88,1.54,2.30),(2.77,2.20,2.55),(3.70,2.85,2.68),(4.69,1.91,2.32),(5.58,2.53,2.58),(6.52,1.60,2.31)):
            box("Flame",x,3.04,z,.85,h,.70,"fire")
            box("Golden flame heart",x+.12,3.04,z-.09,.49,h*.57,.22,"amber")
        for x in (2.61,4.51,6.41):
            box("Fire grate bar",x,2.70,1.22,.26,3.32,.38,iron)
        box("Fire door sill",1.35,2.47,.52,6.65,.49,.66,iron)
        box("Fire door lintel",1.35,5.83,.52,6.65,.47,.66,iron)
        box("Ash drawer handle",3.62,1.90,.26,2.10,.46,.40,"brass")
        for x in (.78,8.02):
            for y in (2.76,5.42):
                box("Fire door stud",x,y,.55,.47,.47,.25,"brass")
        box("Cast stove crown",.18,6.23,.50,8.89,.67,12.80,iron)
        roundel("Kettle seating ring",.32,6.90,1.93,8.64,.46,8.64,iron)

        cx,cz=4.64,6.25
        def vessel_course(label,y,w,h,finish):
            # Five adjacent chords soften the silhouette of the dome and keep the rim continuous.
            for offset,depth,width in ((0,.12,.46),(.12,.18,.78),(.30,.40,1),(.70,.18,.78),(.88,.12,.46)):
                box(label,cx-width*w/2,y,cz-w/2+offset*w,width*w,h,depth*w,finish)
        for label,y,w,h,finish in (
                ("Heat-darkened skirt",7.36,7.78,.52,"copper"),("Copper belly",7.88,8.28,2.99,"planished_copper"),
                ("Rolled vessel flange",10.87,8.78,.56,"brass"),("Copper lid seat",11.43,8.53,.39,"copper")):
            vessel_course(label,y,w,h,finish)
        # Adjoining curved sections across the lid. Each has two pitched copper
        # faces under one broad crown; the only bright rim is the vessel flange.
        slope=math.radians(22.5)
        for offset,depth,width in ((0,.12,.46),(.12,.18,.78),(.30,.40,1),(.70,.18,.78),(.88,.12,.46)):
            half=4.18*width
            ridge=half*.24
            run=half-ridge
            edge_y=11.82+.65
            top=edge_y+run*math.tan(slope)
            z=cz+(offset-.5)*8.36
            dz=depth*8.36
            box("Copper crown",cx-ridge,11.82,z,2*ridge,top-11.82,dz,"lid_copper")
            for side in (-1,1):
                thickness=.88
                length=run/math.cos(slope)
                mx=cx+side*(half+ridge)/2-side*thickness*math.sin(slope)/2
                my=(edge_y+top)/2-thickness*math.cos(slope)/2
                # Fill the space under the pitch to the seat. Keep the inset copper
                # clear of the exterior faces so there are no coincident surfaces.
                for step in range(3):
                    inner=ridge+step*run/3
                    outer=inner+run/3
                    support_top=edge_y+(half-outer)*math.tan(slope)-.22
                    x=cx+(inner if side>0 else -outer)
                    box("Dome infill",x,11.81,z+.025,run/3,support_top-11.81,dz-.05,"copper")
                box("Sloping lid panel",mx-length/2,my-thickness/2,z,length,thickness,dz,"lid_copper",-side*22.5)
        for x in (3.28,5.45):
            box("Lid handle foot",x,13.79,5.83,.66,1.07,.84,"brass")
        box("Bridge handle",3.28,14.86,5.83,2.83,.46,.84,"brass")
        box("Preserver enamel badge",3.04,8.16,2.00,3.20,2.43,.18,"brass")
        pieces[-1]["faces"]["north"]={"uv":[0,0,16,16],"texture":"#kettle_berry_badge"}
        for x in (3.04,4.53,6.01):
            box("Flange rivet",x,11.00,1.76,.26,.29,.18,"copper")
        box("Steam riser foot",8.52,6.90,10.56,1.03,.72,1.03,"brass")
        box("Steam riser",8.65,7.62,10.69,.77,7.72,.77,iron)
        box("Return elbow",5.69,14.58,10.69,2.96,.76,.77,iron)
        box("Pipe over lid",5.69,14.58,7.42,.76,.76,3.27,iron)
        box("Lid inlet",5.69,13.46,7.42,.76,1.12,.77,iron)
        for x,z in ((5.58,8.9),(8.11,10.57)):
            box("Pipe collar",x,14.46,z,.99,.99,.99,"brass")
        dial(8.01,11.11,10.39)
        box("Valve bonnet",8.68,9.10,10.23,.68,.65,.5,"brass")
        for x,y,w,h in ((8.23,8.73,.32,1.36),(9.49,8.73,.32,1.36),(8.55,8.59,.94,.32),(8.55,9.91,.94,.32),(8.55,9.24,.94,.25)):
            box("Red handwheel",x,y,10.00,w,h,.3,"felt")

        box("Sign upright",10.16,7.57,13.2,.60,6.95,.68,iron)
        box("Sign rail",10.02,14.52,13.12,5.34,.56,.84,iron)
        for x in (11.01,14.46):
            box("Sign hanger",x,13.89,13.18,.29,.63,.33,"brass")
        box("Hanging preserve sign",10.86,10.98,13.09,4.17,2.91,.44,"linen")
        pieces[-1]["faces"]["north"]={"uv":[0,0,16,16],"texture":"#preserve_sign"}
        box("Tea towel",9.45,7.57,.30,3.70,.12,6.59,"linen")
        box("Hanging hem",9.45,6.42,.14,3.70,1.25,.16,"linen")
        for x in (9.86,12.49):
            box("Woven stripe",x,7.69,.30,.22,.04,6.58,"felt")
            box("Hem stripe",x,6.42,.09,.22,1.25,.05,"felt")
        # The front row reads through the door; the other three face the open side.
        for ingredient,x,z,w,h,neck,cap in (
                ("cherries",10.22,2.67,2.08,3.45,.72,"linen"),
                ("citrus",12.68,2.84,2.26,3.93,.80,"brass"),
                ("plums",14.37,5.08,2.12,3.18,.68,"linen"),
                ("gherkins",14.12,8.05,2.47,4.49,.72,"verdigris"),
                ("peaches",13.95,11.04,2.67,3.37,.83,"brass"),
                ("peppers",10.66,7.50,2.26,4.14,.61,"linen")):
            bottom=1.67
            glass="jar_"+ingredient
            for label,diam,portion,mat in (
                    ("Glass heel",.80,.07,"lens"),("Lower curve",.91,.10,glass),
                    ("Filled glass",1,.49,glass),("Shoulder",.91,.10,glass),
                    ("Glass neck",neck,.10,"lens"),("Lid collar",neck+.06,.04,"brass"),
                    ("Jar closure",neck+.13,.10,cap)):
                d=w*diam
                start=len(pieces)
                roundel(ingredient+" "+label,x-d/2,bottom,z-d/2,d,h*portion,d,mat)
                if mat==glass:
                    # Project one illustration across all strips and body courses.
                    for e in pieces[start:]:
                        for face in ("north","south","east","west"):
                            axis=0 if face in ("north","south") else 2
                            center=x if axis==0 else z
                            u0,u1=[(pt[axis]-center+w/2)*16/w for pt in (e["from"],e["to"])]
                            if face in ("north","east"):
                                u0,u1=16-u1,16-u0
                            v0,v1=[(.76-(pt[1]-1.67)/h)*16/.69 for pt in (e["to"],e["from"])]
                            e["faces"][face]["uv"]=[round(max(0,min(16,v)),3) for v in (u0,v0,u1,v1)]
                bottom+=h*portion
            if cap=="linen":
                box("Knotted cloth tie",x-.21,bottom-h*.15,z-w*neck/2-.12,.42,.27,.25,"brass")
        box("Jar shelf rail",9.03,1.69,.86,6.41,.43,.34,"brass")
        box("Lid tray",11.06,7.57,8.31,3.76,.39,3.04,"walnut")
        for z in (8.56,9.83):
            roundel("Spare jar lid",11.78,7.96,z,2.27,.30,1.25,"brass")
    else:
        box("Felt mat",1,8.23,1,14,.2,10.8,"felt")
        # Horizontal inspection sample on two padded saddles; the rack behind it
        # presents two other samples end-on, so the bench reads from either side.
        box("Cradle bed",.67,8.43,4.8,12.9,.46,3.82,"walnut")
        for x in (2.05,8.25):
            for z,tilt in ((5.06,-22.5),(7.64,22.5)):
                box("Felt lined saddle",x,8.90,z,1.05,1.52,.72,"leather",tilt,"x")

        def horizontal_band(label,x,length,radius,finish):
            # Stepped shoulders soften the cross section at Minecraft scale.
            y,z=11.12,6.73
            corner=radius*.42
            box(label,x,y-radius,z-corner,length,radius*2,corner*2,finish)
            for zz in (z-radius,z+corner):
                box(label,x,y-corner,zz,length,corner*2,radius-corner,finish)

        for label,x,length,radius,finish in (
                ("Case rim",.77,.49,1.89,"brass"),("Burnished case",1.26,3.06,1.74,"brass"),
                ("Identification collar",4.32,.52,1.78,"copper"),("Blue inspection sample",4.84,3.67,1.78,"blue"),
                ("Ivory recognition band",8.51,.62,1.77,"cream"),("Painted shoulder",9.13,1.07,1.62,"blue"),
                ("Ogive",10.20,1.0,1.36,"blue"),("Ogive taper",11.20,.95,1.02,"steel"),
                ("Silver nose",12.15,.72,.66,"rim"),("Rounded tip",12.87,.51,.32,"rim")):
            horizontal_band(label,x,length,radius,finish)

        box("Sample rack plinth",.74,8.23,9.40,14.48,.61,5.52,"dark_iron")
        box("Rack front rail",.92,8.84,9.72,14.08,1.11,.50,"walnut")
        box("Rack back rail",.92,8.84,14.01,14.08,1.11,.52,"walnut")
        for x in (1.03,14.12):
            box("End cleat",x,8.84,10.22,.76,1.35,3.79,"walnut")
        for cx,rise,paint in ((3.24,1.25,"felt"),(6.64,.35,"blue")):
            for y,w,h,mat in ((8.84,2.73,.36,"copper"),(9.20,2.53,1.72+rise,"brass"),
                              (10.92+rise,2.41,1.30,paint),(12.22+rise,2.36,.37,"cream"),
                              (12.59+rise,1.93,.78,paint),(13.37+rise,1.32,.74,paint),
                              (14.11+rise,.64,.54,"rim")):
                roundel("Upright display round",cx-w/2,y,12.12-w/2,w,h,w,mat)
        box("Cartridge tray",9.12,8.84,10.42,4.88,.58,3.51,"leather")
        for x in (9.99,11.52,13.05):
            for z in (11.29,12.91):
                roundel("Brass dummy cartridge",x-.49,9.42,z-.49,.98,1.82,.98,"brass")
                roundel("Copper tip",x-.37,11.24,z-.37,.74,.73,.74,"copper")
                box("Tip highlight",x-.15,11.97,z-.15,.30,.29,.30,"rim")
        box("Inspection lot plate",8.78,8.92,9.56,4.20,.91,.18,"steel")
        pieces[-1]["faces"]["north"]={"uv":[0,0,16,16],"texture":"#arsenal_stamp"}
        # The vise opens across the bench at the corner, leaving the sample in profile.
        box("Vise base",11.84,8.23,.53,3.68,.47,4.12,"dark_iron")
        box("Fixed jaw",13.95,8.70,.78,1.04,1.18,3.60,"verdigris")
        box("Moving jaw",12.06,8.70,.78,.94,1.18,3.60,"verdigris")
        for x in (12.74,13.88):
            box("Jaw insert",x,9.88,.65,.41,.41,3.86,"steel")
        box("Jaw slide",13.0,8.80,1.58,.95,.49,1.84,"rim")
        box("Lead screw boss",11.60,8.72,2.02,.50,.86,1.04,"dark_iron")
        box("Sliding bar",11.39,9.03,1.03,.28,.22,3.03,"rim")
        for z in (.86,4.06):
            box("Handle stop",11.32,8.94,z,.42,.40,.23,"brass")

        box("Leather docket board",2.25,8.43,1.03,4.75,.16,3.44,"leather")
        box("Inspection record",2.43,8.59,1.18,4.39,.10,3.12,"linen")
        pieces[-1]["faces"]["up"]={"uv":[0,0,16,16],"texture":"#inspection_record"}
        box("Document clip",4.02,8.69,3.99,1.27,.16,.42,"brass")
        roundel("Lamp foot",11.08,8.43,8.54,1.54,.38,1.22,"dark_iron")
        box("Lamp mast",11.62,8.81,8.92,.46,5.62,.46,"brass")
        roundel("Lamp swivel",11.42,14.43,8.72,.86,.54,.86,"dark_iron")
        box("Lamp arm",11.63,14.61,5.83,.44,.30,3.33,"brass")
        roundel("Lamp shade cap",11.33,14.11,5.55,1.04,.50,1.04,"verdigris")
        roundel("Lamp shade",10.80,13.55,5.00,2.1,.56,2.14,"verdigris")
        roundel("Lamp diffuser",10.97,13.47,5.17,1.76,.08,1.80,"cream")

        box("Fold over bench lip",6.39,8.23,.08,3.22,.12,.93,"felt")
        box("Arsenal pennant",6.39,3.72,.07,3.22,4.51,.17,"felt")
        pieces[-1]["faces"]["north"]={"uv":[0,0,16,16],"texture":"#armory_pennant"}
        for y,w in ((3.44,2.72),(3.16,2.04),(2.88,1.32),(2.64,.56)):
            box("Pointed cloth hem",8-w/2,y,.08,w,.28 if w>.56 else .24,.15,"felt")
        for x in (.24,14.60):
            for z in (.33,14.56):
                box("Brass corner cap",x,8.23,z,1.16,.16,1.08,"brass")
                box("Inset fastener",x+.35,8.39,z+.32,.30,.08,.30,"dark_iron")
    tex=sorted({face["texture"][1:] for e in pieces for face in e["faces"].values()})
    paths={m:NS+"block/specialist/"+m for m in tex}
    model=dict(parent="minecraft:block/block",textures=dict(particle=paths[surface],**paths))
    groups={}
    for element in pieces:
        label=element["name"]
        part="static"
        if label=="Scale beam": part="beam"
        elif label in ("Pan hanger","Weighing dish","Dish sling"):
            part="left_pan" if element["from"][0]<11.37 else "right_pan"
        elif label=="Needle": part="scale_needle" if dairy else "pressure_needle"
        elif label in ("Flame","Golden flame heart","Ember bed"): part="embers"
        elif label in ("Lamp swivel","Lamp arm","Lamp shade cap","Lamp shade"): part="lamp"
        elif label=="Lamp diffuser": part="diffuser"
        groups.setdefault(part,[]).append(element)
    for part,elements in groups.items():
        path=name if part=="static" else "specialist_motion/"+part
        if part=="embers":
            elements=copy.deepcopy(elements)
            for element in elements:
                for face in element["faces"].values(): face["tintindex"]=0
        art.save(ASSETS/"models/block"/(path+".json"),dict(**model,elements=elements))
    art.save(ASSETS/"models/item"/(name+".json"),dict(**model,elements=pieces))
    art.save(ASSETS/"blockstates"/(name+".json"),{"variants":{"facing="+f:{"model":NS+"block/"+name,"y":90*i} for i,f in enumerate(("north","east","south","west"))}})
    bb=copy.deepcopy(pieces)
    for i,e in enumerate(bb):
        rot=e.pop("rotation",None)
        if rot:e.update(origin=rot["origin"],rotation=[rot["angle"] if rot["axis"]==k else 0 for k in "xyz"])
        e.update(type="cube",uuid=str(uuid.uuid5(uuid.NAMESPACE_URL,name+str(i))))
        for face in e["faces"].values():face["texture"]=tex.index(face["texture"][1:])
    embedded=[dict(name=m,id=str(i),source="data:image/png;base64,"+base64.b64encode((art.TEXTURES/(m+".png")).read_bytes()).decode()) for i,m in enumerate(tex)]
    art.save(ROOT/"art/personnel"/(name+".bbmodel"),dict(meta=dict(format_version="4.10",model_format="free",box_uv=False),name=name,resolution=dict(width=16,height=16),elements=bb,outliner=[e["uuid"] for e in bb],textures=embedded))
    loot=DATA/"createcityexpansioncore/loot_table/blocks"
    (loot/(name+".json")).write_text((loot/"grafting_table.json").read_text().replace("grafting_table",name))
    recipe=DATA/"createcityexpansioncore/recipe"
    unique={"dairy_bench":"minecraft:bucket","preserving_kettle":"minecraft:cauldron","armorer_bench":"minecraft:iron_helmet"}[name]
    art.save(recipe/(name+".json"),dict(type="minecraft:crafting_shaped",pattern=[" U ","SPS","L L"],key={"U":{"item":unique},"S":{"item":"tfmg:heavy_plate"},"P":{"item":"minecraft:copper_ingot" if kettle else "minecraft:smooth_quartz" if dairy else "minecraft:leather"},"L":{"tag":"minecraft:planks"}},result={"id":NS+name}))
    print(name,len(bb))

if __name__=="__main__":
    for station in ("dairy_bench","preserving_kettle","armorer_bench"):
        build(station)
