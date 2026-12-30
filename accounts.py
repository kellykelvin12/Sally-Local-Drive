"""Local family accounts, expiring pairing grants and per-device credentials."""
import contextlib,hashlib,sqlite3,time,secrets,threading,re
from pathlib import Path
from werkzeug.security import generate_password_hash,check_password_hash
from drive_config import home
import catalog

class Accounts:
    def __init__(self,base,pin):
        self.base=Path(base).resolve()
        self.pin=pin[:8].upper()
        self.grants={}
        self.lock=threading.RLock()
        self.failures={}
        self.started=set()
        home().mkdir(exist_ok=True)
        self.path=home()/"family.sqlite"
        with self.db() as db:
            db.executescript("""
            CREATE TABLE IF NOT EXISTS users(name TEXT PRIMARY KEY, password TEXT, owner INTEGER, enabled INTEGER DEFAULT 1, epoch INTEGER DEFAULT 0, quota INTEGER DEFAULT 0);
            CREATE TABLE IF NOT EXISTS devices(hash TEXT PRIMARY KEY, name TEXT, created INTEGER);
            """)
    @contextlib.contextmanager
    def db(self):
        with contextlib.closing(sqlite3.connect(self.path,timeout=15)) as db, db:
            db.row_factory=sqlite3.Row
            yield db
    def users(self):
        with self.db() as db:return [dict(r) for r in db.execute("SELECT name,owner,enabled,epoch,quota FROM users ORDER BY owner DESC,name")]
    def owner(self):
        return next((u["name"] for u in self.users() if u["owner"]),None)
    def active(self,name):
        return next((u for u in self.users() if u["name"]==name and u["enabled"]),None)
    def add(self,name,password,owner=False,quota=0):
        name=name.strip().lower()
        if not re.fullmatch("[a-z0-9][a-z0-9_-]{1,30}",name):raise ValueError("Use 2–31 letters, numbers, dashes or underscores.")
        if not 10<=len(password)<=256:raise ValueError("Use a password of 10 to 256 characters.")
        with self.lock,self.db() as db:
            if owner and self.owner():raise ValueError("An owner already exists.")
            if not owner and not self.owner():raise ValueError("Set up the owner on the PC first.")
            try:db.execute("INSERT INTO users(name,password,owner,quota) VALUES(?,?,?,?)",(name,generate_password_hash(password),int(owner),max(0,int(quota))))
            except sqlite3.IntegrityError:raise ValueError("Username already taken.")
        return name
    def limit(self,scope,ip):
        with self.lock:
            now=time.monotonic()
            key=(scope,ip)
            recent=[t for t in self.failures.get(key,[]) if now-t<90]
            if len(recent)>=6:return False
            self.failures[key]=recent+[now]
            return True
    def login(self,name,pw,ip):
        if not self.limit("login",ip) or len(pw)>256:return None
        name=name.strip().lower()
        with self.db() as db:row=db.execute("SELECT password FROM users WHERE name=? AND enabled=1",(name,)).fetchone()
        if row and check_password_hash(row[0],pw):
            self.failures.pop(("login",ip),None)
            return self.active(name)
    def revoke(self,name,enabled=True,password=None):
        if password is not None and not 10<=len(password)<=256:raise ValueError("Password must have at least 10 characters.")
        with self.lock,self.db() as db:
            if not enabled and name==self.owner():raise ValueError("Cannot disable owner.")
            db.execute("UPDATE users SET epoch=epoch+1,enabled=? WHERE name=?",(int(enabled),name))
            if password:db.execute("UPDATE users SET password=? WHERE name=?",(generate_password_hash(password),name))
            db.execute("DELETE FROM devices WHERE name=?",(name,))
            self.grants={c:p for c,p in self.grants.items() if p[0]!=name}
    def issue(self,name):
        with self.lock:
            if not self.active(name):raise ValueError("Account unavailable")
            now=time.monotonic()
            self.grants={c:p for c,p in self.grants.items() if p[0]!=name and p[1]>now}
            while True:
                code="".join(secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(6))
                if code not in self.grants:break
            self.grants[code]=(name,now+300)
            return code
    def exchange(self,code,ip):
        with self.lock:
            if not self.limit("pair",ip):return None
            pair=self.grants.pop(code.upper(),None)
            if not pair or pair[1]<=time.monotonic() or not self.active(pair[0]):return None
            name=pair[0]
            secret=secrets.token_hex(32)
            with self.db() as db:db.execute("INSERT INTO devices VALUES(?,?,?)",(hashlib.sha256(secret.encode()).hexdigest(),name,int(time.time())))
            self.failures.pop(("pair",ip),None)
            return {"name":name,"token":secret}
    def lookup(self,secret):
        with self.db() as db:
            row=db.execute("SELECT name FROM devices JOIN users USING(name) WHERE hash=? AND enabled=1",(hashlib.sha256(secret).hexdigest(),)).fetchone()
            return row[0] if row else None
    def root(self,name,team=False):
        u=self.active(name)
        if not u:raise ValueError("Account unavailable")
        if u["owner"] and not team:return self.base
        root=self.base/"Sally Family"/("Shared" if team else "Member-"+name)
        if not catalog.safe(self.base,root):raise ValueError("Invalid folder")
        root.mkdir(parents=True,exist_ok=True)
        if not team:catalog.set_limit(root,u["quota"])
        return root
    def ensure_index(self,root):
        with self.lock:
            if root in self.started:return
            import people
            self.started.add(root)
            people.start(root)
    def guest_root(self,token):
        for u in self.users():
            if not u["enabled"]:continue
            for team in ([False,True] if u["owner"] else [False]):
                path=self.root(u["name"],team)
                with catalog.db(path) as db:
                    if db.execute("SELECT 1 FROM links WHERE token=?",(token,)).fetchone():return path
        return None
