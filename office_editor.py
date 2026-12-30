"""Edit literal text runs in compatible Office XML files without touching original packages."""
from pathlib import Path
from lxml import etree as et
import io,zipfile,re

def runs(path,edits=None):
    if path.suffix.lower() not in (".docx",".xlsx",".pptx") or path.stat().st_size>32_000_000:return []
    rows=[]
    dst=io.BytesIO()
    with zipfile.ZipFile(path) as z,zipfile.ZipFile(dst,"w",zipfile.ZIP_DEFLATED) as out:
        if sum(i.file_size for i in z.infolist())>75_000_000:raise ValueError("Office document too large for browser editing")
        for info in z.infolist():
            match=re.fullmatch(r"word/document.xml|ppt/slides/slide[0-9]+.xml|xl/(sharedStrings|worksheets/sheet[0-9]+).xml",info.filename)
            if not match and edits is None:continue
            data=z.read(info)
            if match:
                xml=et.fromstring(data,et.XMLParser(resolve_entities=False,no_network=True,load_dtd=False,huge_tree=False))
                changed=False
                for elem in xml.iter():
                    if not isinstance(elem.tag,str) or not elem.text or not elem.text.strip():continue
                    label=info.filename.split("/")[-1][:-4]
                    kind=et.QName(elem).localname
                    if kind=="v" and label.startswith("sheet"):
                        parent=elem.getparent()
                        if parent.get("t","n")!="n" or any(et.QName(x).localname=="f" for x in parent if isinstance(x.tag,str)):continue
                        label+=" · "+parent.get("r","")
                    elif kind!="t":continue
                    if len(rows)>=250:break
                    key="part"+str(len(rows))
                    rows.append((key,label,elem.text))
                    if edits is not None and key in edits and edits[key]!=elem.text:
                        if kind=="v" and not re.fullmatch(r"-?[0-9]+(?:\.[0-9]+)?",edits[key]):raise ValueError("Numeric cells need a number")
                        elem.text=edits[key]
                        changed=True
                if changed:data=et.tostring(xml,xml_declaration=True,encoding="utf-8",standalone=True)
            if edits is not None:out.writestr(info.filename,data)
    if edits is not None and not rows:raise ValueError("No compatible Office fields")
    return rows if edits is None else dst.getvalue()
