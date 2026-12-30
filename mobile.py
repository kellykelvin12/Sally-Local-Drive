"""Studio's Android protocol shares the web workspace service and catalog."""
import io,re,shutil,datetime as dt
from pathlib import Path
from werkzeug.datastructures import MultiDict,FileStorage
import workspace,catalog,smart,office_editor,creations,library

def remote(row):
    return dict(id=row["id"],path=row["rel"],size=row["size"],date=int(row["date"].timestamp()*1000),
        kind=row["kind"],mime=workspace.mimetypes.guess_type(row["name"])[0] or "application/octet-stream",
        album=row["album"],favorite=row["favorite"],hidden=row["hidden"],tags=row["tags"],place=row["info"].get("place",""),stack=row["info"].get("stack",""))

def run(accounts,name,meta,stream):
    team=bool(meta.get("team"))
    root=accounts.root(name,team)
    accounts.ensure_index(root)
    f=MultiDict(meta.get("fields",{}))
    action=f.get("action","list")
    if action in ("trash","recover","trashlist","duplicate"):
        import batch_files
        if team and action!="duplicate" and name!=accounts.owner():raise ValueError("Only the owner can manage shared trash")
        if action=="trashlist":return dict(rows=batch_files.listing(root))
        return dict(message=batch_files.run(root,action,f.getlist("key"),f.get("folder","")))
    rows=workspace.records(root)
    byid={r["id"]:r for r in rows}
    key=f.get("key","")
    if action=="list":
        query=f.get("q","")
        return dict(rows=[remote(r) for r in rows if workspace.matches(r,query)],name=name,state=smart.state,free=shutil.disk_usage(root).free)
    if action=="tools":
        with catalog.db(root) as c:rules=c.execute("SELECT id,phrase,album FROM rules").fetchall()
        return dict(rules=rules,links=[dict(token=t,title=v["title"],permission=v["permission"],expires=v["expires"]) for t,v in workspace.links(root).items()])
    if action=="family":
        return dict(users=accounts.users(),name=name)
    if action=="draft":
        import collab
        return collab.draft(root,key,name,f if "body" in f else None)
    if action=="details":
        r=byid[key]
        file=workspace.keyfile(root,key)
        text=None
        if file.suffix.lower() in (".txt",".csv",".md") and file.stat().st_size<200000:text=file.read_bytes().decode("utf8","replace")
        def origin(row):
            seen=set()
            while row["source"] in byid and row["id"] not in seen:
                seen.add(row["id"])
                row=byid[row["source"]]
            return re.sub(r" \([0-9a-f]{10}-[0-9]+\)(?=\.|$)","",row["rel"])
        source=origin(r)
        try:office=office_editor.runs(file)
        except Exception:office=[]
        content=r["info"].get("text","")
        return dict(row=remote(r),text=text,content=content,summary=smart.summary(content),objects=r["info"].get("tags",""),
            people=r["people"],notes=workspace.notes(root,key),office=office,versions=[remote(v) for v in rows if v["id"]!=key and origin(v)==source])
    if action in ("ask","lookup","generate","google","pull","zapier"):
        if team or name!=accounts.owner():raise ValueError("Owner personal drive only")
        import enhancements
        return dict(answer=enhancements.remote(root,workspace.keyfile(root,key),byid[key],action,f.get("prompt","")))
    if action=="to_team":
        if team:raise ValueError("Already in the family drive")
        destination=accounts.root(name,True)
        for k in f.getlist("key"):
            r=byid[k]
            if r["size"]>150_000_000:raise ValueError("Copy limit 150 MB")
            creations.store(destination,[name],r["name"],workspace.keyfile(root,k).read_bytes())
        return {"message":"Copied to the family drive"}
    if action=="sync":
        if team or Path(f["filename"]).suffix.lower() not in (".txt",".md",".csv"):raise ValueError("Invalid offline format")
        source=next((k for k,r in byid.items() if k[:24]==f["digest"] and r["name"]==f["filename"]),None)
        if not source:raise ValueError("Original no longer available")
        new=creations.store(root,["Offline edits"],f["filename"],f["body"].encode(),source)
        return dict(item=new,message="Synced as a new version")
    uploads=[]
    if action in ("upload","scan"):
        count=int(meta["bytes"])
        if not 0<count<=150*1024**2:raise ValueError("Maximum upload 150 MB")
        contents=stream.read(count)
        if len(contents)!=count:raise ValueError("Incomplete upload")
        uploads=[FileStorage(io.BytesIO(contents),filename=f["filename"])]
    messages=[]
    loc=workspace.perform(root,rows,f,uploads,messages.append,name)
    if messages and messages[0].startswith("Could not"):raise ValueError(messages[0])
    return dict(message=" ".join(messages) or "Saved",item=loc.partition("?item=")[2])
