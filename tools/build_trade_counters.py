"""Build editable Blockbench sources and Minecraft assets from the same pixel coordinates."""
import base64
import json
import math
import random
import struct
import uuid
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/createcityexpansioncore"
NS = "createcityexpansioncore:"
TEXTURES = ASSETS / "textures/block/trade_counter"
FACES = ("north", "east", "south", "west", "up", "down")
COLORS = dict(zip("white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black".split(),
                  "e8e5dc e28c32 b258aa 6db6ce e9bf49 88b448 d490a2 454951 979c99 42868e 785093 465f96 815a3d 607447 b43d35 272a2f".split()))


def save(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf8")


def texture(name, base, pattern):
    size = 32
    rgb = bytes.fromhex(base)
    rng = random.Random(name)
    rows = bytearray()
    for y in range(size):
        rows.append(0)
        for x in range(size):
            noise = rng.choice((-2, -1, 0, 0, 1, 2))
            alpha = 255
            if pattern == "wood":
                grain = math.sin(1.4*y + .55*math.sin(x*.26)) + .55*math.sin(y*.73 + x*.19)
                noise += round(8*grain) + (3 if (x//8+y//3)%4==1 else 0)
            elif pattern == "cloth":
                noise += (3 if x%4==1 else 0) - (4 if y%4==2 else 0)
            elif pattern == "metal":
                noise += (2 if y%7==2 else 0) + (2 if (x//5+y)%9==1 else 0)
            elif pattern == "glass":
                alpha = 9 + (19 if 8 < x < 15 and (x+y)%35 in (0,1) else 0)
            rows.extend(bytes(max(0,min(255,c+noise)) for c in rgb) + bytes([alpha]))
    def chunk(key,data):
        return struct.pack(">I",len(data))+key+data+struct.pack(">I",zlib.crc32(key+data))
    png = b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",size,size,8,6,0,0,0))+chunk(b"IDAT",zlib.compress(rows,9))+chunk(b"IEND",b"")
    TEXTURES.mkdir(parents=True,exist_ok=True)
    (TEXTURES/(name+".png")).write_bytes(png)


def build(market):
    name = "market_counter" if market else "mall_counter"
    count = 4 if market else 2
    default = "red" if market else "gray"
    finish = "cloth_" if market else "enamel_"
    pieces = []
    def box(label, a, b, mat, angle=0, axis="x", pivot=None, faces=FACES):
        pieces.append((label,a,b,mat,angle,axis,pivot or [(l+h)/2 for l,h in zip(a,b)],faces))

    if market:
        box("Recessed carcass",(2.45,.65,3.15),(29.55,11.78,12.9),"oak")
        for y in (.8,4.15,7.5):
            box("Front board",(2.7,y,2.6),(29.3,y+3.15,3.2),"wood")
            box("Back board",(2.7,y,12.85),(29.3,y+3.15,13.3),"wood")
            box("Left side board",(1.7,y,3.6),(2.5,y+3.15,12.3),"wood")
            box("Right side board",(29.5,y,3.6),(30.3,y+3.15,12.3),"wood")
        for x in (.7,29.3):
            for z,cap in ((1.6,24.6),(12.3,29.0)):
                box("Square post",(x,0,z),(x+2,cap,z+2),"oak")
                for y in (.4,10.7):
                    box("Brass post band",(x-.08,y,z-.08),(x+2.08,y+.8,z+2.08),"brass")
        for x,tilt in ((6,-45),(26,45)):
            box("Diagonal brace",(x-.68,-1.3,1.44),(x+.68,13.8,2.65),"oak",tilt,"z")
        box("Counter slab",(0,11.6,.7),(32,12.6,15),"wood")
        box("Front header",(.4,24.6,1.55),(31.6,25.60,3.65),"oak")
        box("Rear header",(.4,29.0,12.25),(31.6,30.035,14.35),"oak")
        for i in range(8):
            x=i*4
            mat="paint" if i%2==0 else "linen"
            # Both headers meet the underside of one pitched canvas plane.
            box("Pitched canvas",(x,24.96,0),(x+4,25.34,16/math.cos(math.pi/8)),mat,
                -22.5,pivot=(x,24.96,0))
            box("Front valance",(x,23.15,0),(x+4,25.08,.38),mat)
        for x in (.7,29.3):
            box("Rafter under canvas",(x+.1,23.97,.8),(x+1.9,24.955,16.65),"oak",
                -22.5,pivot=(x,24.96,0))
            box("Header corner plate",(x,23.26,-.10),(x+2,24.94,.39),"brass")
        # Tilted tray top through y=15.85 at z=6.5; high edge towards the back.
        for z in (2.5,6.5,10.5):
            underside=15.85+(z-6.5)*math.tan(math.pi/8)-1/math.cos(math.pi/8)
            box("Ramp bearer",(2.6,12.6,z),(29.4,underside+.02,z+.9),"oak")
        box("Divided ramp",(2.4,14.85,1.2),(29.6,15.85,12.8),"wood",-22.5,pivot=(16,15.85,6.5))
        for x in (2.25,11.25,20.25,29.25):
            box("Tray divider",(x,15.25,1.35),(x+.5,16.9,12.65),"oak",-22.5,pivot=(16,15.85,6.5))
        box("Front lip",(2.2,11.9,.82),(29.8,14.7,1.65),"oak")
        for x in (7,16,25):
            plaque(box,x,13.15,.76,8.3,"brass","slate")
    else:
        box("Plinth",(0,0,.3),(16,1.25,16),"paint")
        box("Recessed toe kick",(.45,1.25,1),(15.55,2.1,15.5),"paint")
        box("Base",(0,2.1,1.75),(16,4.62,16),"paint")
        box("Back panel",(.3,4.62,14.55),(15.7,23.1,15.9),"paint")
        box("Top cap",(0,22.9,7.65),(16,24,16),"paint")
        for slot in range(3):
            y=5.18+slot*6.08
            z=1.45+slot*2.52
            box("Shelf pan",(.6,y,z),(15.4,y+.5,14.65),"paint")
            box("Raised rear pad support",(1.85,y+.5,z+4.5),(14.15,y+1.62,z+5),"felt")
            box("Inclined pad",(1.75,y+.94,z+.65),(14.25,y+1.34,z+5.15),"felt",-22.5,pivot=(8,y+1.34,z+2.9))
            box("Folded lip",(.65,y-.65,z-.05),(15.35,y+.68,z+.4),"paint")
            plaque(box,8,y+.06,z-.15,9.3,"clip","ivory")
        # One piece of glazing, front and reverse faces only. No middle joint.
        # Front face runs from z=.1 at y=4.6 to z=7.68 at y=22.9.
        length=18.3/math.cos(math.radians(22.5))
        box("Continuous glazing",(.7,4.6,.1),(15.3,4.6+length,.19),"glass",22.5,pivot=(8,4.6,.1),faces=("north","south"))
        for x in (0,15.3):
            box("Glazing bead",(x,4.6,.1),(x+.7,4.6+length,.7),"paint",22.5,pivot=(8,4.6,.1))
            box("Rear pillar",(x,4.62,14.0),(x+.7,22.9,16),"paint")
            # Narrow horizontal courses form a tapered cheek hidden behind the sloped bead.
            for course in range(18):
                y=4.62+course
                nose=.47+(y-4.6)*math.tan(math.pi/8)
                box("Folded side panel",(x+.06,y,nose),(x+.64,y+1,14.2),"paint")
            for i in range(3):
                y=4.62+i*6.08
                z=1.5+i*2.52
                box("Side return",(x,y,z),(x+.7,y+1,14.1),"paint")

    materials = sorted({p[3] for p in pieces})
    paths={m:NS+"block/trade_counter/"+(finish+default if m=="paint" else m) for m in materials}
    parts={}
    bb=[]
    def coords(values): return [round(n,4) for n in values]
    def element(piece, offset):
        label,a,b,mat,angle,axis,piv,faces=piece
        sub=lambda v:coords([n-o for n,o in zip(v,offset)])
        widths=[b[i]-a[i] for i in range(3)]
        obj={"name":label,"from":sub(a),"to":sub(b),"faces":{}}
        for f in faces:
            u,v=(widths[0],widths[1]) if f in ("north","south") else ((widths[2],widths[1]) if f in ("east","west") else (widths[0],widths[2]))
            obj["faces"][f]={"texture":"#"+mat,"uv":coords([0,0,min(16,u),min(16,v)])}
        if angle: obj["rotation"]={"axis":axis,"angle":angle,"origin":sub(piv)}
        return obj
    for idx,p in enumerate(pieces):
        label,a,b,mat,angle,axis,piv,faces=p
        part=(2 if market and (a[0]+b[0])/2>=16 else 0)+(1 if (a[1]+b[1])/2>=16 else 0)
        group="paint" if mat=="paint" else ("glass" if mat=="glass" else "frame")
        parts.setdefault((part,group),[]).append(element(p,(16*(part//2),16*(part%2),0)))
        e=element(p,(0,0,0))
        e.update(type="cube",uuid=str(uuid.uuid5(uuid.NAMESPACE_URL,name+str(idx))),origin=coords(piv),
                 rotation=[angle if axis==k else 0 for k in "xyz"])
        for face in e["faces"].values(): face["texture"]=materials.index(mat)
        for f in set(FACES)-set(faces): e["faces"][f]={"texture":None,"uv":[0,0,0,0]}
        bb.append(e)
    tex=[]
    for m in materials:
        path=TEXTURES/(paths[m].split("/")[-1]+".png")
        tex.append({"name":path.name,"id":str(len(tex)),"uuid":str(uuid.uuid5(uuid.NAMESPACE_URL,name+m)),
                    "source":"data:image/png;base64,"+base64.b64encode(path.read_bytes()).decode(),"mode":"bitmap"})
    save(ROOT/"art/personnel"/(name+".bbmodel"),{"meta":{"format_version":"4.10","model_format":"free","box_uv":False},
         "name":name,"resolution":{"width":16,"height":16},"elements":bb,"outliner":[e["uuid"] for e in bb],"textures":tex})
    folder=ASSETS/"models/block"/name
    states=[]
    def model(elements):
        return {"textures":{"particle":paths["paint"],**paths},"elements":elements}
    for (part,group),geometry in sorted(parts.items()):
        stem=group+str(part)
        m=model(geometry)
        if group=="glass": m["render_type"]="minecraft:translucent"
        save(folder/(stem+".json"),m)
        ref=NS+"block/"+name+"/"+stem
        for color in COLORS if group=="paint" else [None]:
            link=ref
            if color:
                link+="_"+color
                t=NS+"block/trade_counter/"+finish+color
                save(folder/(stem+"_"+color+".json"),{"parent":ref,"textures":{"paint":t,"particle":t}})
            for yaw,facing in enumerate(("north","east","south","west")):
                when={"part":str(part),"facing":facing}
                if color: when["color"]=color
                states.append({"when":when,"apply":{"model":link,"y":yaw*90}})
    save(ASSETS/"blockstates"/(name+".json"),{"multipart":states})
    item=ASSETS/"models/item"/(name+".json")
    display=json.loads(item.read_text())["display"]
    m=model([element(p,(8 if market else 0,0,0)) for p in pieces])
    m.update(parent="minecraft:block/block",display=display,gui_light="front")
    if not market: m["render_type"]="minecraft:translucent"
    save(item,m)


def plaque(box,x,y,z,width,rim,face):
    box("Plaque frame",(x-width/2,y-1.43,z-.3),(x+width/2,y+1.43,z+.25),rim)
    box("Inset writing surface",(x-width/2+.33,y-1.17,z-.36),(x+width/2-.33,y+1.17,z-.29),face)
    for side in (-1,1):
        cx=x+side*(width/2-.48)
        box("Rivet",(cx-.14,y-.16,z-.42),(cx+.14,y+.16,z-.33),rim)


if __name__ == "__main__":
    for name,color,pattern in [("oak","593824","wood"),("wood","885932","wood"),("brass","b88b46","metal"),
            ("slate","282925","metal"),("linen","e7dbbd","cloth"),("felt","34383b","cloth"),
            ("ivory","efe4c8","metal"),("clip","666762","metal"),("glass","b9e5ed","glass")]:
        texture(name,color,pattern)
    for color,hexcode in COLORS.items():
        texture("cloth_"+color,hexcode,"cloth")
        texture("enamel_"+color,hexcode,"metal")
    build(True)
    build(False)
