"""Local photo indexing. Face thumbnails, names and embeddings stay in the PC catalog."""
import io, json, threading, time
from pathlib import Path
from catalog import db, entries

wake=threading.Event()
state="Starting People"

def assign(con,vectors):
    import numpy as np
    profiles=[(key,np.frombuffer(blob,np.float32)) for key,blob in con.execute("SELECT id,vector FROM people")]
    result=[]
    for vec,jpg in vectors:
        score,key=max(((float(vec @ other),key) for key,other in profiles if key not in result),default=(-1,None))
        if score<0.48:
            key=con.execute("INSERT INTO people(name,vector,face) VALUES('',?,?)",(vec.tobytes(),jpg)).lastrowid
        result.append(key)
    return result

def worker(root):
    global state
    try:
        import cv2 as cv, numpy as np
        from library import preview,kind
        models=Path(__file__).parent/"models"
        cv.setNumThreads(2)
        detector=cv.FaceDetectorYN.create(str(models/"face_detection_yunet_2023mar.onnx"),"",(320,320),0.84)
        encoder=cv.FaceRecognizerSF.create(str(models/"sface.onnx"),"")
        while True:
            wake.clear()
            state="Grouping photos on your PC"
            with db(root) as con:
                done={row[0] for row in con.execute("SELECT digest FROM scanned")}
            for _,path,_,digest in list(entries(root)):
                if digest in done or kind(path)!="Photos":continue
                try:
                    image=cv.imdecode(np.frombuffer(preview(path,1280),np.uint8),cv.IMREAD_COLOR)
                    h,w=image.shape[:2]
                    detector.setInputSize((w,h))
                    faces=detector.detect(image)[1]
                    vectors=[]
                    if faces is not None:
                        for face in faces[:40]:
                            crop=encoder.alignCrop(image,face)
                            vec=encoder.feature(crop).flatten()
                            vectors.append((vec/max(np.linalg.norm(vec),1e-9),cv.imencode(".jpg",crop)[1].tobytes()))
                    with db(root) as con:
                        ids=assign(con,vectors)
                        con.execute("INSERT OR REPLACE INTO scanned VALUES(?,?)",(digest,json.dumps(ids)))
                    done.add(digest)
                except Exception as e:
                    print("Skipped photo during face scan:",path.name,type(e).__name__)
            state="People"
            wake.wait(1800)
    except Exception as e:
        state="People unavailable. Check PC models."
        print(state,e)

def start(root):
    import smart
    smart.start(root)
    threading.Thread(target=worker,args=(root,),daemon=True).start()
