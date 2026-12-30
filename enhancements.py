"""Optional owner-initiated integrations. No remote calls during indexing."""
import base64,io,json,os,re,subprocess,tempfile,threading,time
from pathlib import Path
import requests
import catalog,creations,smart,library
from drive_config import home

_google=None
_lock=threading.Lock()

def connect():
    from google_auth_oauthlib.flow import InstalledAppFlow
    global _google
    client=home()/"google-client.json"
    if not client.is_file():raise ValueError("Place your Google desktop OAuth client JSON in "+str(client))
    flow=InstalledAppFlow.from_client_secrets_file(str(client),["https://www.googleapis.com/auth/drive.file"],autogenerate_code_verifier=True)
    _google=flow.run_local_server(host="127.0.0.1",port=0,timeout_seconds=180)

def office(path,name):
    import google.auth.transport.requests as transport
    if not _google:raise ValueError("Choose Connect Google on your Windows receiver first.")
    types={".txt":"document",".docx":"document",".xlsx":"spreadsheet",".csv":"spreadsheet",".pptx":"presentation"}
    kind=types.get(path.suffix.lower())
    if not kind or path.stat().st_size>5_000_000:raise ValueError("Choose DOCX, XLSX, PPTX, CSV or TXT up to 5 MB.")
    import mimetypes,secrets
    boundary=secrets.token_hex(16)
    metadata=json.dumps({"name":Path(name).stem,"mimeType":"application/vnd.google-apps."+kind})
    data=(f"--{boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n{metadata}\r\n--{boundary}\r\nContent-Type: {mimetypes.guess_type(name)[0]}\r\n\r\n").encode()+path.read_bytes()+f"\r\n--{boundary}--\r\n".encode()
    with transport.AuthorizedSession(_google) as client:
        r=client.post("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,webViewLink",data=data,
            headers={"Content-Type":"multipart/related; boundary="+boundary},timeout=80)
        if not r.ok:raise ValueError("Google Drive declined this upload.")
        return r.json()

def remote(root,file,row,action,prompt):
    try:
        if action in ("google","pull"):
            return exchange(root,file,row,action)
        if action=="zapier":
            url=os.getenv("SALLY_ZAPIER_HOOK","")
            if not re.fullmatch(r"https://hooks\.zapier\.com/hooks/catch/[A-Za-z0-9/_-]+",url):raise ValueError("Configure SALLY_ZAPIER_HOOK on your PC.")
            r=requests.post(url,json={k:row[k] for k in ("name","kind","size")},timeout=15,allow_redirects=False)
            if r.status_code//100!=2:raise ValueError("Webhook failed")
            return "File metadata sent"
        key=os.getenv("SALLY_GEMINI_KEY")
        if not key:raise ValueError("Set SALLY_GEMINI_KEY on the PC to enable this action.")
        model=os.getenv("SALLY_IMAGE_MODEL","gemini-2.5-flash-image") if action=="generate" else os.getenv("SALLY_TEXT_MODEL","gemini-2.5-flash")
        if not re.fullmatch("[a-zA-Z0-9.-]+",model):raise ValueError("Invalid model")
        parts=[{"text":prompt[:2000] or "Describe this item."}]
        if row["kind"]=="Photos":
            parts.append({"inlineData":{"data":base64.b64encode(library.preview(file,1536)).decode(),"mimeType":"image/jpeg"}})
        else:parts.append({"text":row["info"].get("text","")[:16000]})
        payload={"contents":[{"parts":parts}]}
        if action=="lookup":payload["tools"]=[{"google_search":{}}]
        if action=="generate":payload["generationConfig"]={"responseModalities":["TEXT","IMAGE"]}
        response=requests.post("https://generativelanguage.googleapis.com/v1beta/models/"+model+":generateContent",
            headers={"x-goog-api-key":key},json=payload,timeout=130,allow_redirects=False)
        if not response.ok:raise ValueError("Gemini request failed. Check your model, billing and permissions.")
        candidates=response.json().get("candidates") or []
        if not candidates:raise ValueError("No answer returned")
        candidate=candidates[0]
        answer=[]
        for part in candidate.get("content",{}).get("parts",[]):
            if "text" in part:answer.append(part["text"])
            image=part.get("inlineData")
            if action=="generate" and image:
                data=creations.encode(creations.photo(io.BytesIO(base64.b64decode(image["data"]))),"PNG")
                creations.store(root,["Edits"],file.stem+"-AI.png",data,row["id"])
                answer.append("Saved a new image in Edits.")
        for chunk in candidate.get("groundingMetadata",{}).get("groundingChunks",[]):
            if "web" in chunk:answer.append(chunk["web"].get("uri",""))
        return "\n".join(answer)[:2500]
    except requests.RequestException:raise ValueError("Provider unavailable. Check the PC connection.")

def trim(root,path,key,fields):
    start=float(fields["start"])
    end=float(fields["end"])
    if not 0<=start<end<=start+3600:raise ValueError("Choose a clip up to one hour")
    binary=smart.BASE/"ffmpeg.exe" if getattr(smart.sys,"frozen",False) else "ffmpeg"
    with tempfile.TemporaryDirectory() as d:
        out=Path(d)/"clip.mp4"
        cmd=[str(binary),"-v","error","-nostdin","-protocol_whitelist","file","-format_whitelist","mov,matroska,webm,avi","-ss",str(start),"-i",str(path),"-t",str(end-start),"-map","0:v:0","-c:v","libx264","-preset","veryfast","-threads","2","-pix_fmt","yuv420p"]
        cmd+=(["-an"] if fields.get("mute")=="true" else ["-map","0:a:0?","-c:a","aac"])
        subprocess.run(cmd+["-movflags","+faststart",str(out)],timeout=160,capture_output=True,check=True,creationflags=0x08000000)
        if out.stat().st_size>300_000_000:raise ValueError("Choose a shorter clip")
        return creations.store(root,["Clips"],path.stem+"-clip.mp4",out.read_bytes(),key)

def suggest_pet(root,image,key,name):
    import numpy as np,cv2 as cv
    with smart.lock:
        if smart.net is None:smart.net=cv.dnn.readNetFromONNX(str(smart.BASE/"models/objects.onnx"))
        pixels=np.asarray(smart.ImageOps.fit(image,(224,224)),np.float32)/255
        x=(pixels-np.array([.485,.456,.406],np.float32))/np.array([.229,.224,.225],np.float32)
        smart.net.setInput(x.transpose(2,0,1)[None,:,:,:])
        vec=smart.net.forward("onnx_node!squeezenet0_concat7").mean(axis=(2,3)).flatten()
        vec/=max(.0001,np.linalg.norm(vec))
    with catalog.db(root) as db:
        db.execute("CREATE TABLE IF NOT EXISTS pets(id TEXT PRIMARY KEY,name TEXT,vec BLOB)")
        if name is not None:
            db.execute("DELETE FROM pets WHERE id=?",(key,))
            if name:db.execute("INSERT INTO pets VALUES(?,?,?)",(key,name[:60],vec.tobytes()))
        candidates=[(float(np.dot(vec,np.frombuffer(buf,np.float32))),n) for n,buf in db.execute("SELECT name,vec FROM pets")]
        similarity,match=max(candidates,default=(0,None))
        return match if similarity>.89 else ""

def exchange(root,file,row,action):
    import google.auth.transport.requests as transport
    if not _google:raise ValueError("Connect Google on the PC first.")
    key=row["id"]
    with catalog.db(root) as db:
        db.execute("CREATE TABLE IF NOT EXISTS google_links(item TEXT PRIMARY KEY, remote TEXT)")
        link=db.execute("SELECT remote FROM google_links WHERE item=?",(key,)).fetchone()
    if action=="google":
        result=office(file,row["name"])
        with catalog.db(root) as db:
            db.execute("INSERT OR REPLACE INTO google_links VALUES(?,?)",(key,result["id"]))
        return result["webViewLink"]
    if not link:raise ValueError("Select the original item exported with this release first.")
    mime={".txt":"text/plain",".csv":"text/csv",
          ".docx":"application/vnd.openxmlformats-officedocument.wordprocessingml.document",
          ".xlsx":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
          ".pptx":"application/vnd.openxmlformats-officedocument.presentationml.presentation"}[file.suffix.lower()]
    with transport.AuthorizedSession(_google) as client:
        reply=client.get("https://www.googleapis.com/drive/v3/files/"+link[0]+"/export",params={"mimeType":mime},timeout=80)
        if not reply.ok:raise ValueError("Cannot import. Check the Google account and the 10 MB export limit.")
        new=creations.store(root,["Google edits"],row["name"],reply.content,key)
    with catalog.db(root) as db:
        db.execute("INSERT OR REPLACE INTO google_links VALUES(?,?)",(new,link[0]))
    return "Imported a version into Google edits. Refresh to view it."
