"""Web workspace with local indexing, versioned copies and revocable LAN guest links."""
import datetime as dt, json, secrets, time, re, io, mimetypes, shutil
from pathlib import Path
from flask import request,session,redirect,abort,render_template,url_for,send_file,Response,flash
import catalog,smart,creations,library,office_editor,enhancements

def keyfile(root,key):
    file=catalog.resolve(root,key)
    if not file and library.BACKUP.fullmatch(key) and library.valid(root/key):file=root/key
    if not file:abort(404)
    return file

def records(root):
    info,labels,faces=smart.metadata(root)
    rows=[]
    for key,path,rel,digest in catalog.entries(root):
        v=info.get(digest,{})
        l=labels.get(key,{})
        if l.get("pet") or v.get("pet"):
            v={**v,"tags":(v.get("tags","")+" Pet: "+(l.get("pet") or v.get("pet",""))).strip()}
        stamp=v.get("taken") or path.stat().st_mtime
        date=dt.datetime.fromtimestamp(stamp)
        kind=library.kind(path)
        words=" ".join([rel,kind,l.get("album",""),l.get("tags",""),v.get("tags",""),v.get("place",""),v.get("text","")," ".join(faces.get(digest,[])),date.strftime("%B %Y %A %Y-%m-%d")])
        rows.append(dict(id=key,name=rel.split("/")[-1],rel=rel,kind=kind,size=path.stat().st_size,
            media=kind in ("Photos","Videos"),date=date,album=l.get("album",""),favorite=l.get("favorite",False),
            hidden=l.get("hidden",False),source=l.get("revision",""),tags=l.get("tags",""),
            info=v,people=faces.get(digest,[]),words=words.casefold()))
    return sorted(rows,key=lambda r:r["date"],reverse=True)

def matches(row,q):
    words=re.findall(r"[\w]+",q.casefold())
    ignore=set("show me my all the find from with in of a on pictures images photos where are what and at for taken containing".split())
    return all(w in row["words"] or (len(w)>3 and w.endswith("s") and w[:-1] in row["words"]) for w in words if w not in ignore)

def links(root):
    with catalog.db(root) as db:return {k:json.loads(v) for k,v in db.execute("SELECT token,spec FROM links")}

def allowed(spec,rows):
    selected=set(spec["keys"])
    chosen=[x for x in rows if not x["hidden"] and (x["id"] in selected or
        (spec["album"] and x["album"]==spec["album"]) or
        (spec["folder"] and x["rel"].startswith(spec["folder"]+"/")))]
    return chosen

def save_link(root,token,spec):
    with catalog.db(root) as db:db.execute("INSERT INTO links VALUES(?,?)",(token,json.dumps(spec)))

def note(root,key,author,body):
    if not body.strip():return
    with catalog.db(root) as c:c.execute("INSERT INTO notes VALUES(?,?,?,?)",(key,author[:60],body.strip()[:2000],int(time.time())))

def notes(root,key):
    with catalog.db(root) as c:return c.execute("SELECT author,body,stamp FROM notes WHERE id=? ORDER BY stamp DESC LIMIT 50",(key,)).fetchall()

def directory(value):
    parts=value.strip("/ ").split("/")
    if not 1<=len(parts)<=40:raise ValueError("Choose a shorter path")
    return [catalog.clean(p) for p in parts]

def navigation(rows,field,key,link,back):
    pos=next((i for i,r in enumerate(rows) if r[field]==key),-1)
    return dict(back=back(max(0,pos)),position=pos+1,count=len(rows),
        prev=link(rows[pos-1][field]) if pos>0 else None,
        next=link(rows[pos+1][field]) if 0<=pos<len(rows)-1 else None)

def browser(drive,app):
    @app.before_request
    def csrf_guard():
        if request.method=="POST" and request.endpoint in ("studio","guest"):
            if not session.get("nonce") or session["nonce"]!=request.form.get("nonce"):abort(403)

    @app.context_processor
    def nonce():
        return dict(nonce=session.setdefault("nonce",secrets.token_hex(20)))

    @app.route("/studio",methods=["GET","POST"])
    def studio():
        root=drive._get_current_object()
        rows=records(root)
        byid={r["id"]:r for r in rows}
        if request.method=="POST":
            f=request.form
            from flask import g
            if f.get("action") in ("ask","generate","lookup","google","pull","zapier"):
                if not g.user["owner"] or session.get("team"):abort(403)
                row=byid.get(f.get("key"))
                if not row:abort(404)
                try:answer=enhancements.remote(root,keyfile(root,row["id"]),row,f["action"],f.get("prompt",""))
                except Exception as e:answer=str(e) if isinstance(e,ValueError) else "Provider unavailable"
                return render_template("answer.html",answer=answer,key=row["id"])
            return redirect(perform(root,rows,f,request.files.getlist("files"),flash,g.user["name"]))
        mode=request.args.get("mode","recent")
        query=request.args.get("q","")
        album=request.args.get("album","")
        item=request.args.get("item","")
        if item and item not in byid:abort(404)
        row=byid.get(item)
        office=[]
        text=None
        family=[]
        if row:
            path=keyfile(root,item)
            try:office=office_editor.runs(path)
            except Exception:office=[]
            if path.suffix.lower() in (".txt",".md",".csv") and path.stat().st_size<200000:
                text=path.read_bytes().decode("utf8","replace")
            def lineage(r):
                seen=set()
                while r["source"] in byid and r["id"] not in seen:
                    seen.add(r["id"])
                    r=byid[r["source"]]
                return re.sub(r" \([0-9a-f]{10}-[0-9]+\)(?=\.|$)","",r["rel"])
            source=lineage(row)
            family=[r for r in rows if r["id"]!=item and lineage(r)==source]
        now=dt.datetime.now()
        stacks={}
        for r in rows:
            if not r["hidden"] and r["info"].get("stack"):stacks.setdefault(r["info"]["stack"],[]).append(r)
        def keep(r):
            if r["hidden"]!=(mode=="archive") or not matches(r,query):return False
            if album and r["album"]!=album:return False
            if mode=="favorites":return r["favorite"]
            if mode=="albums":return bool(r["album"])
            if mode=="photos":return r["media"]
            if mode=="memories":return r["media"] and r["date"].month==now.month
            if mode=="recap":return r["media"] and r["date"].year==request.args.get("year",now.year,type=int)
            if mode=="documents":return r["kind"]=="Documents" or "document" in r["info"].get("tags","")
            if mode=="stacks":return len(stacks.get(r["info"].get("stack"),[]))>1
            if mode=="places":return bool(r["info"].get("place"))
            return True
        visible=[r for r in rows if keep(r)]
        if mode=="stacks":visible.sort(key=lambda r:r["info"]["stack"])
        page=max(0,request.args.get("page",0,type=int))
        with catalog.db(root) as c:folders={p for p, in c.execute("SELECT path FROM folders")}
        folders.update(r["rel"].rsplit("/",1)[0] for r in rows if "/" in r["rel"])
        with catalog.db(root) as c:rules=c.execute("SELECT id,phrase,album FROM rules").fetchall()
        extracted=re.findall(r"[\w.+-]+@[\w.-]+\.\w+|https?://[^\s]+|[+]?[0-9][0-9 ()-]{7,}[0-9]",row["info"].get("text",""))[:25] if row else []
        nav=None
        if row:
            params=dict(mode=mode,q=query,album=album,year=request.args.get("year",now.year,type=int))
            nav=navigation(visible,"id",item,lambda k:url_for("studio",item=k,**params),
                lambda n:url_for("studio",page=n//48,_anchor="file-"+item,**params))
        return render_template("studio.html",nav=nav,office=office,rules=rules,extracted=extracted,mode=mode,q=query,album=album,rows=visible[page*48:page*48+48],row=row,
            albums=sorted({r["album"] for r in rows if r["album"] and not r["hidden"]}),folders=sorted(folders),
            year=request.args.get("year",now.year,type=int),count=len(visible),page=page,state=smart.state,notes=notes(root,item) if row else [],
            text=text,summary=smart.summary(row["info"].get("text","")) if row else "",family=family,
            links=links(root) if mode=="links" else {},free=shutil.disk_usage(root).free,now=time.time())

    @app.route("/s/<token>",methods=["GET","POST"])
    @app.get("/s/<token>/<key>/<action>")
    @app.get("/s/<token>/feed.json",defaults={"action":"feed","key":None})
    def guest(token,key=None,action=None):
        root=drive._get_current_object()
        spec=links(root).get(token)
        if not spec or spec["expires"]<time.time():abort(404)
        rows=allowed(spec,records(root))
        valid={r["id"]:r for r in rows}
        if action=="feed":
            return {"files":[dict(name=r["name"],size=r["size"],date=r["date"].isoformat(),download=url_for("guest",token=token,key=r["id"],action="download")) for r in rows]}
        if request.method=="POST":
            key=request.form["key"]
            if key not in valid or spec["permission"]=="view":abort(403)
            if request.form.get("action")=="write":
                if spec["permission"]!="edit":abort(403)
                row=valid[key]
                if Path(row["name"]).suffix.lower() not in (".txt",".md",".csv"):abort(403)
                data=request.form["body"].encode()
                if len(data)>200000:abort(413)
                new=creations.store(root,["Revisions"],row["name"],data,key)
                with catalog.db(root) as c:
                    spec["keys"].append(new)
                    c.execute("UPDATE links SET spec=? WHERE token=?",(json.dumps(spec),token))
            else:note(root,key,"Guest · "+request.form.get("author","Guest"),request.form["body"])
            return redirect(url_for("guest",token=token))
        if key:
            if key not in valid:abort(404)
            path=keyfile(root,key)
            if action=="thumb" and valid[key]["media"]:
                return Response(library.preview(path,480),mimetype="image/jpeg")
            if action!="download":abort(404)
            return send_file(path,as_attachment=True,mimetype="application/octet-stream",download_name=valid[key]["name"])
        for r in rows:
            r["notes"]=notes(root,r["id"]) if spec["permission"]!="view" else []
            r["editable"]=None
            if spec["permission"]=="edit" and Path(r["name"]).suffix.lower() in (".txt",".md",".csv") and r["size"]<200000:
                r["editable"]=keyfile(root,r["id"]).read_bytes().decode("utf8","replace")
        return render_template("studio.html",guest=spec,token=token,rows=rows)



def perform(root,rows,f,uploads,notify,author):
    byid={r["id"]:r for r in rows}
    action=f.get("action","")
    keys=list(dict.fromkeys(f.getlist("key")))
    if any(k not in byid for k in keys):abort(404)
    try:
        if action=="autorecap":
            return "/studio?item="+recap(root,rows,int(f["year"]))
        if action in ("rule","remove_rule"):
            with catalog.db(root) as c:
                if action=="rule":
                    term=f["term"].strip()[:100]
                    album=f["album"].strip()[:80]
                    if not term or not album:raise ValueError("Enter a search phrase and album")
                    c.execute("INSERT INTO rules(phrase,album) VALUES(?,?)",(term,album))
                else:c.execute("DELETE FROM rules WHERE id=?",(int(f["rule"]),))
            smart.wake.set()
            return "/studio?mode=rules"
        if action=="revoke":
            with catalog.db(root) as c:c.execute("DELETE FROM links WHERE token=?",(f["token"],))
            notify("Access revoked")
            return "/studio?mode=links"
        if action=="folder":
            name="/".join(directory(f["folder"]))
            with catalog.db(root) as c:c.execute("INSERT OR IGNORE INTO folders VALUES(?)",(name,))
            notify("Folder saved. Its PC directory is created on first upload.")
            return "/studio?mode=upload"
        if action in ("upload","scan","new"):
            parts=directory(f.get("folder") or "Uploads")
            if action=="new":
                key=creations.store(root,parts,catalog.clean(f.get("name") or "Note")+".txt",f["body"].encode())
                return "/studio?item="+key
            count=0
            for upload in uploads:
                if not upload.filename:continue
                name=Path(upload.filename).name
                data=upload.read()
                if action=="scan":
                    im=creations.scan(data)
                    data=creations.encode(im,"PDF",resolution=180)
                    name=Path(name).stem+".pdf"
                    scanned=creations.store(root,parts,name,data)
                    text=smart.ocr(im)
                    with catalog.db(root) as c:
                        c.execute("INSERT OR REPLACE INTO insights VALUES(?,?)",(scanned[:24],json.dumps(dict(text=text,tags="document scan"))))
                else:
                    if f.get("saver") and library.kind(Path(name))=="Photos":
                        im=creations.photo(io.BytesIO(data))
                        im.thumbnail((1920,1920))
                        data=creations.encode(im,quality=80)
                        name=Path(name).stem+".jpg"
                    creations.store(root,parts,name,data)
                count+=1
            notify(f"Saved {count} files")
            return "/studio"
        if action=="share":
            scope=f.get("scope","selected")
            folder=f.get("folder","").strip("/") if scope=="folder" else ""
            album=f.get("album","").strip() if scope=="album" else ""
            permission=f.get("permission","view")
            if permission not in ("view","comment","edit"):abort(400)
            spec=dict(keys=keys if scope=="selected" else [],folder=folder,album=album,permission=permission,
                title=(f.get("title") or album or folder or "Shared files")[:100],expires=time.time()+86400*min(365,max(1,int(f.get("days",7)))))
            if not allowed(spec,rows):raise ValueError("Select files or enter an existing folder or album")
            save_link(root,secrets.token_urlsafe(24),spec)
            return "/studio?mode=links"
        if not keys:raise ValueError("Select at least one item")
        key=keys[0]
        row=byid[key]
        path=keyfile(root,key)
        if action in ("favorite","unfavorite","hide","restore"):
            smart.tag(root,keys,**({"favorite":action=="favorite"} if "favorite" in action else {"hidden":action=="hide"}))
        elif action=="album":smart.tag(root,keys,album=f["album"].strip()[:80])
        elif action=="tags":smart.tag(root,keys,tags=f["tags"].strip()[:200])
        elif action=="comment":
            note(root,key,author,f["body"])
            return "/studio?item="+key
        elif action=="copy":
            for k in keys:
                src=keyfile(root,k)
                if src.stat().st_size>150_000_000:raise ValueError("Copy files larger than 150 MB from Windows")
                creations.store(root,directory(f["folder"]),f.get("name") if len(keys)==1 and f.get("name") else byid[k]["name"],src.read_bytes(),k)
        elif action in ("collage","animation","highlight"):
            ext,data=creations.create([keyfile(root,k) for k in keys],action)
            new=creations.store(root,["Creations"],dt.datetime.now().strftime("%Y%m%d-%H%M%S-")+action+"."+ext,data)
            return "/studio?item="+new
        elif action=="trim":
            if row["kind"]!="Videos":raise ValueError("Select a video")
            new=enhancements.trim(root,path,key,f)
            return "/studio?item="+new
        elif action=="pet":
            if row["kind"]!="Photos":raise ValueError("Select one pet photo")
            pet=f.get("pet","").strip()[:60]
            enhancements.suggest_pet(root,creations.photo(path),key,pet)
            smart.tag(root,[key],pet=pet)
            with catalog.db(root) as db:
                db.execute("DELETE FROM insights WHERE data LIKE '%pet%' OR data LIKE '%dog%' OR data LIKE '%cat%'")
            smart.wake.set()
            return "/studio?item="+key
        elif action=="photo":
            if row["kind"]!="Photos":abort(400)
            data=creations.edit(path,f)
            new=creations.store(root,["Edits"],Path(row["name"]).stem+".jpg",data,key)
            return "/studio?item="+new
        elif action=="office":
            data=office_editor.runs(path,f)
            if not data:raise ValueError("Unsupported document")
            new=creations.store(root,["Revisions"],row["name"],data,key)
            return "/studio?item="+new
        elif action=="write":
            if path.suffix.lower() not in (".txt",".md",".csv"):abort(400)
            new=creations.store(root,["Revisions"],row["name"],f["body"].encode(),key)
            return "/studio?item="+new
        else:abort(400)
        notify("Saved changes to "+str(len(keys))+" items")
    except (ValueError,OSError,RuntimeError,OverflowError,creations.subprocess.SubprocessError) as exc:
        notify("Could not finish. "+str(exc)[:160])
    return "/studio"

def recap(root,rows,year):
    photos=sorted((r for r in rows if r["date"].year==year and r["kind"]=="Photos"
                   and not r["hidden"] and not r["rel"].startswith("Creations/")),key=lambda r:r["date"])
    unique={}
    for row in photos:
        unique.setdefault(row["id"][:24],row)
    photos=list(unique.values())
    if not photos:raise ValueError("No visible photos for that year")
    count=min(len(photos),24)
    picks=[]
    for i in range(count):
        segment=photos[i*len(photos)//count:(i+1)*len(photos)//count]
        picks.append(keyfile(root,max(segment,key=lambda r:(r["favorite"],r["size"]))["id"]))
    ext,data=creations.create(picks,"highlight")
    return creations.store(root,["Creations"],f"{year} in review.{ext}",data)

def yearly(root):
    import logging
    while True:
        year=dt.date.today().year-1
        try:
            with catalog.db(root) as db:
                db.execute("CREATE TABLE IF NOT EXISTS annual(year INTEGER PRIMARY KEY,item TEXT)")
                done=db.execute("SELECT item FROM annual WHERE year=?",(year,)).fetchone()
            if not done:
                item=recap(root,records(root),year)
                with catalog.db(root) as db:db.execute("INSERT OR IGNORE INTO annual VALUES(?,?)",(year,item))
        except Exception:
            logging.exception("Annual recap unavailable")
        time.sleep(86400)
