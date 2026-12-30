"""Integration checks use private temporary folders and loopback sockets only."""
import os,ssl,tempfile,threading,socket,socketserver,re,hashlib,json,io
from pathlib import Path
import accounts,receiver,web_drive,workspace,mobile,pc_backup,catalog,smart,enhancements,creations,collab
def run():
    with tempfile.TemporaryDirectory() as temp:
        os.environ["USERPROFILE"]=temp
        root=Path(temp)/"Backup"
        root.mkdir()
        ctx,pin,_=receiver.identity(Path(temp)/"cert")
        db=accounts.Accounts(root,pin)
        db.ensure_index=lambda root:None
        db.add("owner","test-password",True)
        app=web_drive.create_app(root,db)
        app.testing=True
        c=app.test_client()
        base="https://localhost"
        def login(client,name):
            return client.post("/login",base_url=base,data=dict(name=name,password="test-password"))
        assert login(c,"owner").status_code==302
        def post(client,**fields):
            page=client.get("/family",base_url=base)
            nonce=re.search(b'name="nonce" value="([^"]+)"',page.data)[1].decode()
            return client.post("/family",base_url=base,data=dict(nonce=nonce,**fields))
        assert post(c,action="create",name="sally",password="test-password",quota="1").status_code==200
        other=app.test_client()
        assert login(other,"sally").status_code==302
        assert post(other,action="create",name="hacker",password="test-password").status_code==403
        import batch_files,zipfile
        batch=[creations.store(root,["Drafts"],f"note-{i}.txt",str(i).encode()) for i in range(3)]
        def batch_call(action,keys):
            return mobile.run(db,"owner",{"fields":{"action":action,"key":keys,"folder":"More"}},None)
        batch_call("duplicate",batch)
        assert (root/"More/Drafts/note-1.txt").read_bytes()==b"1"
        with batch_files.archive(root,batch) as buf:
            with zipfile.ZipFile(buf) as z:assert len(z.namelist())==3
        batch_call("trash",batch)
        assert not catalog.resolve(root,batch[0])
        tokens=[r["id"] for r in batch_call("trashlist",[])["rows"]]
        assert len(tokens)==3
        batch_call("recover",tokens)
        assert catalog.resolve(root,batch[1]).read_bytes()==b"1"
        private=creations.store(root,["Photos"],"private.txt",b"Only for the owner")
        assert other.get("/item/download/"+private,base_url=base).status_code==404
        assert post(other,action="team").status_code==302
        team=db.root("owner",True)
        lines=creations.store(team,["Projects"],"lines.md",b"one\ntwo")
        collab.draft(team,lines,"owner",dict(version=0,body="first\ntwo"))
        assert collab.draft(team,lines,"sally",dict(version=0,body="one\nsecond"))["body"]=="first\nsecond"
        shared=creations.store(team,["Projects"],"test.md",b"Collaborate")
        assert other.get("/item/download/"+shared,base_url=base).data==b"Collaborate"
        assert collab.draft(team,shared,"owner",dict(version=0,body="test"))["version"]==1
        assert collab.draft(team,shared,"sally",dict(version=0,body="conflict"))["conflict"]
        assert collab.draft(team,shared,"sally")["body"]=="test"
        assert other.get("/studio?item="+shared,base_url=base).status_code==200
        assert post(other,action="personal").status_code==302
        code=re.search(b"<b>([A-Z0-9]{6})</b>",post(other,action="pair").data)[1]
        with socketserver.ThreadingTCPServer(("127.0.0.1",0),receiver.Handler) as server:
            server.ctx,server.accounts=ctx,db
            threading.Thread(target=server.serve_forever,daemon=True).start()
            trust=ssl.create_default_context(cafile=str(Path(temp)/"cert"/"identity.pem"))
            def conn():
                return trust.wrap_socket(socket.create_connection(server.server_address,timeout=8),server_hostname="Local Backups")
            def auth(cred):
                s=conn()
                s.sendall(cred+b"\n")
                return s
            with auth(b"PAIR "+code) as s:
                result=json.loads(s.recv(1024))
                assert result["name"]=="sally"
                token=result["token"].encode()
            with auth(b"PAIR "+code) as s:assert "error" in json.loads(s.recv(1024))
            data=os.urandom(300000)
            payload=dict(folders=["Trip"],name="evidence.bin",size=len(data),hash=hashlib.sha256(data).hexdigest(),resume=True)
            for offset in [0,101113]:
                with auth(token) as s:
                    assert s.recv(128)==b"OK\n"
                    s.sendall((json.dumps(payload)+"\n").encode())
                    assert s.recv(128)==(b"SEND\n" if offset==0 else b"RESUME 101113\n")
                    s.sendall(data[offset:] if offset else data[:101113])
                    if offset:assert s.recv(128)==b"OK\n"
            assert (db.root("sally")/"Trip"/"evidence.bin").read_bytes()==data
            assert not (root/"Trip"/"evidence.bin").exists()
            def rpc(action,**fields):
                with auth(token) as s:
                    assert s.recv(128)==b"OK\n"
                    s.sendall((json.dumps(dict(op="studio",fields=dict(action=action,**fields)))+"\n").encode())
                    return json.loads(s.makefile("rb").readline())
            item=rpc("new",name="Project",body="demo",folder="Notes")["item"]
            assert rpc("details",key=item)["text"]=="demo"
            assert "error" in rpc("details",key=private)
            assert len(rpc("list")["rows"])==2
            assert rpc("sync",filename="Project.txt",digest=item[:24],body="updated")["item"]!=item
            assert rpc("to_team",key=[item])["message"]
            assert post(c,action="disable",name="sally").status_code==200
            assert other.get("/",base_url=base).status_code==302
            assert db.lookup(token) is None
            server.shutdown()
        src=Path(temp)/"Documents"
        src.mkdir()
        (src/"sample.md").write_text("test")
        pc_backup.set_source(root,src)
        pc_backup.wake.clear()
        pc_backup.scan(root)
        assert (root/"PC backups/Documents/sample.md").read_text()=="test"
        assert "Nairobi" in smart.city(-1.2864,36.8172)
        movie=Path(__file__).parent/"windows/demo.mp4"
        assert enhancements.trim(root,movie,"video",{"start":0,"end":0.7})
        print("Family, pairing, resume, shared drafts, native Studio, PC sync, geocoding and trim passed")
if __name__=="__main__":run()
