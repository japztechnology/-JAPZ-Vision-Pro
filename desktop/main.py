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

BG="#101114"; PANEL="#202227"; GOLD="#e8c36a"; WHITE="#f5f5f5"; MUTED="#a5aab4"
ROOT=Path(os.environ.get("LOCALAPPDATA",str(Path.home())))/"JAPZ Vision Pro"
STORE=ROOT/"devices.dpapi"
VERSION="9.0"
REPO="japztechnology/-JAPZ-Vision-Pro"
UPDATE_ASSET="JAPZ-Vision-Pro-Windows.exe"
def version_tuple(tag):
    if not re.fullmatch(r"v?[0-9]{1,6}(\.[0-9]{1,6}){0,2}",tag):return None
    parts=[int(x) for x in tag.lstrip("v").split(".")]
    return tuple(parts+[0]*(3-len(parts)))
def check_release():
    req=urllib.request.Request("https://api.github.com/repos/"+REPO+"/releases/latest",headers={"User-Agent":"JAPZ-Vision-Pro","Accept":"application/vnd.github+json"})
    with urllib.request.urlopen(req,timeout=8) as response:
        if response.geturl()!="https://api.github.com/repos/"+REPO+"/releases/latest":raise ValueError("Unexpected URL")
        raw=response.read(1048577)
    if len(raw)>1048576:raise ValueError("Response too large")
    data=json.loads(raw);tag=data["tag_name"];v=version_tuple(tag)
    if v is None or data.get("draft") or data.get("prerelease"):raise ValueError("Not a stable release")
    if v<=version_tuple(VERSION):return ("current",tag,"")
    expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
    if any(a.get("name")==UPDATE_ASSET and a.get("browser_download_url")==expected for a in data.get("assets",[])):return ("update",tag,expected)
    return ("missing",tag,"")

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
    def __init__(self,root):
        self.root=root; root.title("JAPZ Vision Pro • Windows "+VERSION); root.geometry("1240x780"); root.minsize(850,520); root.configure(bg=BG)
        self.devices=[]; self.storage_ok=True
        try: self.devices=load()
        except Exception: self.storage_ok=False; messagebox.showerror("Secure storage","Could not read encrypted devices. No data will be overwritten.")
        self.workers=[]; self.tiles=[]; self.page=0; self.count=4; self.full=False; self.update_queue=queue.Queue(); self.checking=False
        style=ttk.Style(); style.theme_use("clam"); style.configure("TButton",padding=7,background=PANEL,foreground=GOLD)
        style.map("TButton",background=[("active","#39352a")],foreground=[("active",WHITE)])
        top=tk.Frame(root,bg=BG); top.pack(fill="x",padx=18,pady=10)
        tk.Label(top,text="JAPZ  /  VISION PRO",fg=GOLD,bg=BG,font=("Segoe UI",22,"bold")).pack(side="left")
        tk.Label(top,text="WINDOWS  •  RTSP SECURITY CENTER  •  V9.0",fg=MUTED,bg=BG,font=("Segoe UI",11)).pack(side="right")
        self.body=tk.Frame(root,bg=BG); self.body.pack(fill="both",expand=True,padx=12,pady=(0,12))
        self.sidebar=tk.Frame(self.body,bg=PANEL,width=245); self.sidebar.pack(side="left",fill="y",padx=(0,10)); self.sidebar.pack_propagate(False)
        tk.Label(self.sidebar,text="DEVICE LIBRARY",fg=GOLD,bg=PANEL,font=("Segoe UI",12,"bold")).pack(anchor="w",padx=12,pady=(15,6))
        self.search=tk.StringVar(); self.search.trace_add("write",lambda *_: self.refresh()); e=tk.Entry(self.sidebar,textvariable=self.search,bg=BG,fg=WHITE,insertbackground=WHITE);e.pack(fill="x",padx=12,pady=4)
        self.listbox=tk.Listbox(self.sidebar,bg=BG,fg=WHITE,selectbackground="#615130",selectforeground=WHITE,highlightthickness=0);self.listbox.pack(fill="both",expand=True,padx=10,pady=5);self.listbox.bind("<Double-Button-1>",lambda _:self.watch())
        for label,fn in [("Add camera",lambda:self.edit()),("Edit selected",lambda:self.edit(self.selected())),("Watch selected",self.watch),("Remove selected",self.remove),("Open playback RTSP URL",self.replay)]:
            ttk.Button(self.sidebar,text=label,command=fn).pack(fill="x",padx=10,pady=3)
        self.right=tk.Frame(self.body,bg=BG); self.right.pack(side="left",fill="both",expand=True)
        bar=tk.Frame(self.right,bg=BG);bar.pack(fill="x",pady=(0,8))
        for n in [1,4,9,16]: ttk.Button(bar,text=str(n)+" CH",command=lambda n=n:self.layout(n)).pack(side="left",padx=3)
        for label,fn in [("Previous",lambda:self.shift(-1)),("Next",lambda:self.shift(1)),("Reconnect",self.start_grid),("Stop",self.stop),("Full screen",self.toggle),("Updates",lambda:self.check_updates(True))]:
            ttk.Button(bar,text=label,command=fn).pack(side="left",padx=3)
        self.grid=tk.Frame(self.right,bg=BG);self.grid.pack(fill="both",expand=True)
        self.footer=tk.Label(self.right,text="Local network / trusted VPN • Video only • V5.0",bg=BG,fg=MUTED);self.footer.pack(fill="x",pady=6)
        self.refresh();self.start_grid();root.after(70,self.tick);root.protocol("WM_DELETE_WINDOW",self.close);root.bind("<Escape>",lambda _:self.escape());root.after(900,lambda:self.check_updates(False))
    def refresh(self):
        self.filtered=[];self.listbox.delete(0,"end");q=self.search.get().strip().casefold()
        for i,d in enumerate(self.devices):
            if q and q not in (d["name"]+" "+d.get("group","")).casefold():continue
            self.filtered.append(i);self.listbox.insert("end",d["name"]+("  •  "+d["group"] if d.get("group") else ""))
    def selected(self):
        sel=self.listbox.curselection();return self.filtered[sel[0]] if sel else None
    def persist(self,old):
        try: save(self.devices);return True
        except Exception: self.devices=old;messagebox.showerror("Save failed","Secure storage unavailable.");return False
    def edit(self,index=None):
        if not self.storage_ok: return
        old=self.devices[index] if index is not None else {}
        win=tk.Toplevel(self.root);win.title("Camera connection");win.configure(bg=PANEL);win.transient(self.root);win.grab_set();win.geometry("510x310")
        fields={}
        for label,key in [("Camera name","name"),("Group (optional)","group"),("RTSP URL (may include camera login)","url"),("Substream RTSP URL (optional)","sub")]:
            tk.Label(win,text=label,bg=PANEL,fg=GOLD).pack(anchor="w",padx=16,pady=(9,0))
            f=tk.Entry(win,bg=BG,fg=WHITE,insertbackground=WHITE,show="*" if key in ("url","sub") else "");f.pack(fill="x",padx=16,pady=3);f.insert(0,old.get(key,""));fields[key]=f
        def commit():
            d={k:v.get().strip() for k,v in fields.items()}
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
        self.page=max(0,min(max(0,len(self.devices)-1),self.page+d*self.count));self.start_grid()
    def toggle(self):
        self.full=not self.full;self.root.attributes("-fullscreen",self.full)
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
    def start_grid(self,override=None):
        self.stop(); items=self.devices if override is None else override
        if override is not None: self.count=1;self.page=0
        self.page=max(0,min(self.page,max(0,len(items)-1))); n=int(self.count**0.5)
        for i in range(4): self.grid.grid_rowconfigure(i,weight=1 if i<n else 0);self.grid.grid_columnconfigure(i,weight=1 if i<n else 0)
        for k in range(self.count):
            panel=tk.Frame(self.grid,bg=PANEL,highlightthickness=1,highlightbackground="#4b4435");panel.grid(row=k//n,column=k%n,sticky="nsew",padx=3,pady=3);panel.grid_propagate(False)
            idx=self.page+k
            if idx>=len(items):tk.Label(panel,text="No channel",fg=MUTED,bg=PANEL).pack(expand=True);continue
            d=items[idx];tk.Label(panel,text=d["name"],fg=GOLD,bg=PANEL,font=("Segoe UI",11,"bold")).pack(anchor="w",padx=5,pady=3)
            image=tk.Label(panel,bg="#090a0b");image.pack(fill="both",expand=True);status=tk.Label(panel,text="Connecting",bg=PANEL,fg=MUTED);status.pack(side="bottom",anchor="w")
            w=Stream(d.get("sub") or d["url"] if self.count>1 else d["url"]);self.workers.append(w);self.tiles.append((w,image,status))
            image.bind("<Button-3>",lambda _,w=w:self.snapshot(w))
        self.footer.config(text="Right-click a live image to save a snapshot  •  Video only  •  Use authorized cameras  •  V"+VERSION)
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
        try:
            manual,result=self.update_queue.get_nowait();self.update_result(manual,result)
        except queue.Empty:pass
        for w,label,status in self.tiles:
            status.config(text=w.status,fg="#78d7a6" if w.status=="Live" else MUTED)
            try:
                frame=w.frames.get_nowait();img=Image.fromarray(frame);img.thumbnail((max(1,label.winfo_width()),max(1,label.winfo_height())));photo=ImageTk.PhotoImage(img);label.configure(image=photo);label.image=photo
            except queue.Empty:pass
        self.root.after(70,self.tick)
    def close(self):self.stop();self.root.destroy()
if __name__=="__main__":
    root=tk.Tk();App(root);root.mainloop()
