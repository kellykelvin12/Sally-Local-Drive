"""Non-destructive studio operations on verified library items."""
import hashlib, io, math, os, re, tempfile, subprocess, datetime as dt
from pathlib import Path
from PIL import Image,ImageEnhance,ImageOps,ImageFilter
import catalog,library,smart,people

def store(root,parts,name,data,source=None):
    digest=hashlib.sha256(data).hexdigest()
    target,skip=catalog.target_for(root,dict(folders=parts,name=name,hash=digest,size=len(data)))
    if not skip:
        with tempfile.NamedTemporaryFile(dir=target.parent,delete=False) as tmp:
            tmp.write(data)
        try:
            Path(tmp.name).rename(target)
            catalog.register(root,target,digest)
        finally: Path(tmp.name).unlink(missing_ok=True)
    rel=target.relative_to(root).as_posix()
    key=digest+"."+hashlib.sha256(rel.encode()).hexdigest()
    if source and key!=source:smart.tag(root,[key],revision=source)
    people.wake.set()
    smart.wake.set()
    return key

def photo(path):
    with Image.open(path,formats=["JPEG","PNG","WEBP","GIF","BMP","TIFF","AVIF"]) as im:
        if im.width*im.height>50000000:raise ValueError("Image is too large for the editor")
        return ImageOps.exif_transpose(im).convert("RGB")

def encode(im,fmt="JPEG",**opts):
    buf=io.BytesIO()
    im.save(buf,fmt,**opts)
    return buf.getvalue()

def scan(data):
    import cv2 as cv,numpy as np
    im=photo(io.BytesIO(data))
    im.thumbnail((2400,2400))
    gray=cv.cvtColor(np.asarray(im),cv.COLOR_RGB2GRAY)
    contours,_=cv.findContours(cv.Canny(cv.GaussianBlur(gray,(5,5),0),50,150),cv.RETR_LIST,cv.CHAIN_APPROX_SIMPLE)
    for c in sorted(contours,key=cv.contourArea,reverse=True)[:10]:
        poly=cv.approxPolyDP(c,.025*cv.arcLength(c,True),True)
        if len(poly)!=4 or cv.contourArea(c)<gray.size*.25:continue
        pts=poly.reshape(4,2).astype(np.float32)
        s=pts.sum(1); d=np.diff(pts,axis=1).flatten()
        a,b,e,f=pts[[s.argmin(),d.argmin(),s.argmax(),d.argmax()]]
        w,h=int(np.linalg.norm(b-a)),int(np.linalg.norm(f-a))
        if min(w,h)<80:continue
        mat=cv.getPerspectiveTransform(np.float32([a,b,e,f]),np.float32([[0,0],[w,0],[w,h],[0,h]]))
        gray=cv.warpPerspective(gray,mat,(w,h))
        break
    return Image.fromarray(cv.adaptiveThreshold(gray,255,cv.ADAPTIVE_THRESH_GAUSSIAN_C,cv.THRESH_BINARY,31,12)).convert("RGB")

def edit(path,form):
    import cv2 as cv,numpy as np
    im=photo(path)
    cmd=form.get("instruction","").casefold()
    def amount(k,d,lo,hi):return max(lo,min(hi,float(form.get(k) or d)))
    if "rotate" in cmd or form.get("turn"): im=im.transpose(Image.Transpose.ROTATE_270)
    if "square" in cmd or form.get("square"):im=ImageOps.fit(im,(min(im.size),)*2)
    if form.get("erase") or form.get("crop"):
        x=round(im.width*amount("x",0,0,99)/100)
        y=round(im.height*amount("y",0,0,99)/100)
        r=min(im.width,x+max(1,round(im.width*amount("w",25,1,100)/100)))
        b=min(im.height,y+max(1,round(im.height*amount("h",25,1,100)/100)))
        if form.get("erase"):
            if (r-x)*(b-y)>2000000:raise ValueError("Select a smaller area to erase")
            mask=np.zeros((im.height,im.width),np.uint8)
            mask[y:b,x:r]=255
            im=Image.fromarray(cv.inpaint(np.asarray(im),mask,4,cv.INPAINT_TELEA))
        else:im=im.crop((x,y,r,b))
    if "bright" in cmd:im=ImageOps.autocontrast(im,cutoff=1)
    im=ImageEnhance.Brightness(im).enhance(1.2 if "bright" in cmd else amount("brightness",1,.1,2))
    im=ImageEnhance.Contrast(im).enhance(amount("contrast",1,.1,2))
    im=ImageEnhance.Color(im).enhance(1.4 if "vivid" in cmd else amount("color",1,0,2))
    if form.get("mono") or "black and white" in cmd:im=ImageOps.grayscale(im).convert("RGB")
    if form.get("sharp") or "sharpen" in cmd or "unblur" in cmd:im=im.filter(ImageFilter.UnsharpMask(2,170,3))
    if form.get("remix") or "remix" in cmd:im=ImageOps.posterize(ImageOps.autocontrast(im),4)
    if form.get("small"):im.thumbnail((1920,1920))
    return encode(im,quality=78 if form.get("small") else 95)

def create(files,mode):
    if not 1<=len(files)<=24:raise ValueError("Choose between 1 and 24 photos")
    frames=[]
    for path in files:
        if library.kind(path)!="Photos":raise ValueError("Select photos only")
        im=photo(path)
        frames.append(ImageOps.pad(im,(960,640),color="#07162e"))
    if mode=="collage":
        cols=math.ceil(math.sqrt(len(frames)))
        canvas=Image.new("RGB",(cols*644,math.ceil(len(frames)/cols)*484),"white")
        for i,pic in enumerate(frames):canvas.paste(ImageOps.fit(pic,(640,480)),(i%cols*644,i//cols*484))
        return "jpg",encode(canvas,quality=92)
    if mode=="animation":
        return "gif",encode(frames[0],"GIF",save_all=True,append_images=frames[1:],duration=1100,loop=0)
    binary=smart.BASE/"ffmpeg.exe" if getattr(smart.sys,"frozen",False) else "ffmpeg"
    with tempfile.TemporaryDirectory() as d:
        for i,im in enumerate(frames):im.save(Path(d)/f"{i:02}.jpg",quality=92)
        out=Path(d)/"highlight.mp4"
        subprocess.run([str(binary),"-v","error","-filter_threads","1","-threads","1","-framerate","1/2","-i",str(Path(d)/"%02d.jpg"),"-an","-r","24","-c:v","libx264","-threads","2","-pix_fmt","yuv420p","-movflags","+faststart",str(out)],capture_output=True,timeout=120,check=True,creationflags=0x08000000)
        return "mp4",out.read_bytes()
