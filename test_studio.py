from pathlib import Path
import os,tempfile,io,sys,re
from PIL import Image,ImageDraw,ImageFont
import smart,catalog,creations,web_drive,workspace
def run():
    with tempfile.TemporaryDirectory() as tmp:
        os.environ["USERPROFILE"]=tmp
        root=Path(tmp)
        from accounts import Accounts
        accounts=Accounts(root,"DEADBEEF")
        accounts.add("testuser","test-password",owner=True)
        accounts.ensure_index=lambda root:None
        app=web_drive.create_app(root,accounts)
        app.testing=True
        client=app.test_client()
        base="https://localhost"
        guest=app.test_client()
        def get(url="/studio",c=client):
            resp=c.get(url,base_url=base)
            assert resp.status_code==200,(url,resp.status_code)
            return resp.data
        def post(action,url="/studio",c=client,**fields):
            nonce=re.search(b'name="nonce" value="([^"]+)"',get(url,c))[1].decode()
            r=c.post(url,base_url=base,data=dict(action=action,nonce=nonce,**fields))
            assert r.status_code==302,(r.status_code,r.data[:200])
            return r.location
        client.post("/login",base_url=base,data={"name":"testuser","password":"test-password"})
        for tab in ["recent","upload","albums","links","memories","recap","stacks","places","favorites","documents","archive"]:
            get("/studio?mode="+tab)
        im=Image.new("RGB",(900,420),"white")
        font=ImageFont.truetype("arial.ttf",60)
        ImageDraw.Draw(im).text((50,90),"SALLY DRIVE 2026",font=font,fill="black")
        data=creations.encode(im)
        key=creations.store(root,["Photos"],"one.jpg",data)
        two=creations.store(root,["Photos"],"two.jpg",data)
        doc=creations.store(root,["Docs"],"one.txt",b"sample")
        item="/studio?item="+key
        assert b"Photo editor" in get(item)
        result=smart.inspect(workspace.keyfile(root,key))
        assert "SALLY" in result["text"] and result["tags"],result
        assert b"Edit text" in get("/studio?item="+doc)
        for action in ["animation","collage","highlight"]:
            assert "item=" in post(action,key=[key,two])
        assert "item=" in post("photo",key=key,sharp="1",erase="1")
        assert "item=" in post("write",key=doc,body="changed")
        assert b"Restore" in get("/studio?item="+doc)
        post("favorite",key=key)
        post("album",key=key,album="Family")
        assert b"one.jpg" in get("/studio?mode=albums")
        post("share",scope="album",album="Family",permission="view")
        token=next(iter(workspace.links(root)))
        url="/s/"+token
        assert b"one.jpg" in get(url,guest)
        assert b"one.jpg" in get(url+"/feed.json",guest)
        post("rule",term="two.jpg",album="Automatic")
        smart.apply_rules(root)
        assert b"Automatic" in get("/studio?mode=albums")
        assert guest.get("/studio",base_url=base).status_code==302
        assert guest.get(url+"/"+doc+"/download",base_url=base).status_code==404
        assert get(url+"/"+key+"/download",guest)==data
        assert guest.post(url,base_url=base,data={"key":key}).status_code==403
        post("revoke",token=token)
        assert guest.get(url,base_url=base).status_code==404
        post("share",key=doc,permission="edit")
        url="/s/"+next(iter(workspace.links(root)))
        post("comment",url,guest,key=doc,body="Hello")
        post("write",url,guest,key=doc,body="Guest edit")
        assert b"Guest edit" in get(url,guest)
        post("scan",files=(io.BytesIO(data),"test.jpg"),folder="Scans")
        assert any(f.suffix==".pdf" for _,f,_,_ in catalog.entries(root))
        assert workspace.keyfile(root,doc).read_bytes()==b"sample"
        import zipfile,office_editor
        for ext,part,xml in [("docx","word/document.xml","<root><t>before</t></root>"),("pptx","ppt/slides/slide1.xml","<root><t>before</t></root>"),("xlsx","xl/worksheets/sheet1.xml","<root><c r='A1'><v>23</v></c></root>")]:
            sample=root/("example."+ext)
            with zipfile.ZipFile(sample,"w") as z:z.writestr(part,xml)
            new=office_editor.runs(sample,{"part0":"42"})
            assert b">42<" in zipfile.ZipFile(io.BytesIO(new)).read(part)
        print("Studio checks passed")
if __name__=="__main__":run()
