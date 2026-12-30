"""LAN browser for Sally Local Drive."""
import datetime, hashlib, ipaddress, mimetypes, secrets, socket, threading, webbrowser
from pathlib import Path
from flask import g,flash
from werkzeug.local import LocalProxy
from urllib.parse import quote
from flask import Flask, request, session, redirect, url_for, abort, render_template, send_file, Response
from werkzeug.serving import make_server
from cryptography import x509
from cryptography.hazmat.primitives import hashes
import catalog, library

BASE=Path(__file__).resolve().parent
RES=BASE/"app/src/main/res"

def create_app(base,accounts):
    root=LocalProxy(lambda:g.drive)
    app=Flask(__name__,static_folder=None)
    app.config.update(SECRET_KEY=secrets.token_bytes(32),MAX_CONTENT_LENGTH=160*1024*1024,
        SESSION_COOKIE_NAME="__Host-sally",SESSION_COOKIE_SECURE=True,
        SESSION_COOKIE_HTTPONLY=True,SESSION_COOKIE_SAMESITE="Strict",
        PERMANENT_SESSION_LIFETIME=datetime.timedelta(hours=4))

    @app.before_request
    def protect():
        address=ipaddress.ip_address(request.remote_addr)
        if not (address.is_loopback or any(address in ipaddress.ip_network(net) for net in ("10.0.0.0/8","172.16.0.0/12","192.168.0.0/16"))):
            abort(403)
        if request.endpoint in ("logo","login","appearance"):return
        if request.endpoint=="guest":
            g.drive=accounts.guest_root(request.view_args["token"])
            if not g.drive:abort(404)
            return
        user=accounts.active(session.get("name"))
        if not user or user["epoch"]!=session.get("epoch"):
            session.clear()
            if request.path=="/studio":session["studio"]=request.full_path[:500]
            return redirect(url_for("login"))
        g.user=user
        g.drive=accounts.root(user["name"],session.get("team",False))
        accounts.ensure_index(g.drive)

    @app.route("/family",methods=["GET","POST"])
    def family():
        name=g.user["name"]
        pair=None
        if request.method=="POST":
            if not session.get("nonce") or session["nonce"]!=request.form.get("nonce"):abort(403)
            f=request.form
            action=f["action"]
            try:
                if action=="pair":pair=accounts.issue(name)
                elif action in ("personal","team"):
                    session["team"]=action=="team"
                    return redirect("/")
                elif action=="password":
                    if not accounts.login(name,f["current"],request.remote_addr):raise ValueError("Check current password")
                    accounts.revoke(name,password=f["password"])
                    session.clear()
                    return redirect("/login")
                elif action=="disconnect":
                    accounts.revoke(name)
                    session.clear()
                    return redirect("/login")
                elif not g.user["owner"]:abort(403)
                elif action=="create":
                    accounts.add(f["name"],f["password"],quota=int(f.get("quota") or 0))
                    flash("Account created")
                elif action in ("disable","enable","reset"):
                    if f["name"]==accounts.owner():abort(403)
                    accounts.revoke(f["name"],enabled=action!="disable",password=f.get("password") if action=="reset" else None)
                    flash("Account updated and its devices disconnected")
                else:abort(400)
            except ValueError as exc:flash(str(exc))
        return render_template("family.html",user=g.user,users=accounts.users(),pair=pair,pin=accounts.pin)

    @app.after_request
    def headers(response):
        response.headers.update({"Cache-Control":"private, no-store","X-Content-Type-Options":"nosniff",
            "Referrer-Policy":"no-referrer","Content-Security-Policy":"default-src 'none'; script-src 'self'; connect-src 'self'; style-src 'unsafe-inline'; img-src 'self'; media-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"})
        return response

    @app.get("/logo.png")
    def logo():
        return send_file(RES/"drawable-nodpi/drive_mark.png")

    @app.get("/developer.png")
    def developer():
        return send_file(RES/"drawable-nodpi/sally.png")

    @app.route("/login",methods=["GET","POST"])
    def login():
        if request.method=="POST":
            user=accounts.login(request.form.get("name",""),request.form.get("password",""),request.remote_addr)
            if user:
                target=session.get("studio","/")
                session.clear()
                session.permanent=True
                session.update(name=user["name"],epoch=user["epoch"],team=False)
                return redirect(target if target.startswith("/studio?") else "/")
            return render_template("drive.html",login=True,wrong=True),401
        return render_template("drive.html",login=True)

    @app.post("/logout")
    def logout():
        session.clear()
        return redirect("/login")

    @app.get("/")
    def index():
        return listing()

    def listing(opened=None):
        root=g.drive
        tab=request.args.get("tab","files")
        if tab=="about":
            return render_template("drive.html",tab=tab,about=(RES/"raw/sally_details.txt").read_text(encoding="utf-8-sig"))
        query=request.args.get("q","").strip()
        folder=request.args.get("folder","").strip("/")
        prefix=folder+"/" if folder else ""
        folders=set()
        rows=[]
        for key,file,rel,_ in catalog.entries(root):
            if query.casefold() not in rel.casefold(): continue
            kind=library.kind(file)
            if tab=="gallery":
                if kind not in ("Photos","Videos"): continue
            elif not query:
                if not rel.startswith(prefix): continue
                if "/" in rel[len(prefix):]:
                    folders.add(rel[len(prefix):].split("/")[0])
                    continue
            stat=file.stat()
            rows.append(dict(key=key,name=rel if query else rel.split("/")[-1],kind=kind,size=stat.st_size,date=stat.st_mtime))
        rows.sort(key=lambda item:-item["date"])
        page=max(0,request.args.get("page",0,type=int))
        if opened:
            key,name,kind=opened
            if "tab" not in request.args:
                rel=next((r for k,_,r,_ in catalog.entries(root) if k==key),"")
                if "/" in rel:
                    return redirect(url_for("item",action="open",key=key,tab="files",folder=rel.rpartition("/")[0]))
            def link(k):return url_for("item",action="open",key=k,folder=folder,q=query,tab=tab)
            nav=workspace.navigation(rows,"key",key,link,lambda n:url_for("index",folder=folder,q=query,tab=tab,page=n//60,_anchor="file-"+key))
            return render_template("drive.html",tab="open",key=key,name=name,kind=kind,nav=nav)
        return render_template("drive.html",tab=tab,query=query,folder=folder,prefix=prefix,
            folders=sorted(folders),parent=folder.rpartition("/")[0],rows=rows[page*60:page*60+60],
            page=page,more=len(rows)>(page+1)*60)

    @app.get("/item/<action>/<key>")
    def item(action,key):
        root=g.drive
        file=catalog.resolve(root,key)
        name=file.name if file else key[25:]
        if file is None and library.BACKUP.fullmatch(key) and library.valid(root/key):
            file=root/key
        if file is None: abort(404)
        if action=="download":
            return send_file(file,as_attachment=True,download_name=name,mimetype="application/octet-stream")
        if action=="thumb":
            try: data=library.preview(file,360)
            except Exception: data=None
            if not data: abort(404)
            return Response(data,mimetype="image/jpeg")
        if action=="view":
            mime=mimetypes.guess_type(name)[0]
            if mime not in ("image/jpeg","image/png","image/gif","image/webp","image/avif","video/mp4","video/webm","video/quicktime","audio/mpeg","audio/wav","audio/ogg"):
                abort(415)
            return send_file(file,mimetype=mime,conditional=True)
        if action=="open":
            return listing((key,name,library.kind(file)))
        abort(404)
    @app.get("/viewer.js")
    def viewer_script():
        return send_file(BASE/"templates/viewer.js",mimetype="application/javascript")

    @app.route("/batch",methods=["GET","POST"])
    def batch():
        import batch_files
        from flask import flash
        root=g.drive
        if request.method=="POST":
            if not session.get("nonce") or request.form.get("nonce")!=session["nonce"]:abort(403)
            keys=request.form.getlist("key")
            action=request.form.get("action")
            if action=="zip" and keys:
                return send_file(batch_files.archive(root,keys),as_attachment=True,download_name="Sally-files.zip",mimetype="application/zip")
            if action not in ("trash","recover","duplicate"):abort(400)
            if session.get("team") and action!="duplicate" and not g.user["owner"]:abort(403)
            try:flash(batch_files.run(root,action,keys,request.form.get("destination","")))
            except ValueError as e:flash(str(e))
            return redirect(url_for("batch") if action in ("trash","recover") else url_for("index"))
        if session.get("team") and not g.user["owner"]:abort(403)
        return render_template("drive.html",tab="trash",recycled=batch_files.listing(root))

    @app.get("/appearance.js")
    def appearance():
        return send_file(BASE/"templates/appearance.js",mimetype="application/javascript")

    @app.get("/drafts.js")
    def script():
        return send_file(BASE/"templates/drafts.js",mimetype="application/javascript")

    @app.route("/draft/<key>",methods=["GET","POST"])
    def draft(key):
        import collab
        if request.method=="POST":
            if not session.get("nonce") or request.headers.get("X-Sally-Nonce")!=session["nonce"]:abort(403)
            return collab.draft(g.drive,key,g.user["name"],request.get_json())
        return collab.draft(g.drive,key,g.user["name"])
    import workspace
    workspace.browser(root,app)
    return app

def start(root,ctx,pem,*,accounts,on_ready=None,launch=True):
    app=create_app(root,accounts)
    server=make_server("0.0.0.0",8766,app,threaded=True,ssl_context=ctx)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    import os
    if os.getenv("SALLY_GUEST_RELAY")=="1":
        def only_links(environ,respond):
            if environ.get("PATH_INFO","").startswith("/s/") or environ.get("PATH_INFO") in ("/logo.png","/appearance.js"):
                environ["wsgi.url_scheme"]="https"
                return app(environ,respond)
            respond("404 Not Found",[("Content-Type","text/plain")])
            return [b"Guest links only"]
        try:
            relay=make_server("127.0.0.1",8767,only_links,threaded=True)
            threading.Thread(target=relay.serve_forever,daemon=True).start()
        except (SystemExit,OSError):pass
    if on_ready:
        on_ready(accounts.owner(),x509.load_pem_x509_certificate(pem.read_bytes()).fingerprint(hashes.SHA256()).hex(":"))
        if launch:
            threading.Thread(target=webbrowser.open,args=("https://127.0.0.1:8766/",),daemon=True).start()
        return server
    print("Sign in with your Sally Local Drive account.")
    print("Browser certificate SHA-256:",x509.load_pem_x509_certificate(pem.read_bytes()).fingerprint(hashes.SHA256()).hex(":"))
    for ip in sorted(set(socket.gethostbyname_ex(socket.gethostname())[2]+["127.0.0.1"])):
        if ipaddress.ip_address(ip).is_private:
            print(f"Open https://{ip}:8766/")
    threading.Thread(target=webbrowser.open,args=("https://127.0.0.1:8766/",),daemon=True).start()
    return server

