from pathlib import Path
import tempfile,threading,hashlib,os,ssl,http.client,io
from PIL import Image
from werkzeug.serving import make_server
import web_drive,receiver,catalog

with tempfile.TemporaryDirectory() as tmp:
    root=Path(tmp).resolve()
    os.environ["USERPROFILE"]=tmp
    cert,_,_=receiver.identity(root/"keys")
    photo=root/"Trip"/"Sally test.png"
    photo.parent.mkdir()
    Image.new("RGB",(48,32),"blue").save(photo)
    data=photo.read_bytes()
    catalog.register(root,photo,hashlib.sha256(data).hexdigest())
    key=next(catalog.entries(root))[0]
    from accounts import Accounts
    accounts=Accounts(root,"DEADBEEF")
    accounts.add("testuser","test-password",owner=True)
    accounts.ensure_index=lambda root:None
    app=web_drive.create_app(root,accounts)
    client=app.test_client()
    base="https://localhost"
    def get(p):
        return client.get(p,base_url=base)
    def post(p,code=""):
        return client.post(p,data=dict(name="testuser",password="test-password" if code=="local-test-only" else code),base_url=base)
    assert get("/").status_code==302
    assert get("/item/download/"+key).status_code==302
    assert get("/login").status_code==200
    assert post("/login","wrong").status_code==401
    assert post("/login","local-test-only").status_code==302
    assert b"Trip" in get("/").data
    assert b"Sally test.png" in get("/?folder=Trip").data
    assert b"Sally test.png" in get("/?tab=gallery").data
    assert b"0796566434" in get("/?tab=about").data
    assert get("/item/download/"+key).data==data
    for i in range(62):
        extra=photo.parent/f"file-{i}.txt"
        extra.write_bytes(str(i).encode())
        catalog.register(root,extra,hashlib.sha256(extra.read_bytes()).hexdigest())
    entries=sorted(catalog.entries(root),key=lambda r:-r[1].stat().st_mtime)
    page=get("/item/open/"+entries[59][0]+"?tab=files&folder=Trip").data
    assert b'rel="next"' in page and entries[60][0].encode() in page and b'rel="prev"' in page
    assert b'page=1' in get("/item/open/"+entries[60][0]+"?tab=files&folder=Trip").data
    assert b'rel="next"' not in get("/item/open/"+key+"?tab=gallery").data
    assert b'viewer.js' in get("/studio?item="+key).data
    assert get("/item/view/"+key).data==data
    assert get("/item/thumb/"+key).mimetype=="image/jpeg"
    assert get("/item/download/private.txt").status_code==404
    assert client.get("/",base_url=base,environ_overrides={"REMOTE_ADDR":"192.168.1.23"}).status_code==200
    assert client.get("/",base_url=base,environ_overrides={"REMOTE_ADDR":"203.0.113.9"}).status_code==403
    post("/logout")
    assert get("/").status_code==302
    server=make_server("127.0.0.1",0,app,threaded=True,ssl_context=cert)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    ctx=ssl.create_default_context(cafile=str(root/"keys"/"identity.pem"))
    ctx.check_hostname=False
    conn=http.client.HTTPSConnection("127.0.0.1",server.server_port,context=ctx,timeout=8)
    conn.request("GET","/login")
    assert b"Sally Local Drive" in conn.getresponse().read()
    server.shutdown()
    server.server_close()
    print("HTTPS and browser tests passed")
