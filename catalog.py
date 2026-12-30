"""Only registered uploads and legacy hash-named files are downloadable."""
import hashlib, json, os, re, sqlite3, contextlib
from pathlib import Path

@contextlib.contextmanager
def db(root):
    home=Path.home()/".localbackups"
    home.mkdir(exist_ok=True)
    path=home/(hashlib.sha256(str(root).lower().encode()).hexdigest()+".sqlite")
    with contextlib.closing(sqlite3.connect(path,timeout=20)) as con, con:
        con.execute("CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY, path TEXT UNIQUE, digest TEXT)")
        con.execute("CREATE TABLE IF NOT EXISTS people(id INTEGER PRIMARY KEY, name TEXT, vector BLOB, face BLOB)")
        con.execute("CREATE TABLE IF NOT EXISTS scanned(digest TEXT PRIMARY KEY, ids TEXT)")
        con.execute("CREATE TABLE IF NOT EXISTS insights(digest TEXT PRIMARY KEY, data TEXT)")
        con.execute("CREATE TABLE IF NOT EXISTS labels(id TEXT PRIMARY KEY, value TEXT)")
        con.execute("CREATE TABLE IF NOT EXISTS links(token TEXT PRIMARY KEY, spec TEXT)")
        con.execute("CREATE TABLE IF NOT EXISTS notes(id TEXT, author TEXT, body TEXT, stamp INTEGER)")
        con.execute("CREATE TABLE IF NOT EXISTS folders(path TEXT PRIMARY KEY)")
        con.execute("CREATE TABLE IF NOT EXISTS rules(id INTEGER PRIMARY KEY, phrase TEXT, album TEXT)")
        yield con

def clean(part):
    if not isinstance(part,str) or part in ("",".","..") or any(c in part for c in "/\\"):
        raise ValueError("Invalid folder component")
    part=re.sub(r'[<>:"|?*\x00-\x1f]',"_",part).rstrip(" .")
    if not part or os.path.isreserved(part) if hasattr(os.path,"isreserved") else not part or re.match(r"^(con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³]) *(\.|$)",part,re.I):
        part="_"+part
    return part[:180].rstrip(" .")

def safe(root,path):
    if not path.is_relative_to(root) or ".." in path.parts:
        return False
    p=path
    while p!=root:
        if p.is_symlink() or (hasattr(p,"is_junction") and p.is_junction()):
            return False
        p=p.parent
    return path.resolve().is_relative_to(root)

limits={}
def set_limit(root,gb):
    limits[str(root)]=gb*1024**3

def check_space(root,size):
    limit=limits.get(str(root),0)
    if limit and sum(f.stat().st_size for _,f,_,_ in entries(root))+size>limit:
        raise ValueError("Storage allowance reached")

def target_for(root,meta):
    parts=meta["folders"]
    if not isinstance(parts,list) or not 1<=len(parts)<=80:
        raise ValueError("Invalid source folders")
    if clean(parts[0]).lower() in ("sally family",".sally-incoming",".sally-trash"):raise ValueError("Reserved folder")
    parent=root
    for part in parts:
        parent=parent/clean(part)
        if not safe(root,parent):
            raise ValueError("Unsafe destination")
        parent.mkdir(exist_ok=True)
    path=parent/clean(meta["name"])
    digest=meta["hash"]
    with db(root) as con:
        for i in range(1000):
            candidate=path if not i else path.with_name(f"{path.stem} ({digest[:10]}-{i}){path.suffix}")
            if not safe(root,candidate):
                raise ValueError("Unsafe destination")
            if not candidate.exists():
                check_space(root,meta["size"])
                return candidate,False
            row=con.execute("SELECT digest FROM files WHERE path=?",(candidate.relative_to(root).as_posix(),)).fetchone()
            if row==(digest,) and candidate.is_file() and candidate.stat().st_size==meta["size"]:
                return candidate,True
    raise ValueError("Too many versions")

def register(root,path,digest):
    rel=path.relative_to(root).as_posix()
    key=digest+"."+hashlib.sha256(rel.encode()).hexdigest()
    with db(root) as con:
        con.execute("INSERT OR REPLACE INTO files VALUES(?,?,?)",(key,rel,digest))

def resolve(root,key):
    if not re.fullmatch(r"[0-9a-f]{64}\.[0-9a-f]{64}",key):
        return None
    with db(root) as con:
        row=con.execute("SELECT path FROM files WHERE id=?",(key,)).fetchone()
    if row:
        path=root/row[0]
        if safe(root,path) and path.is_file() and path.stat().st_nlink==1:
            return path

def entries(root):
    from library import valid
    with db(root) as con:
        files=con.execute("SELECT * FROM files").fetchall()
    for key,rel,digest in files:
        path=root/rel
        if safe(root,path) and path.is_file() and path.stat().st_nlink==1:
            yield key,path,rel,digest[:24]
    for path in root.iterdir():
        if valid(path):
            yield path.name,path,path.name[25:],path.name[:24]

