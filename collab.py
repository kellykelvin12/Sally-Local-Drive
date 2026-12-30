"""Shared, revision-checked drafts for editable text. Originals are immutable."""
import time,catalog,workspace
def merge(base,local,remote):
    if local==remote:return local
    if local==base:return remote
    if remote==base:return local
    lines=[x.splitlines(True) for x in (base,local,remote)]
    if len(set(map(len,lines)))!=1:return None
    result=[]
    for old,mine,theirs in zip(*lines):
        if old!=mine and old!=theirs and mine!=theirs:return None
        result.append(theirs if mine==old else mine)
    return "".join(result)

def draft(root,key,actor,changes=None):
    path=workspace.keyfile(root,key)
    if path.suffix.lower() not in (".txt",".md",".csv") or path.stat().st_size>=200000:raise ValueError("Select a small text file")
    with catalog.db(root) as db:
        db.execute("CREATE TABLE IF NOT EXISTS drafts(id TEXT PRIMARY KEY, version INTEGER, body TEXT, author TEXT)")
        db.execute("INSERT OR IGNORE INTO drafts VALUES(?,0,?,'')",(key,path.read_bytes().decode("utf-8","replace")))
        db.execute("CREATE TABLE IF NOT EXISTS draft_history(id TEXT,version INTEGER,body TEXT,PRIMARY KEY(id,version))")
        version,body,author=db.execute("SELECT version,body,author FROM drafts WHERE id=?",(key,)).fetchone()
        conflict=False
        if changes is not None:
            requested=int(changes["version"])
            text=changes["body"]
            if len(text.encode())>200000:raise ValueError("Draft too large")
            if requested!=version:
                history=db.execute("SELECT body FROM draft_history WHERE id=? AND version=?",(key,requested)).fetchone()
                text=merge(history[0],text,body) if history else None
            if text is None or len(text.encode())>200000:conflict=True
            elif text!=body:
                db.execute("INSERT INTO draft_history VALUES(?,?,?)",(key,version,body))
                db.execute("DELETE FROM draft_history WHERE id=? AND version<?",(key,version-9))
                version,body,author=version+1,text,actor
                db.execute("UPDATE drafts SET version=?,body=?,author=? WHERE id=?",(version,body,author,key))
        return dict(version=version,body=body,author=author,conflict=conflict)
