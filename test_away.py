"""Local regression tests. Never connect to a Google account."""
import tempfile,os,datetime,io
from pathlib import Path
from unittest.mock import patch
from PIL import Image
import workspace,creations,enhancements
with tempfile.TemporaryDirectory() as tmp:
    os.environ["USERPROFILE"]=tmp
    root=Path(tmp)
    buf=io.BytesIO()
    Image.new("RGB",(120,90),"blue").save(buf,"JPEG")
    creations.store(root,["Photos"],"one.jpg",buf.getvalue())
    year=datetime.date.today().year
    key=workspace.recap(root,workspace.records(root),year)
    assert workspace.keyfile(root,key).stat().st_size>0
    doc=creations.store(root,["Docs"],"one.txt",b"original")
    path=workspace.keyfile(root,doc)
    row={"id":doc,"name":"one.txt"}
    with patch.object(enhancements,"_google",object()),patch("google.auth.transport.requests.AuthorizedSession") as session:
        client=session.return_value.__enter__.return_value
        client.post.return_value.json.return_value={"id":"demo","webViewLink":"mock"}
        client.get.return_value.content=b"changed"
        assert enhancements.exchange(root,path,row,"google")=="mock"
        enhancements.exchange(root,path,row,"pull")
        assert path.read_bytes()==b"original"
        assert (root/"Google edits"/"one.txt").read_bytes()==b"changed"
print("Annual recap and simulated Google round trip passed.")
