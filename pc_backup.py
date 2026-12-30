import hashlib,os,threading,tempfile,shutil
from pathlib import Path
import catalog,people,smart
from drive_config import home

wake=threading.Event()
def source(root):
    with catalog.db(root) as db:
        db.execute("CREATE TABLE IF NOT EXISTS watch(src TEXT)")
        row=db.execute("SELECT src FROM watch").fetchone()
    return Path(row[0]) if row else None

def set_source(root,path):
    if path:
        path=path.resolve(strict=True)
        if not path.is_dir() or root.is_relative_to(path) or path.is_relative_to(root) or home().is_relative_to(path) or path.is_relative_to(home()):
            raise ValueError("Choose a source outside the destination and the private account folder.")
    with catalog.db(root) as db:
        db.execute("CREATE TABLE IF NOT EXISTS watch(src TEXT)")
        db.execute("DELETE FROM watch")
        if path:db.execute("INSERT INTO watch VALUES(?)",(str(path),))
    wake.set()

def scan(root):
    src=source(root)
    if not src or not src.is_dir() or src.resolve()!=src:return
    for folder,dirs,files in os.walk(src):
        base=Path(folder)
        dirs[:]=[d for d in dirs if catalog.safe(src,base/d)]
        for name in files:
            if wake.is_set():return
            path=base/name
            try:
                if not catalog.safe(src,path) or path.stat().st_nlink!=1:continue
                size=path.stat().st_size
                with path.open("rb") as f:digest=hashlib.file_digest(f,"sha256").hexdigest()
                meta=dict(hash=digest,name=name,size=size,folders=["PC backups",src.name,*base.relative_to(src).parts])
                target,skip=catalog.target_for(root,meta)
                if skip:continue
                with tempfile.NamedTemporaryFile(dir=target.parent,delete=False) as tmp:temp=Path(tmp.name)
                try:
                    shutil.copyfile(path,temp)
                    with temp.open("rb") as f:
                        if hashlib.file_digest(f,"sha256").hexdigest()!=digest:continue
                    temp.rename(target)
                    catalog.register(root,target,digest)
                    people.wake.set()
                    smart.wake.set()
                finally:temp.unlink(missing_ok=True)
            except (OSError,ValueError):continue

def start(root):
    def watch():
        while True:
            wake.clear()
            try:scan(root)
            except Exception:pass
            wake.wait(900)
    threading.Thread(target=watch,daemon=True).start()
