import receiver as r
import threading, tempfile, socket, ssl, json, hashlib
from pathlib import Path

with tempfile.TemporaryDirectory() as d, r.socketserver.ThreadingTCPServer(("127.0.0.1",0), r.Handler) as server:
    server.folder = Path(d)
    server.ctx,pin,server.token = r.identity(server.folder/"config")
    threading.Thread(target=server.serve_forever,daemon=True).start()
    ctx = ssl.create_default_context(cafile=str(server.folder/"config"/"identity.pem"))
    with ctx.wrap_socket(socket.create_connection(server.server_address),server_hostname="Local Backups") as s:
        assert hashlib.sha256(s.getpeercert(True)).hexdigest().startswith(pin)
        stream=s.makefile("rb")
        s.sendall((server.token+"\n").encode())
        assert stream.readline()==b"OK\n"
        data=b"photo"*80000
        meta=(json.dumps(dict(name="../test.jpg",size=len(data),hash=hashlib.sha256(data).hexdigest()))+"\n").encode()
        s.sendall(meta)
        assert stream.readline()==b"SEND\n"
        s.sendall(data)
        assert stream.readline()==b"OK\n"
        s.sendall(meta)
        assert stream.readline()==b"SKIP\n"
        assert next(server.folder.glob("*.jpg")).read_bytes()==data
        stream.close()
    def request(op,key="",token=server.token,name="",offset=0):
        with ctx.wrap_socket(socket.create_connection(server.server_address),server_hostname="Local Backups") as s:
            s.sendall((token+"\n").encode())
            with s.makefile("rb") as stream:
                if stream.readline()!=b"OK\n":
                    return None
                s.sendall((json.dumps(dict(op=op,id=key,name=name,fields=dict(offset=offset)))+"\n").encode())
                if op in ("list","inventory"):
                    return [json.loads(line) for line in stream]
                header=json.loads(stream.readline())
                return header,stream.read()
    from PIL import Image
    import io
    buf=io.BytesIO()
    Image.new("RGB",(1200,800),"teal").save(buf,"PNG")
    raw=buf.getvalue()
    key=hashlib.sha256(raw).hexdigest()[:24]+"-Camera 01.png"
    (server.folder/key).write_bytes(raw)
    (server.folder/"private.txt").write_text("do not list")
    assert request("list",token="wrong") is None
    manifest=request("inventory")
    assert manifest[-1]["end"] and any(i.get("digest")==key[:24] and i["size"]==len(raw) for i in manifest)
    entries=request("list")
    assert len(entries)==3 and entries[-1]["end"]
    assert any(row.get("id")==key and row["kind"]=="Photos" for row in entries)
    for op,width in [("thumb",320),("preview",1200)]:
        header,jpg=request(op,key)
        assert len(jpg)==header["size"] and Image.open(io.BytesIO(jpg)).width==width
    assert request("get",key)==({"size":len(raw)},raw)
    assert request("get",key,offset=31)==({"size":len(raw),"offset":31},raw[31:])
    for invalid in ["../private.txt","private.txt",key+":secret",key+"/../private.txt"]:
        assert "error" in request("get",invalid)[0]
    import catalog, people, numpy as np, cv2 as cv
    def upload(data,folders):
        with ctx.wrap_socket(socket.create_connection(server.server_address),server_hostname="Local Backups") as s:
            with s.makefile("rb") as stream:
                s.sendall((server.token+"\n").encode())
                assert stream.readline()==b"OK\n"
                meta=dict(name="test.png",size=len(data),hash=hashlib.sha256(data).hexdigest(),folders=folders)
                s.sendall((json.dumps(meta)+"\n").encode())
                ack=stream.readline()
                if ack==b"SEND\n":
                    s.sendall(data)
                    assert stream.readline()==b"OK\n"
                return ack
    folders=["DCIM","Camera","Trip"]
    assert upload(raw,folders)==b"SEND\n"
    assert upload(raw,folders)==b"SKIP\n"
    assert upload(raw+b"changed",folders)==b"SEND\n"
    assert (server.folder/"DCIM/Camera/Trip/test.png").read_bytes()==raw
    nested=[row for row in request("list") if row.get("path","").startswith("DCIM/Camera/Trip/")]
    assert len(nested)==2
    original=next(row for row in nested if row["path"].endswith("/test.png"))
    assert request("get",original["id"])[1]==raw
    for unsafe in ("..","a/b","C:\\Temp",""):
        try: catalog.clean(unsafe)
        except ValueError: continue
        raise AssertionError(unsafe)
    detector=cv.FaceDetectorYN.create("models/face_detection_yunet_2023mar.onnx","",(320,320),0.84)
    detector.detect(np.zeros((320,320,3),np.uint8))
    encoder=cv.FaceRecognizerSF.create("models/sface.onnx","")
    vec=encoder.feature(np.full((112,112,3),127,np.uint8)).flatten()
    vec=vec/np.linalg.norm(vec)
    with catalog.db(server.folder) as con:
        ids=people.assign(con,[(vec,jpg)])
        assert ids==people.assign(con,[(vec,jpg)])
        assert ids!=people.assign(con,[(-vec,jpg)])
        con.execute("INSERT INTO scanned VALUES(?,?)",(original["id"][:24],json.dumps(ids)))
    pid=str(ids[0])
    assert request("face",pid)[1]==jpg
    assert request("label",pid,name="Sample")[0]["ok"]
    assert any(row.get("people",{}).get(pid)=="Sample" for row in request("list"))
    server.shutdown()
    print("Passed")


