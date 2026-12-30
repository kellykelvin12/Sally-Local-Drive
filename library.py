import catalog, people
import io, os, re, json
import mimetypes
import subprocess,sys
from pathlib import Path

from PIL import Image, ImageOps

BACKUP = re.compile(r"[a-f0-9]{24}-[^<>:\"/\\|?*\x00-\x1f]{1,90}")
VIDEO = {".mp4",".mov",".mkv",".webm",".avi",".3gp",".m4v"}
IMAGE = {".jpg",".jpeg",".webp",".png",".gif",".bmp",".heic",".heif",".avif",".tif",".tiff"}

def valid(file):
    return (BACKUP.fullmatch(file.name) and not file.name.endswith((" ", "."))
            and not file.is_symlink() and file.is_file() and file.stat().st_nlink == 1
            and file.resolve().parent == file.parent)

def kind(file):
    ext = file.suffix.lower()
    return "Photos" if ext in IMAGE else "Videos" if ext in VIDEO else "Audio" if ext in {".mp3",".wav",".m4a",".flac",".ogg",".aac"} else "Documents" if ext in {".pdf",".txt",".doc",".docx",".ppt",".pptx",".xls",".xlsx",".csv",".rtf"} else "Other"

def line(conn, value):
    conn.sendall(json.dumps(value).encode()+b"\n")

def preview(file, edge):
    if kind(file) == "Videos":
        binary=str(Path(__file__).parent/"ffmpeg.exe") if getattr(sys,"frozen",False) else "ffmpeg"
        return subprocess.run([binary,"-v","error","-nostdin","-protocol_whitelist","pipe",
            "-format_whitelist","mov,matroska,webm,avi","-i","pipe:0","-frames:v","1",
            "-vf",f"scale={edge}:{edge}:force_original_aspect_ratio=decrease",
            "-f","image2pipe","-c:v","mjpeg","pipe:1"],stdin=file.open("rb"),
            capture_output=True,timeout=20,check=True,creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0)).stdout
    if kind(file) != "Photos":
        return b""
    with Image.open(file,formats=["JPEG","PNG","WEBP","GIF","BMP","TIFF","AVIF"] if "AVIF" in Image.registered_extensions().values() else ["JPEG","PNG","WEBP","GIF","BMP","TIFF"]) as image:
        image.thumbnail((edge,edge))
        buf = io.BytesIO()
        ImageOps.exif_transpose(image).convert("RGB").save(buf,"JPEG",quality=86)
        return buf.getvalue()

def browse(folder, conn, meta):
    op = meta["op"]
    if op=="inventory":
        for key,file,rel,digest in catalog.entries(folder):
            line(conn,dict(size=file.stat().st_size,digest=key[:64] if len(key)==129 and key[64]=="." else digest))
        line(conn,dict(end=True))
        return
    if op == "list":
        with catalog.db(folder) as con:
            names=dict(con.execute("SELECT id,name FROM people"))
            tags=dict(con.execute("SELECT digest,ids FROM scanned"))
        import smart
        insights,labels,_=smart.metadata(folder)
        for key,file,rel,digest in catalog.entries(folder):
            data=insights.get(digest,{})
            attr=labels.get(key,{})
            if attr.get("hidden"):continue
            stat=file.stat()
            faces={str(i):names.get(i,"") for i in json.loads(tags.get(digest,"[]"))}
            line(conn,dict(id=key,path=rel,people=faces,size=stat.st_size,date=int((data.get("taken") or stat.st_mtime)*1000),
                keywords=" ".join([attr.get("tags",""),attr.get("pet",""),data.get("pet",""),data.get("tags",""),data.get("place",""),data.get("text","")[:550]]),
                album=attr.get("album",""),favorite=bool(attr.get("favorite")),
                kind=kind(file),mime=mimetypes.guess_type(file.name)[0] or "application/octet-stream"))
        line(conn,{"end":True,"status":people.state})
        return
    key=meta.get("id","")
    if op in ("face","label") and key.isdecimal():
        with catalog.db(folder) as con:
            if op=="label":
                name=meta.get("name","").strip()[:60]
                changed=con.execute("UPDATE people SET name=? WHERE id=?",(name,key)).rowcount
                line(conn,{"ok":bool(changed)})
            else:
                row=con.execute("SELECT face FROM people WHERE id=?",(key,)).fetchone()
                data=row[0] if row else b""
                line(conn,{"size":len(data)})
                conn.sendall(data)
        return
    file=catalog.resolve(folder,key)
    if file is None and BACKUP.fullmatch(key) and valid(folder/key):
        file=folder/key
    if file is None:
        line(conn,{"error":"File unavailable"})
        return
    if op in ("star","album"):
        import smart
        if op=="star":smart.tag(folder,[key],favorite=meta.get("name")=="true")
        else:smart.tag(folder,[key],album=meta.get("name","").strip()[:80])
        line(conn,{"ok":True})
        return
    if op == "get":
        with file.open("rb") as src:
            size=os.fstat(src.fileno()).st_size
            offset=(meta.get("fields") or {}).get("offset",0)
            if type(offset) is not int or not 0<=offset<=size:offset=0
            src.seek(offset)
            line(conn,{"size":size,"offset":offset} if offset else {"size":size})
            while chunk := src.read(262144):
                conn.sendall(chunk)
    elif op in ("thumb","preview"):
        try:
            data = preview(file,320 if op=="thumb" else 1920)
        except Exception:
            data = b""
        line(conn,{"size":len(data)})
        conn.sendall(data)
    else:
        line(conn,{"error":"Unknown operation"})



