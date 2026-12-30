"""Account-local, recoverable batch operations on registered backup paths."""
import hashlib,os,secrets,shutil,tempfile,threading,time,zipfile
from pathlib import Path
import catalog

lock=threading.RLock()

def init(c):
    c.execute("CREATE TABLE IF NOT EXISTS recycle(token TEXT PRIMARY KEY,rel TEXT,digest TEXT,stamp INTEGER)")

def listing(root):
    with catalog.db(root) as c:
        init(c)
        return [dict(id=k,path=p) for k,p in c.execute("SELECT token,rel FROM recycle ORDER BY stamp DESC") if (root/".sally-trash"/k).is_file()]

def fingerprint(path):
    with path.open("rb") as stream:return hashlib.file_digest(stream,"sha256").hexdigest()

def run(root,action,keys,folder=""):
    import workspace
    keys=list(dict.fromkeys(keys))
    if not keys:raise ValueError("Select files first")
    with lock:
        count=0
        for k in keys:
            try:
                if action=="recover":
                    with catalog.db(root) as c:
                        init(c)
                        row=c.execute("SELECT rel,digest FROM recycle WHERE token=?",(k,)).fetchone()
                    if not row:raise ValueError("Unknown trash item")
                    rel,digest=row
                    src=root/".sally-trash"/k
                    if not catalog.safe(root,src) or fingerprint(src)!=digest:raise ValueError("Trash copy changed")
                    parts=Path(rel).parts
                    dst=root/rel
                    if not catalog.safe(root,dst):raise ValueError("Unsafe restore path")
                    if dst.exists():
                        dst=root/"Recovered"/k/parts[-1]
                    if not catalog.safe(root,dst) or dst.exists():raise ValueError("Restore path occupied")
                    dst.parent.mkdir(parents=True,exist_ok=True)
                    src.rename(dst)
                    if len(parts)>1 or dst.parent!=root:catalog.register(root,dst,digest)
                    with catalog.db(root) as c:c.execute("DELETE FROM recycle WHERE token=?",(k,))
                else:
                    src=workspace.keyfile(root,k)
                    rel=src.relative_to(root).as_posix()
                    digest=fingerprint(src)
                    if not digest.startswith(k[:24]) or (len(k)==129 and k[64]=="." and digest!=k[:64]):
                        raise ValueError("PC file has changed")
                    if action=="trash":
                        token=secrets.token_hex(20)
                        dst=root/".sally-trash"/token
                        if not catalog.safe(root,dst):raise ValueError("Unsafe trash folder")
                        dst.parent.mkdir(exist_ok=True)
                        with catalog.db(root) as c:
                            init(c)
                            c.execute("INSERT INTO recycle VALUES(?,?,?,?)",(token,rel,digest,int(time.time())))
                        src.rename(dst)
                        with catalog.db(root) as c:c.execute("DELETE FROM files WHERE id=?",(k,))
                    elif action=="duplicate":
                        dest=workspace.directory(folder)
                        if not dest:raise ValueError("Choose a folder")
                        dst,exists=catalog.target_for(root,dict(folders=dest+list(Path(rel).parts[:-1]),name=src.name,hash=digest,size=src.stat().st_size))
                        if not exists:
                            with tempfile.NamedTemporaryFile(dir=dst.parent,delete=False) as f:tmp=Path(f.name)
                            try:
                                shutil.copyfile(src,tmp)
                                if fingerprint(tmp)!=digest:raise ValueError("Copy changed")
                                tmp.rename(dst)
                                catalog.register(root,dst,digest)
                            finally:tmp.unlink(missing_ok=True)
                    else:raise ValueError("Unknown action")
                count+=1
            except Exception as err:
                raise ValueError(f"Completed {count} of {len(keys)}. Check the files and free disk space.") from err
        return f"Completed {count} of {len(keys)}"

def archive(root,keys):
    import workspace
    stream=tempfile.TemporaryFile()
    try:
        with zipfile.ZipFile(stream,"w",allowZip64=True) as z:
            for k in dict.fromkeys(keys):
                f=workspace.keyfile(root,k)
                z.write(f,f.relative_to(root).as_posix())
        stream.seek(0)
        return stream
    except Exception:
        stream.close()
        raise
