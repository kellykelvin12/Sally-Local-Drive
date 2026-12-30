"""Local content and metadata index. No remote inference or geocoding."""
import datetime as dt, io, json, os, re, subprocess, sys, threading, zipfile
from collections import Counter
from pathlib import Path
from PIL import Image,ImageOps
import catalog

BASE=Path(__file__).parent
BIN=BASE/"ocr" if getattr(sys,"frozen",False) else Path(os.environ.get("ProgramFiles","C:/Program Files"))/"Tesseract-OCR"
wake=threading.Event()
state="Starting index"
net=None
lock=threading.Lock()

def predict(image):
    import cv2 as cv,numpy as np
    global net
    with lock:
        if net is None:
            net=cv.dnn.readNetFromONNX(str(BASE/"models/objects.onnx"))
        pixels=np.asarray(ImageOps.fit(image.convert("RGB"),(224,224)),np.float32)/255
        x=(pixels-np.array([.485,.456,.406],np.float32))/np.array([.229,.224,.225],np.float32)
        net.setInput(x.transpose(2,0,1)[None,:,:,:])
        scores=net.forward().flatten()
    labels=(BASE/"models/synset.txt").read_text(encoding="utf8").splitlines()
    result=[]
    for n in scores.argsort()[-3:][::-1]:
        result.append(labels[n].split(" ",1)[-1])
        if 151<=n<=268: result.append("dog pet")
        if 281<=n<=285: result.append("cat pet")
        if 924<=n<=969: result.append("food")
    return ", ".join(result)

def ocr(image):
    buf=io.BytesIO()
    image.thumbnail((1700,1700))
    image.convert("L").save(buf,"PNG")
    proc=subprocess.run([str(BIN/"tesseract.exe"),"stdin","stdout","--tessdata-dir",str(BIN/"tessdata"),"-l","eng"],
        input=buf.getvalue(),capture_output=True,timeout=40,creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0),
        env=dict(os.environ,OMP_THREAD_LIMIT="1"))
    return proc.stdout.decode("utf-8","replace")[:32000]

def office(path):
    from xml.etree import ElementTree as et
    parts=[]
    with zipfile.ZipFile(path) as z:
        total=0
        for info in z.infolist():
            if not re.fullmatch(r"word/document.xml|ppt/slides/slide[0-9]+.xml|xl/(sharedStrings|worksheets/sheet[0-9]+).xml",info.filename):continue
            total+=info.file_size
            if total>8_000_000: break
            raw=z.read(info)
            if b"<!DOCTYPE" in raw:continue
            parts.extend(et.fromstring(raw).itertext())
    return " ".join(parts)[:32000]

def summary(text):
    lines=[s.strip() for s in re.split(r"(?<=[.!?])\s+|[\r\n]+",text) if len(s.strip())>12][:500]
    words=lambda s:re.findall(r"\b\w{4,}\b",s.casefold())
    counts=Counter(words(text))
    ranked=sorted(range(len(lines)),key=lambda i:sum(counts[w] for w in set(words(lines[i])))/(1+len(words(lines[i])))**.7,reverse=True)
    return " ".join(lines[i] for i in sorted(ranked[:3]))[:800] or text[:400]

@__import__('functools').lru_cache(maxsize=1)
def cities():
    import gzip
    with gzip.open(BASE/"models/places.json.gz","rt",encoding="utf8") as f:return json.load(f)

def city(lat,lon):
    import math
    scale=math.cos(math.radians(lat))
    metric=lambda r:(r[0]-lat)**2+(((r[1]-lon+180)%360-180)*scale)**2
    nearest=min(cities(),key=metric)
    return (" near "+nearest[2]+", "+nearest[3]) if metric(nearest)<2 else ""

def position(exif):
    try:
        gps=exif.get_ifd(34853)
        def coord(n):return round(sum(float(v)/60**i for i,v in enumerate(gps[n]))*(-1 if gps[n-1] in ("S","W") else 1),5)
        return str(coord(2))+", "+str(coord(4))+city(coord(2),coord(4))
    except Exception:return ""

def inspect(path,root=None):
    from library import kind
    text=tags=place=stack=pet=""
    taken=0
    suffix=path.suffix.lower()
    if kind(path)=="Photos":
        with Image.open(path,formats=["JPEG","PNG","WEBP","GIF","BMP","TIFF","AVIF"]) as im:
            exif=im.getexif()
            place=position(exif)
            try: taken=int(dt.datetime.strptime(str(exif.get_ifd(34665).get(36867) or exif.get(306)),"%Y:%m:%d %H:%M:%S").timestamp())
            except Exception:pass
            im.thumbnail((1800,1800))
            rgb=ImageOps.exif_transpose(im).convert("RGB")
        pixels=list(rgb.convert("L").resize((8,8)).getdata())
        stack=hex(sum(1<<i for i,v in enumerate(pixels) if v>sum(pixels)/64))
        tags=predict(rgb)
        text=ocr(rgb)
        if root is not None and " pet" in tags:
            import enhancements
            pet=enhancements.suggest_pet(root,rgb,"",None)
        if len(text.split())>=25:tags+=" document"
    elif suffix in (".txt",".md",".csv",".json",".log",".py",".html",".xml",".srt"):
        with path.open("rb") as f:text=f.read(32000).decode("utf-8","replace")
    elif suffix in (".docx",".xlsx",".pptx"):text=office(path)
    elif suffix==".pdf" and path.stat().st_size<=40000000:
        from pypdf import PdfReader
        pdf=PdfReader(path)
        text="\n".join(page.extract_text() or "" for page in pdf.pages[:20])[:32000]
    return dict(text=text,tags=tags,taken=taken,place=place,stack=stack,pet=pet)

def index(root):
    global state
    while True:
        wake.clear()
        try:
            with catalog.db(root) as con: done={r[0] for r in con.execute("SELECT digest FROM insights")}
            todo=[(f,d) for _,f,_,d in catalog.entries(root) if d not in done]
            errors=0
            for i,(path,digest) in enumerate(todo):
                if digest in done: continue
                state=f"Indexing {i+1} of {len(todo)}"
                try:
                    info=inspect(path,root)
                    with catalog.db(root) as con:con.execute("INSERT OR REPLACE INTO insights VALUES(?,?)",(digest,json.dumps(info)))
                    done.add(digest)
                except Exception:errors+=1
            apply_rules(root)
            state="Index ready" if not errors else f"Index ready · {errors} files skipped"
        except Exception:state="Index waiting for storage"
        wake.wait(900)

def start(root):
    threading.Thread(target=index,args=(root,),daemon=True).start()

def metadata(root):
    with catalog.db(root) as c:
        info={k:json.loads(v) for k,v in c.execute("SELECT * FROM insights")}
        labels={k:json.loads(v) for k,v in c.execute("SELECT * FROM labels")}
        names=dict(c.execute("SELECT id,name FROM people"))
        faces={digest:[names.get(i,"") for i in json.loads(ids)] for digest,ids in c.execute("SELECT * FROM scanned")}
    return info,labels,faces

def tag(root,keys,**updates):
    with catalog.db(root) as c:
        for key in keys:
            row=c.execute("SELECT value FROM labels WHERE id=?",(key,)).fetchone()
            current=json.loads(row[0]) if row else {}
            current.update(updates)
            c.execute("INSERT OR REPLACE INTO labels VALUES(?,?)",(key,json.dumps(current)))

def apply_rules(root):
    with catalog.db(root) as con:
        rules=con.execute("SELECT phrase,album FROM rules ORDER BY id").fetchall()
    if not rules:return
    info,labels,faces=metadata(root)
    for key,file,rel,digest in catalog.entries(root):
        if "album" in labels.get(key,{}):continue
        v=info.get(digest,{})
        text=" ".join([rel,v.get("tags",""),v.get("text","")," ".join(faces.get(digest,[]))]).casefold()
        for phrase,album in rules:
            if phrase.casefold() in text:
                tag(root,[key],album=album)
                break
