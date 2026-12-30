import os, sys, threading, webbrowser, winreg, socketserver, socket, traceback
from pathlib import Path
import tkinter as tk
from tkinter import ttk, filedialog, messagebox, simpledialog
import receiver, people, web_drive
from drive_config import home, saved_folder, remember

TITLE="Sally Local Drive"
BASE=Path(__file__).resolve().parent
RUN=r"Software\Microsoft\Windows\CurrentVersion\Run"
VALUE="SallyLocalDrive"
URL="https://127.0.0.1:8766/"
EXE=Path(sys.executable).resolve()
COMMAND=f'"{EXE}" --startup'

def registered():
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER,RUN) as key:
            return winreg.QueryValueEx(key,VALUE)[0].casefold()==COMMAND.casefold()
    except OSError:
        return False

def startup(enabled):
    if not getattr(sys,"frozen",False):
        return
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER,RUN) as key:
        if enabled:
            winreg.SetValueEx(key,VALUE,0,winreg.REG_SZ,COMMAND)
        elif registered():
            winreg.DeleteValue(key,VALUE)

def addresses():
    try:
        return sorted(set(socket.gethostbyname_ex(socket.gethostname())[2]))
    except OSError:
        return []

class Panel:
    def __init__(self,root):
        self.root=root
        self.auto="--startup" in sys.argv
        self.folder=saved_folder()
        self.running=False
        self.web=None
        root.title(TITLE)
        root.geometry("645x630")
        root.minsize(560,600)
        root.configure(bg="#f2f7ff")
        root.option_add("*Font","{Segoe UI} 10")
        logo=tk.PhotoImage(file=str(BASE/"app/src/main/res/drawable-nodpi/drive_mark.png"))
        self.logo=logo.subsample(max(1,round(logo.width()/68)))
        root.iconphoto(True,self.logo)
        head=tk.Frame(root,bg="#061a34")
        head.pack(fill="x")
        tk.Label(head,image=self.logo,bg="#061a34").pack(side="left",padx=18,pady=12)
        tk.Label(head,text=TITLE,bg="#061a34",fg="white",font=("Segoe UI",19,"bold")).pack(anchor="w",pady=(15,0))
        tk.Label(head,text="SALLY ENTERPRISES   /   PC RECEIVER",bg="#061a34",fg="#7edaff",font=("Segoe UI",9)).pack(anchor="w")
        body=tk.Frame(root,bg="#f2f7ff")
        body.pack(fill="both",expand=True,padx=24,pady=10)
        def label(text,bold=False):
            w=tk.Label(body,text=text,anchor="w",bg="#f2f7ff",fg="#103668",font=("Segoe UI",11 if bold else 10,"bold" if bold else "normal"))
            w.pack(fill="x",pady=(6,2))
            return w
        def field(caption):
            label(caption,True)
            line=tk.Frame(body,bg="#f2f7ff")
            line.pack(fill="x")
            var=tk.StringVar()
            ttk.Entry(line,textvariable=var,state="readonly").pack(side="left",fill="x",expand=True,ipady=4)
            return line,var
        self.status=label("Choose a private folder to start receiving backups.",True)
        row,self.location=field("Backup folder")
        self.location.set(str(self.folder or "No folder selected"))
        ttk.Button(row,text="Choose folder",command=self.choose).pack(side="left",padx=(6,0))
        row,self.ip=field("PC address for Android")
        self.ip.set(", ".join(addresses()))
        for caption,key in [("Owner pairing code · 5 minutes, one use","pair"),("Owner account and PC check","login")]:
            row,var=field(caption)
            setattr(self,key,var)
            ttk.Button(row,text="Copy",command=lambda v=var:self.copy(v.get())).pack(side="left",padx=(6,0))
        self.accounts=None
        self.links=label("Browser access starts with the receiver.")
        self.signature=""
        actions=tk.Frame(body,bg="#f2f7ff")
        actions.pack(fill="x",pady=8)
        self.openweb=ttk.Button(actions,text="Open browser",command=lambda:webbrowser.open(URL),state="disabled")
        self.openweb.pack(side="left")
        ttk.Button(actions,text="New code",command=self.new_code).pack(side="left",padx=4)
        ttk.Button(actions,text="PC backup",command=self.watch).pack(side="left",padx=4)
        ttk.Button(actions,text="Certificate",command=self.certificate).pack(side="left",padx=6)
        ttk.Button(actions,text="Open folder",command=self.explore).pack(side="left")
        ttk.Button(actions,text="Connect Google",command=self.google).pack(side="left")
        self.enabled=tk.BooleanVar(value=registered() or (not self.folder and not self.auto))
        tk.Checkbutton(body,text="Start minimized when I sign in to Windows",variable=self.enabled,command=self.toggle,bg="#f2f7ff",fg="#103668").pack(anchor="w")
        label("Minimize to keep backups running. Closing this window stops the receiver.")
        self.index=label("")
        root.update_idletasks()
        root.geometry(f"{max(645,root.winfo_reqwidth())}x{max(630,root.winfo_reqheight()+12)}")
        if self.folder:
            if self.auto: root.after(200,root.iconify)
            root.after(400,self.start)
        else:
            root.after(450,self.choose)

    def google(self):
        def connect():
            try:
                import enhancements
                enhancements.connect()
                msg="Connected for this session. Owner-only Studio exports are available."
            except Exception:msg="To connect, save a desktop OAuth client as "+str(home()/"google-client.json")+" and approve sign-in."
            self.root.after(0,lambda:messagebox.showinfo(TITLE,msg))
        threading.Thread(target=connect,daemon=True).start()
    def certificate(self):
        messagebox.showinfo("Browser certificate",self.signature or "The browser server has not started.")
    def explore(self):
        if self.folder and self.folder.is_dir(): os.startfile(str(self.folder))
    def copy(self,text):
        if text:
            self.root.clipboard_clear()
            self.root.clipboard_append(text)
    def toggle(self):
        try: startup(self.enabled.get())
        except OSError as e:
            self.enabled.set(registered())
            messagebox.showerror("Windows startup",str(e))
    def choose(self):
        value=filedialog.askdirectory(parent=self.root,title="Choose your Sally Local Drive backup folder",mustexist=True)
        if not value: return
        try: folder=remember(value)
        except OSError as e:
            messagebox.showerror(TITLE,str(e))
            return
        if self.running:
            if folder!=self.folder:
                messagebox.showinfo(TITLE,"Folder saved for the next start. Close and reopen Sally Local Drive when current transfers finish. Existing files will stay in their original folder.")
            return
        self.folder=folder
        self.location.set(str(folder))
        self.toggle()
        self.start()
    def refresh(self):
        ips=addresses()
        self.ip.set(", ".join(ips))
        if self.web:
            self.links.configure(text="   ".join("https://"+ip+":8766/" for ip in ips) or URL)
        import smart
        self.index.configure(text=people.state+"   •   "+smart.state if self.folder.is_dir() else "Backup drive disconnected. Reconnect it to resume.")
        self.root.after(10000,self.refresh)
    def new_code(self):
        if self.accounts:
            self.pair.set(self.accounts.issue(self.accounts.owner()))
            self.root.after(300000,lambda c=self.pair.get():self.pair.set("Expired") if self.pair.get()==c else None)
    def watch(self):
        if not self.running:return
        import pc_backup
        if pc_backup.source(self.folder):
            if messagebox.askyesno(TITLE,"Stop scheduled copies from "+str(pc_backup.source(self.folder))+"? Existing backups will stay."):
                pc_backup.set_source(self.folder,None)
            return
        value=filedialog.askdirectory(title="Back up this PC folder every 15 minutes",mustexist=True)
        if value:
            try:pc_backup.set_source(self.folder,Path(value))
            except ValueError as exc:messagebox.showerror(TITLE,str(exc))
    def ready(self,code,signature):
        self.login.set(code+"    •    "+self.accounts.pin)
        self.signature=signature
        self.openweb.configure(state="normal")
    def start(self):
        if self.running: return
        if not self.folder.is_dir():
            self.status.configure(text="Waiting for your saved drive. Reconnect it or choose another folder.")
            self.root.after(15000,self.start)
            return
        try:
            ctx,pin,token=receiver.identity(home())
            self.accounts=receiver.Accounts(self.folder,pin)
            if not self.accounts.owner():
                self.root.deiconify()
                name=simpledialog.askstring(TITLE,"Create the owner account for your existing drive.\nChoose a username.",parent=self.root)
                if not name:return
                pw=simpledialog.askstring(TITLE,"Create a password (at least 10 characters)",show="*",parent=self.root)
                if not pw:return
                if simpledialog.askstring(TITLE,"Confirm password",show="*",parent=self.root)!=pw:
                    raise ValueError("Passwords differ. Click Choose folder to retry.")
                self.accounts.add(name,pw,owner=True)
            server=socketserver.ThreadingTCPServer(("",8765),receiver.Handler)
        except (OSError,ValueError) as e:
            self.root.deiconify()
            self.status.configure(text="Could not start. Check whether Sally Local Drive is already running.")
            messagebox.showerror(TITLE,str(e))
            return
        self.running=True
        server.ctx,server.accounts,server.folder=ctx,self.accounts,self.folder
        threading.Thread(target=server.serve_forever,daemon=True).start()
        self.pair.set("Click New code to pair")
        self.login.set(self.accounts.owner()+"    •    "+self.accounts.pin)
        self.status.configure(text="Receiving backups on this PC")
        self.accounts.ensure_index(self.folder)
        import pc_backup
        pc_backup.start(self.folder)
        if os.getenv("SALLY_ANNUAL_RECAP")=="1":
            import workspace
            threading.Thread(target=workspace.yearly,args=(self.folder,),daemon=True).start()
        try:
            ctx,_,_=receiver.identity(home()/"web")
            self.web=web_drive.start(self.folder,ctx,home()/"web/identity.pem",accounts=self.accounts,on_ready=self.ready,launch=not self.auto)
        except (Exception,SystemExit) as e:
            self.links.configure(text="Browser unavailable. Check port 8766.")
        self.refresh()

def test():
    import tempfile,library
    with tempfile.TemporaryDirectory() as temp:
        os.environ["USERPROFILE"]=temp
        root=tk.Tk()
        root.withdraw()
        panel=Panel(root)
        root.update_idletasks()
        root.destroy()
        os.chdir(BASE)
        dest=Path(temp)/"My backup"
        dest.mkdir()
        remember(dest)
        assert saved_folder()==dest
        root=tk.Tk()
        root.withdraw()
        sys.argv.append("--startup")
        restored=Panel(root)
        assert restored.auto and restored.folder==dest
        root.destroy()
        sys.argv.pop()
        import test_receiver, test_web_drive
        import test_studio
        test_studio.run()
        import test_family
        test_family.run()
        assert library.preview(BASE/"windows/demo.mp4",320)
        assert (BASE/"app/src/main/res/raw/sally_details.txt").exists()
        assert (BASE/"app/src/main/res/drawable-nodpi/drive_mark.png").exists()

if __name__=="__main__":
    if "--self-test" in sys.argv:
        import tempfile
        with (Path(tempfile.gettempdir())/"SallyDrive-self-test.log").open("w",encoding="utf-8") as log:
            sys.stdout=sys.stderr=log
            try:
                test()
                print("ALL TESTS PASSED")
            except BaseException:
                traceback.print_exc()
                sys.exit(1)
    else:
        root=tk.Tk()
        Panel(root)
        root.mainloop()


