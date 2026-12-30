import datetime as dt
import hashlib, json, os, re, secrets, socket, socketserver, ssl, sys, tempfile
from pathlib import Path
from library import browse
import catalog, people, threading, shutil
from accounts import Accounts
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization as ser
from cryptography.hazmat.primitives.asymmetric import ec

def identity(home):
    home.mkdir(parents=True, exist_ok=True)
    pem = home / "identity.pem"
    if not pem.exists():
        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME, "Local Backups")])
        now = dt.datetime.now(dt.timezone.utc)
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                .public_key(key.public_key()).serial_number(x509.random_serial_number())
                .not_valid_before(now - dt.timedelta(days=1))
                .not_valid_after(now + dt.timedelta(days=3650)).sign(key, hashes.SHA256()))
        pem.write_bytes(cert.public_bytes(ser.Encoding.PEM) + key.private_bytes(
            ser.Encoding.PEM, ser.PrivateFormat.PKCS8, ser.NoEncryption()))
    token = home / "secret"
    if not token.exists():
        token.write_text(secrets.token_hex(10))
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(pem)
    pin = x509.load_pem_x509_certificate(pem.read_bytes()).fingerprint(hashes.SHA256()).hex()[:24]
    return ctx, pin, token.read_text()

locks=[threading.Lock() for _ in range(64)]

def send_line(conn,data):
    conn.sendall((json.dumps(data)+"\n").encode())

class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        try:self.receive()
        except (OSError,ValueError,KeyError,TypeError,OverflowError):return
    def receive(self):
        self.request.settimeout(100)
        with self.server.ctx.wrap_socket(self.request,server_side=True) as conn, conn.makefile("rb") as stream:
            auth=stream.readline(128).strip()
            accounts=getattr(self.server,"accounts",None)
            name=None
            if accounts:
                if auth.startswith(b"PAIR "):
                    pair=accounts.exchange(auth[5:].decode("ascii"),self.client_address[0])
                    send_line(conn,pair or {"error":"Code invalid or expired. Generate another code or wait 90 seconds."})
                    return
                name=accounts.lookup(auth)
                if not name:return
                root=accounts.root(name)
                accounts.ensure_index(root)
            else:
                if not secrets.compare_digest(auth,self.server.token.encode()):return
                root=self.server.folder
            conn.sendall(b"OK\n")
            while line:=stream.readline(2_000_000):
                if accounts and accounts.lookup(auth)!=name:return
                meta=json.loads(line)
                if meta.get("op")=="studio" and accounts:
                    import mobile
                    try:
                        result=mobile.run(accounts,name,meta,stream)
                        send_line(conn,result)
                    except Exception as e:
                        send_line(conn,{"error":str(e)[:160] or "Could not finish"})
                    return
                if "op" in meta:
                    browse(accounts.root(name,True) if accounts and meta.get("team") else root,conn,meta)
                    return
                size,digest=meta["size"],meta["hash"]
                if not re.fullmatch("[0-9a-f]{64}",digest) or not 0<=size<=2**40:return
                with locks[int(digest[:2],16)%len(locks)]:
                    if not self.upload(root,conn,stream,meta,size,digest):return
    def upload(self,root,conn,stream,meta,size,digest):
        if "folders" in meta:
            try:target,skip=catalog.target_for(root,meta)
            except ValueError as e:
                conn.sendall((str(e)+"\n").encode())
                return False
        else:
            name=re.sub(r'[<>:"/\\|?*\x00-\x1f]',"_",meta["name"]).rstrip(" .")
            target=root/(digest[:24]+"-"+name[-90:])
            skip=target.is_file() and target.stat().st_size==size
            if not skip:catalog.check_space(root,size)
        if skip:
            conn.sendall(b"SKIP\n")
            return True
        partial=root/".sally-incoming"
        if not catalog.safe(root,partial):return False
        partial.mkdir(exist_ok=True)
        temp=partial/(digest+".part")
        if not catalog.safe(root,temp) or (temp.exists() and temp.stat().st_nlink!=1):return False
        offset=temp.stat().st_size if meta.get("resume") and temp.exists() else 0
        if offset>size:offset=0
        if shutil.disk_usage(root).free<size-offset:return False
        conn.sendall(("RESUME "+str(offset)+"\n").encode() if offset else b"SEND\n")
        with temp.open("ab" if offset else "wb") as f:
            left=size-offset
            while left:
                data=stream.read1(min(left,262144))
                if not data:return False
                f.write(data)
                left-=len(data)
        with temp.open("rb") as f:verified=hashlib.file_digest(f,"sha256").hexdigest()
        if verified!=digest:
            temp.unlink(missing_ok=True)
            return False
        temp.rename(target)
        if "folders" in meta:catalog.register(root,target,digest)
        conn.sendall(b"OK\n")
        people.wake.set()
        import smart
        smart.wake.set()
        return True

if __name__ == "__main__":
    from drive_config import saved_folder, remember
    path=saved_folder()
    if len(sys.argv)>1 and sys.argv[1]!="--choose":
        path=sys.argv[1]
    elif not path or "--choose" in sys.argv:
        from tkinter.filedialog import askdirectory
        path = askdirectory(title="Choose a private backup folder")
    if not path:
        sys.exit()
    folder = remember(path)
    ctx, pin, token = identity(Path.home() / ".localbackups")
    accounts=Accounts(folder,pin)
    if not accounts.owner():
        import getpass
        accounts.add(input("Choose your owner username: "),getpass.getpass("New password (10+ characters): "),owner=True)
    with socketserver.ThreadingTCPServer(("", 8765), Handler) as server:
        server.ctx, server.accounts, server.folder = ctx, accounts, folder
        print("Saving to", folder)
        print("PC addresses:", *socket.gethostbyname_ex(socket.gethostname())[2])
        print("One-use pairing code (5 minutes):",accounts.issue(accounts.owner()),"PC check:",accounts.pin)
        print("Leave this window open. Ctrl+C stops backups.")
        accounts.ensure_index(folder)
        try:
            import web_drive
            web_home=Path.home()/".localbackups"/"web"
            web_ctx,_,_=identity(web_home)
            web_drive.start(folder,web_ctx,web_home/"identity.pem",accounts=accounts)
        except (Exception,SystemExit) as exc:
            print("Browser unavailable. Android backups remain available.",exc)
        server.serve_forever()


