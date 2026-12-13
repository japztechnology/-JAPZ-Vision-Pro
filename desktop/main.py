"""JAPZ Vision Pro Windows preview: authorized RTSP streams, local DPAPI storage."""
import os
os.environ.setdefault("OPENCV_FFMPEG_CAPTURE_OPTIONS", "rtsp_transport;tcp")
os.environ.setdefault("OPENCV_LOG_LEVEL", "SILENT")
os.environ.setdefault("OPENCV_FFMPEG_LOGLEVEL", "-8")
import json, threading, time, queue, uuid, re, urllib.request, webbrowser, hashlib
from pathlib import Path
from urllib.parse import urlsplit
import tkinter as tk
from tkinter import ttk, messagebox, filedialog
import cv2
from PIL import Image, ImageTk
import win32crypt

BG="#10151c"; PANEL="#1a222e"; GOLD="#e8c36a"; WHITE="#f5f5f5"; MUTED="#9ba9bc"; LINE="#344153"; LIVE="#72d7a5"
ROOT=Path(os.environ.get("LOCALAPPDATA",str(Path.home())))/"JAPZ Vision Pro"
STORE=ROOT/"devices.dpapi"
VERSION="10.0"
REPO="japztechnology/-JAPZ-Vision-Pro"
UPDATE_ASSET="JAPZ-Vision-Pro-Windows.exe"
def version_tuple(tag):
    if not re.fullmatch(r"(?:windows-)?v?[0-9]{1,6}(\.[0-9]{1,6}){0,2}",tag):return None
    parts=[int(x) for x in tag.removeprefix("windows-").lstrip("v").split(".")]
    return tuple(parts+[0]*(3-len(parts)))
def check_release():
    endpoint="https://api.github.com/repos/"+REPO+"/releases?per_page=100"
    req=urllib.request.Request(endpoint,headers={"User-Agent":"JAPZ-Vision-Pro","Accept":"application/vnd.github+json"})
    with urllib.request.urlopen(req,timeout=8) as response:
        if response.geturl()!=endpoint:raise ValueError("Unexpected URL")
        raw=response.read(4194305)
    if len(raw)>4194304:raise ValueError("Response too large")
    candidates=[]
    for data in json.loads(raw):
        tag=data["tag_name"];v=version_tuple(tag)
        if v is None or data.get("draft") or data.get("prerelease"):continue
        expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
        if any(a.get("name")==UPDATE_ASSET and a.get("browser_download_url")==expected for a in data.get("assets",[])):candidates.append((v,tag,expected))
    if not candidates:return ("missing","","")
    v,tag,url=max(candidates)
    return ("update",tag,url) if v>version_tuple(VERSION) else ("current",tag,"")
def read_update_asset(url,limit,output=None):
    req=urllib.request.Request(url,headers={"User-Agent":"JAPZ-Vision-Pro"})
    digest=hashlib.sha256()
    with urllib.request.urlopen(req,timeout=30) as response:
        final=urlsplit(response.geturl())
        if final.scheme!="https" or final.hostname not in ("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com"):raise ValueError("Unexpected download host")
        total=0; chunks=[]
        while True:
            chunk=response.read(65536)
            if not chunk:break
            total+=len(chunk)
            if total>limit:raise ValueError("Download too large")
            digest.update(chunk)
            if output is None:chunks.append(chunk)
            else:output.write(chunk)
        if not total:raise ValueError("Empty download")
    return (b"".join(chunks) if output is None else digest.hexdigest())
def download_update(tag,url,destination):
    expected_url="https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
    if url!=expected_url or version_tuple(tag) is None:raise ValueError("Invalid release URL")
    sums=read_update_asset(expected_url.rsplit("/",1)[0]+"/SHA256SUMS.txt",65536).decode("ascii")
    expected=None
    for line in sums.splitlines():
        parts=line.split()
        if len(parts)==2 and parts[1].lstrip("*")==UPDATE_ASSET and re.fullmatch(r"[0-9a-f]{64}",parts[0]):expected=parts[0]
    if expected is None:raise ValueError("Checksum missing")
    target=Path(destination);temp=target.with_name(target.name+"."+uuid.uuid4().hex+".part")
    try:
        with temp.open("xb") as f:actual=read_update_asset(url,250*1024*1024,f)
        if actual!=expected:raise ValueError("Checksum mismatch")
        os.replace(temp,target)
        return str(target)
    finally:
        if temp.exists():temp.unlink()
def load():
    if not STORE.exists(): return []
    return json.loads(win32crypt.CryptUnprotectData(STORE.read_bytes(),None,None,None,0)[1].decode("utf-8"))
def save(devices):
    ROOT.mkdir(parents=True,exist_ok=True)
    data=win32crypt.CryptProtectData(json.dumps(devices).encode("utf-8"),"JAPZ Vision Pro",None,None,None,0)
    tmp=STORE.with_suffix(".tmp"); tmp.write_bytes(data); os.replace(tmp,STORE)
def valid_rtsp(url):
    try:
        u=urlsplit(url); return u.scheme=="rtsp" and bool(u.hostname) and not u.fragment and not any(c.isspace() for c in url) and (u.port is None or 1<=u.port<=65535)
    except ValueError: return False
class Stream:
    def __init__(self, url):
        self.url=url; self.stop=threading.Event(); self.frames=queue.Queue(maxsize=1)
        self.status="Connecting"; self.latest=None
        threading.Thread(target=self.run,daemon=True).start()
    def run(self):
        while not self.stop.is_set():
            cap=None
            try:
                cap=cv2.VideoCapture(self.url,cv2.CAP_FFMPEG,[cv2.CAP_PROP_OPEN_TIMEOUT_MSEC,5000,cv2.CAP_PROP_READ_TIMEOUT_MSEC,5000])
                if not cap.isOpened(): self.status="Unavailable — retrying"
                else:
                    while not self.stop.is_set():
                        ok,frame=cap.read()
                        if not ok: self.status="Disconnected — retrying"; break
                        self.status="Live"
                        h,w=frame.shape[:2]; scale=min(1,1280/max(w,1),720/max(h,1))
                        if scale<1: frame=cv2.resize(frame,(max(1,int(w*scale)),max(1,int(h*scale))),interpolation=cv2.INTER_AREA)
                        rgb=cv2.cvtColor(frame,cv2.COLOR_BGR2RGB); self.latest=rgb
                        try: self.frames.get_nowait()
                        except queue.Empty: pass
                        try: self.frames.put_nowait(rgb)
                        except queue.Full: pass
            except Exception: self.status="Stream unavailable — retrying"
            finally:
                if cap is not None: cap.release()
            self.stop.wait(3)
class App:
    def __init__(self,root,smoke=False):
        self.root=root;root.title("JAPZ Vision Pro | Windows "+VERSION);root.geometry("1360x820");root.minsize(1040,640);root.configure(bg=BG)
        self.devices=[];self.storage_ok=True
        if not smoke:
            try:self.devices=load()
            except Exception:self.storage_ok=False;messagebox.showerror("Secure storage","Could not read encrypted devices. No data will be overwritten.")
        self.workers=[];self.tiles=[];self.page=0;self.count=4;self.full=False;self.update_queue=queue.Queue();self.checking=False;self.override=None
        style=ttk.Style(root);style.theme_use("clam")
        style.configure("TButton",padding=(10,8),background="#263343",foreground=WHITE,borderwidth=0,relief="flat",font=("Segoe UI",10))
        style.map("TButton",background=[("active","#3a4a60"),("disabled","#18212c")],foreground=[("disabled",MUTED)])
        style.configure("Gold.TButton",background=GOLD,foreground=BG,font=("Segoe UI",10,"bold"))
        style.map("Gold.TButton",background=[("active","#f9df96")])
        style.configure("Selected.TButton",background="#5a4929",foreground=GOLD,font=("Segoe UI",10,"bold"))
        self.top=tk.Frame(root,bg=PANEL);self.top.pack(fill="x",padx=16,pady=(14,10))
        identity=tk.Frame(self.top,bg=PANEL);identity.pack(side="left",padx=16,pady=12)
        tk.Label(identity,text="J",bg=GOLD,fg=BG,font=("Segoe UI",23,"bold"),width=2).pack(side="left",padx=(0,12))
        brand=tk.Frame(identity,bg=PANEL);brand.pack(side="left")
        tk.Label(brand,text="JAPZ VISION PRO",fg=WHITE,bg=PANEL,font=("Segoe UI",19,"bold")).pack(anchor="w")
        tk.Label(brand,text="VIDEO MANAGEMENT SYSTEM  /  WINDOWS",fg=GOLD,bg=PANEL,font=("Segoe UI",9)).pack(anchor="w")
        self.clock=tk.Label(self.top,bg=PANEL,fg=WHITE,font=("Segoe UI",11));self.clock.pack(side="right",padx=18)
        ttk.Button(self.top,text="Updates",command=lambda:self.check_updates(True)).pack(side="right",padx=8)
        tk.Label(self.top,text="LOCAL WORKSPACE",bg="#203a32",fg=LIVE,padx=10,pady=6,font=("Segoe UI",9,"bold")).pack(side="right",padx=6)
        self.body=tk.Frame(root,bg=BG);self.body.pack(fill="both",expand=True,padx=16,pady=(0,14))
        self.sidebar=tk.Frame(self.body,bg=PANEL,width=275);self.sidebar.pack(side="left",fill="y",padx=(0,12));self.sidebar.pack_propagate(False)
        tk.Label(self.sidebar,text="Device manager",fg=WHITE,bg=PANEL,font=("Segoe UI",17,"bold")).pack(anchor="w",padx=16,pady=(18,2))
        self.library_count=tk.Label(self.sidebar,bg=PANEL,fg=MUTED,font=("Segoe UI",10));self.library_count.pack(anchor="w",padx=16,pady=(0,12))
        ttk.Button(self.sidebar,text="+  Add camera",style="Gold.TButton",command=self.edit).pack(fill="x",padx=14,pady=(0,10))
        tk.Label(self.sidebar,text="SEARCH DEVICES",bg=PANEL,fg=MUTED,font=("Segoe UI",9,"bold")).pack(anchor="w",padx=16)
        self.search=tk.StringVar();self.search.trace_add("write",lambda *_:self.refresh())
        entry=tk.Entry(self.sidebar,textvariable=self.search,bg=BG,fg=WHITE,insertbackground=WHITE,relief="flat",font=("Segoe UI",11),highlightthickness=1,highlightbackground=LINE,highlightcolor=GOLD)
        entry.pack(fill="x",ipady=7,padx=14,pady=(5,10))
        library=tk.Frame(self.sidebar,bg=BG);library.pack(fill="both",expand=True,padx=14,pady=(0,10))
        scroll=ttk.Scrollbar(library,orient="vertical");scroll.pack(side="right",fill="y")
        self.listbox=tk.Listbox(library,bg=BG,fg=WHITE,selectbackground="#59492c",selectforeground=GOLD,highlightthickness=0,borderwidth=0,font=("Segoe UI",11),exportselection=False,yscrollcommand=scroll.set)
        self.listbox.pack(side="left",fill="both",expand=True,padx=6,pady=7);scroll.config(command=self.listbox.yview)
        self.listbox.bind("<Double-Button-1>",lambda _:self.watch());self.listbox.bind("<<ListboxSelect>>",lambda _:self.selection_changed())
        self.empty_library=tk.Label(library,text="No devices yet\nAdd your first camera",bg=BG,fg=MUTED,font=("Segoe UI",11),justify="center")
        self.action_buttons=[]
        actions=tk.Frame(self.sidebar,bg=PANEL);actions.pack(fill="x",padx=12,pady=(0,10))
        for idx,(label,fn) in enumerate([("Live view",self.watch),("Edit",self.edit_selected),("Remove",self.remove)]):
            b=ttk.Button(actions,text=label,command=fn);b.grid(row=0,column=idx,sticky="ew",padx=2);actions.columnconfigure(idx,weight=1);self.action_buttons.append(b)
        ttk.Button(self.sidebar,text="Recording playback",command=self.replay).pack(fill="x",padx=14,pady=(0,8))
        tk.Label(self.sidebar,text="Encrypted local device storage",bg=PANEL,fg=MUTED,font=("Segoe UI",9)).pack(pady=(0,12))
        self.right=tk.Frame(self.body,bg=BG);self.right.pack(side="left",fill="both",expand=True)
        self.heading=tk.Frame(self.right,bg=BG);self.heading.pack(fill="x",pady=(2,12))
        ht=tk.Frame(self.heading,bg=BG);ht.pack(side="left")
        tk.Label(ht,text="Live monitoring",font=("Segoe UI",23,"bold"),fg=WHITE,bg=BG).pack(anchor="w")
        tk.Label(ht,text="Monitor your authorized camera streams",font=("Segoe UI",10),fg=MUTED,bg=BG).pack(anchor="w")
        self.stats=tk.Label(self.heading,bg=PANEL,fg=LIVE,font=("Segoe UI",11,"bold"),padx=14,pady=12);self.stats.pack(side="right")
        self.toolbar=tk.Frame(self.right,bg=PANEL);self.toolbar.pack(fill="x",pady=(0,8))
        layouts=tk.Frame(self.toolbar,bg=PANEL);layouts.pack(side="left",padx=8,pady=8)
        self.layout_buttons={}
        for n in [1,4,9,16]:
            b=ttk.Button(layouts,text=str(n)+" CH",width=6,command=lambda n=n:self.layout(n));b.pack(side="left",padx=2);self.layout_buttons[n]=b
        self.controls=tk.Frame(self.right,bg=BG);self.controls.pack(fill="x",pady=(0,8))
        self.range=tk.Label(self.controls,bg=BG,fg=MUTED,font=("Segoe UI",9));self.range.pack(side="left")
        for label,fn in [("Full screen",self.toggle),("Stop",self.pause_grid),("Reconnect",self.reconnect),("Next",lambda:self.shift(1)),("Previous",lambda:self.shift(-1))]:
            ttk.Button(self.controls,text=label,command=fn).pack(side="right",padx=(4,0))
        self.grid=tk.Frame(self.right,bg=BG);self.grid.pack(fill="both",expand=True)
        self.footer=tk.Label(self.right,text="",bg=BG,fg=MUTED,font=("Segoe UI",9),anchor="w");self.footer.pack(fill="x",pady=(6,0))
        self.refresh();self.start_grid();root.after(70,self.tick);root.protocol("WM_DELETE_WINDOW",self.close);root.bind("<Escape>",lambda _:self.escape());root.bind("<F11>",lambda _:self.toggle())
        if not smoke:root.after(900,lambda:self.check_updates(False))
    def selection_changed(self):
        state="normal" if self.selected() is not None else "disabled"
        for b in self.action_buttons:b.configure(state=state)
    def edit_selected(self):
        i=self.selected()
        if i is not None:self.edit(i)
    def refresh(self):
        self.filtered=[];self.listbox.delete(0,"end");q=self.search.get().strip().casefold()
        for i,d in enumerate(self.devices):
            if q and q not in (d["name"]+" "+d.get("group","")).casefold():continue
            self.filtered.append(i);self.listbox.insert("end","  "+d["name"]+("  /  "+d["group"] if d.get("group") else ""))
        self.library_count.config(text=f"{len(self.devices)} saved cameras / {len(self.filtered)} shown")
        if self.filtered:self.empty_library.place_forget()
        else:self.empty_library.configure(text="No matching cameras" if q else "No devices yet\nAdd your first camera");self.empty_library.place(relx=.5,rely=.5,anchor="center")
        self.selection_changed()
    def selected(self):
        sel=self.listbox.curselection();return self.filtered[sel[0]] if sel else None
    def persist(self,old):
        try: save(self.devices);return True
        except Exception: self.devices=old;messagebox.showerror("Save failed","Secure storage unavailable.");return False
    def edit(self,index=None):
        if not self.storage_ok: return
        old=self.devices[index] if index is not None else {}
        win=tk.Toplevel(self.root);win.title("Camera connection");win.configure(bg=PANEL);win.transient(self.root);win.grab_set();win.geometry("550x410");win.minsize(480,390)
        fields={}
        for label,key in [("Camera name","name"),("Group (optional)","group"),("RTSP URL (may include camera login)","url"),("Substream RTSP URL (optional)","sub")]:
            tk.Label(win,text=label,bg=PANEL,fg=GOLD).pack(anchor="w",padx=16,pady=(9,0))
            f=tk.Entry(win,bg=BG,fg=WHITE,insertbackground=WHITE,show="*" if key in ("url","sub") else "");f.pack(fill="x",ipady=5,padx=16,pady=4);f.insert(0,old.get(key,""));fields[key]=f
        def commit():
            d={**old,**{k:v.get().strip() for k,v in fields.items()}}
            if not d["name"] or not valid_rtsp(d["url"]) or (d["sub"] and not valid_rtsp(d["sub"])): messagebox.showerror("Invalid camera","Enter a name and valid RTSP URL(s).",parent=win);return
            previous=self.devices.copy()
            if index is None: self.devices.append(d)
            else:self.devices[index]=d
            if self.persist(previous):win.destroy();self.refresh();self.start_grid()
        ttk.Button(win,text="Save camera securely",command=commit).pack(pady=10)
    def remove(self):
        i=self.selected()
        if i is None or not self.storage_ok:return
        if not messagebox.askyesno("Remove camera","Remove this saved camera?"):return
        old=self.devices.copy();self.devices.pop(i)
        if self.persist(old):self.refresh();self.start_grid()
    def watch(self):
        i=self.selected()
        if i is None:return
        self.page=i;self.count=1;self.start_grid()
    def layout(self,n):self.count=n;self.start_grid()
    def shift(self,d):
        last=max(0,((len(self.devices)-1)//self.count)*self.count);self.page=max(0,min(last,self.page+d*self.count));self.start_grid()
    def toggle(self):
        self.full=not self.full;self.root.attributes("-fullscreen",self.full)
        if self.full:self.top.pack_forget();self.sidebar.pack_forget();self.heading.pack_forget();self.toolbar.pack_forget()
        else:self.top.pack(fill="x",padx=16,pady=(14,10),before=self.body);self.sidebar.pack(side="left",fill="y",padx=(0,12),before=self.right);self.heading.pack(fill="x",pady=(2,12),before=self.controls);self.toolbar.pack(fill="x",pady=(0,8),before=self.controls)
    def escape(self):
        if self.full:self.toggle()
    def stop(self):
        for w in self.workers:w.stop.set()
        self.workers=[];self.tiles=[]
        for x in self.grid.winfo_children():x.destroy()
    def replay(self):
        from tkinter import simpledialog
        url=simpledialog.askstring("Recording playback","Enter a recorder-supplied RTSP playback URL",show="*",parent=self.root)
        if not url:return
        if not valid_rtsp(url):messagebox.showerror("Invalid URL","A valid RTSP playback URL is required.");return
        self.start_grid([{"name":"Recorder playback","url":url}])
    def reconnect(self):
        self.start_grid(self.override)
    def pause_grid(self):
        self.start_grid(self.override,paused=True)
    def start_grid(self,override=None,paused=False):
        self.stop();self.override=override;items=self.devices if override is None else override
        if override is not None:self.count=1;self.page=0
        self.page=max(0,min(self.page,max(0,len(items)-1)));n=int(self.count**0.5)
        for k,b in self.layout_buttons.items():b.configure(style="Selected.TButton" if k==self.count else "TButton")
        for i in range(4):
            self.grid.grid_rowconfigure(i,weight=1 if i<n else 0,uniform="rows" if i<n else "")
            self.grid.grid_columnconfigure(i,weight=1 if i<n else 0,uniform="cols" if i<n else "")
        for k in range(self.count):
            panel=tk.Frame(self.grid,bg=PANEL,highlightthickness=1,highlightbackground=LINE)
            panel.grid(row=k//n,column=k%n,sticky="nsew",padx=4,pady=4);panel.pack_propagate(False)
            idx=self.page+k;d=items[idx] if idx<len(items) else None
            bar=tk.Frame(panel,bg=PANEL);bar.pack(fill="x")
            tk.Label(bar,text=f"CH {idx+1:02d}",bg=PANEL,fg=GOLD,font=("Segoe UI",9,"bold")).pack(side="left",padx=8,pady=6)
            status=tk.Label(bar,text="STOPPED" if paused else "CONNECTING" if d else "READY",bg=PANEL,fg=MUTED,font=("Segoe UI",9));status.pack(side="right",padx=8)
            tk.Label(bar,text=d["name"] if d else "Unassigned",fg=WHITE if d else MUTED,bg=PANEL,font=("Segoe UI",10,"bold")).pack(side="left")
            if not d or paused:
                empty=tk.Frame(panel,bg="#0f1722");empty.pack(fill="both",expand=True,padx=1,pady=(0,1))
                center=tk.Frame(empty,bg="#0f1722");center.place(relx=.5,rely=.5,anchor="center")
                tk.Label(center,text="▣",fg="#53657a",bg="#0f1722",font=("Segoe UI Symbol",24)).pack()
                tk.Label(center,text="Monitoring paused" if paused and d else "No camera assigned",fg=MUTED,bg="#0f1722",font=("Segoe UI",10)).pack(pady=4)
                if self.count<=4 and not d:ttk.Button(center,text="+ Add camera",command=self.edit).pack(pady=6)
                if self.count<=4 and paused and d:ttk.Button(center,text="Resume",command=self.reconnect).pack(pady=6)
                continue
            image=tk.Label(panel,bg="#080c11",text="Connecting to camera…",fg=MUTED,compound="center");image.pack(fill="both",expand=True)
            w=Stream((d.get("sub") or d["url"]) if self.count>1 else d["url"]);self.workers.append(w);self.tiles.append((w,image,status))
            image.bind("<Button-3>",lambda _,w=w:self.snapshot(w))
            if override is None:image.bind("<Double-Button-1>",lambda _,idx=idx:self.focus_camera(idx))
        self.range.config(text=f"{len(items)} cameras / {self.count} CH")
        self.footer.config(text="F11 Full screen   •   Double-click camera to enlarge   •   Right-click live view for snapshot   •   V"+VERSION)
    def focus_camera(self,idx):
        self.count=1;self.page=idx;self.start_grid()
    def snapshot(self,w):
        frame=w.latest
        if frame is None:messagebox.showinfo("Snapshot","No frame available.");return
        path=filedialog.asksaveasfilename(defaultextension=".png",filetypes=[("PNG image","*.png")],initialfile="JAPZ_"+time.strftime("%Y%m%d_%H%M%S")+".png")
        if path:
            try:Image.fromarray(frame).save(path)
            except Exception:messagebox.showerror("Snapshot","Unable to save image.")
    def check_updates(self,manual=False):
        if self.checking:return
        self.checking=True
        def worker():
            try:self.update_queue.put((manual,check_release()))
            except Exception:self.update_queue.put((manual,("error","","")))
        threading.Thread(target=worker,daemon=True).start()
    def update_result(self,manual,result):
        status,tag,url=result
        self.checking=False
        if status=="downloaded":
            messagebox.showinfo("Download complete","Verified release checksum. Close the old application and open the new EXE:\n"+url+"\nWindows executable is not code-signed. Only run files you trust.");return
        if status=="download_error":
            messagebox.showerror("Download failed","Unable to download or verify the release checksum. Try again.");return
        if status=="update":
            dialog=tk.Toplevel(self.root);dialog.title("JAPZ update available");dialog.configure(bg=PANEL);dialog.transient(self.root);dialog.grab_set();dialog.geometry("450x220")
            tk.Label(dialog,text="New version available",font=("Segoe UI",18,"bold"),bg=PANEL,fg=GOLD).pack(pady=(16,8))
            tk.Label(dialog,text="Installed: "+VERSION+"    Available: "+tag+"\nDownload and verify the new EXE here, then replace it.\nYour saved cameras remain in your Windows profile.",bg=PANEL,fg=WHITE,justify="center").pack(pady=8)
            row=tk.Frame(dialog,bg=PANEL);row.pack(pady=8)
            def update():
                dialog.destroy()
                destination=filedialog.asksaveasfilename(title="Save JAPZ update",defaultextension=".exe",initialfile="JAPZ-Vision-Pro-"+tag+".exe",filetypes=[("Windows executable","*.exe")])
                if not destination:return
                if self.checking:return
                self.checking=True
                self.footer.config(text="Downloading update and verifying release checksum…")
                def worker():
                    try:self.update_queue.put((True,("downloaded",tag,download_update(tag,url,destination))))
                    except Exception:self.update_queue.put((True,("download_error",tag,"")))
                threading.Thread(target=worker,daemon=True).start()
            ttk.Button(row,text="Update now",command=update).pack(side="left",padx=6)
            ttk.Button(row,text="Later",command=dialog.destroy).pack(side="left",padx=6)
        elif manual:messagebox.showinfo("JAPZ updates",{"current":"You are using the latest version ("+VERSION+").","missing":"New version exists but Windows download is unavailable.","error":"Unable to check stable releases. Check internet or try again later."}.get(status,"No update available."))
    def tick(self):
        self.clock.config(text=time.strftime("%d %b %Y  |  %H:%M:%S"))
        live=sum(w.status=="Live" for w in self.workers);self.stats.config(text=f"{live} LIVE  /  {len(self.devices)} SAVED")
        try:
            manual,result=self.update_queue.get_nowait();self.update_result(manual,result)
        except queue.Empty:pass
        for w,label,status in self.tiles:
            status.config(text=w.status.upper(),fg=LIVE if w.status=="Live" else MUTED)
            if w.status!="Live":label.configure(text=w.status,image="");label.image=None
            try:
                frame=w.frames.get_nowait();img=Image.fromarray(frame);img.thumbnail((max(1,label.winfo_width()),max(1,label.winfo_height())));photo=ImageTk.PhotoImage(img);label.configure(image=photo,text="");label.image=photo
            except queue.Empty:pass
        self.root.after(70,self.tick)
    def close(self):self.stop();self.root.destroy()
if __name__=="__main__":
    import sys
    root=tk.Tk();app=App(root,smoke="--smoke-test" in sys.argv)
    if "--smoke-test" in sys.argv:
        root.update_idletasks()
        for n in (1,4,9,16):
            app.layout(n);root.update_idletasks();assert len(app.grid.winfo_children())==n
        app.search.set("no-match");root.update_idletasks();assert not app.filtered
        app.search.set("");app.pause_grid();assert len(app.grid.winfo_children())==16
        app.toggle();root.update_idletasks();assert app.full
        app.toggle();root.update_idletasks();assert not app.full
        assert version_tuple("windows-v10.0")==version_tuple(VERSION)
        app.close()
    else:root.mainloop()
