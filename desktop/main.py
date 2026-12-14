"""JAPZ Vision Pro Windows preview: authorized RTSP streams, local DPAPI storage."""
import os
os.environ.setdefault("OPENCV_FFMPEG_CAPTURE_OPTIONS", "rtsp_transport;tcp")
os.environ.setdefault("OPENCV_LOG_LEVEL", "SILENT")
os.environ.setdefault("OPENCV_FFMPEG_LOGLEVEL", "-8")
import json, threading, time, queue, uuid, re, urllib.request, webbrowser, hashlib, sys, subprocess, shutil, ctypes, http.client
from collections import deque
from pathlib import Path
from urllib.parse import urlsplit
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, build_opener
import tkinter as tk
from tkinter import ttk, messagebox, filedialog
import cv2
from PIL import Image, ImageTk, ImageDraw, ImageFilter, ImageOps
import win32crypt
import onvif_local
import hik_sdk

BG="#090909"; PANEL="#171719"; GOLD="#eac260"; WHITE="#f5f3ee"; MUTED="#b2b0ab"; LINE="#51452e"; LIVE="#72d7a5"
ROOT=Path(os.environ.get("LOCALAPPDATA",str(Path.home())))/"JAPZ Vision Pro"
STORE=ROOT/"devices.dpapi"
VERSION="10.25"
REPO="japztechnology/-JAPZ-Vision-Pro"
UPDATE_ASSET="JAPZ-Vision-Pro-Windows.exe"
LAYOUTS=(1,4,9,16,25,36,64)
def brand_label(parent,size,background):
    image=Image.open(Path(__file__).resolve().parent/"japz_brand.webp").convert("RGBA")
    image=ImageOps.contain(image,(size,size),Image.Resampling.LANCZOS)
    photo=ImageTk.PhotoImage(image,master=parent)
    label=tk.Label(parent,image=photo,bg=background,borderwidth=0);label.image=photo
    return label
class LoginHero(tk.Canvas):
    """Exact approved reference artwork, cropped to exclude the mock login controls."""
    def __init__(self,parent):
        super().__init__(parent,bg="#090909",highlightthickness=0,width=480,height=480)
        self.source=Image.open(Path(__file__).resolve().parent/"japz_approved_hero.webp").convert("RGB")
        self.pending=None;self.animation_id=None;self.phase=0;self.bind("<Configure>",self.resize);self.bind("<Map>",self.resize)
        self.animate_enabled=True
        try:
            enabled=ctypes.c_int();self.animate_enabled=bool(ctypes.windll.user32.SystemParametersInfoW(0x1042,0,ctypes.byref(enabled),0) and enabled.value)
        except Exception:pass
    def resize(self,event):
        if self.pending is not None:self.after_cancel(self.pending)
        self.pending=self.after(75,self.paint)
    def paint(self):
        self.pending=None
        width=self.winfo_width();height=self.winfo_height()
        if width<20 or height<20:return
        self.delete("all")
        # Preserve the approved composition at any aspect ratio. No stretched logo.
        art=ImageOps.pad(self.source,(width,height),method=Image.Resampling.LANCZOS,color="#090909",centering=(.5,.5))
        self.photo=ImageTk.PhotoImage(art,master=self)
        self.create_image(0,0,anchor="nw",image=self.photo)
        if self.animate_enabled and self.animation_id is None:self.animation_id=self.after(100,self.animate)
    def animate(self):
        self.animation_id=None
        if not self.winfo_ismapped():return
        import math
        self.phase+=.13;self.delete("accent");w=self.winfo_width();h=self.winfo_height();v=int(120+65*(1+math.sin(self.phase)))
        self.create_line(w*.28,h*.985,w*.92,h*.985,fill="#%02x%02x26"%(v,int(v*.68)),width=2,tags="accent")
        self.animation_id=self.after(100,self.animate)
    def destroy(self):
        if self.animation_id is not None:
            try:self.after_cancel(self.animation_id)
            except tk.TclError:pass
        if self.pending is not None:
            try:self.after_cancel(self.pending)
            except tk.TclError:pass
        super().destroy()

def login_button_image(master,colors):
    from PIL import ImageColor
    width,height=160,36
    img=Image.new("RGBA",(width,height));draw=ImageDraw.Draw(img)
    stops=[(0,colors[0]),(.2,colors[1]),(.65,colors[2]),(.97,colors[3]),(1,colors[3])]
    for y in range(height):
        t=y/(height-1)
        for k in range(len(stops)-1):
            lo,c1=stops[k];hi,c2=stops[k+1]
            if lo<=t<=hi:
                p=(t-lo)/(hi-lo);a=ImageColor.getrgb(c1);b=ImageColor.getrgb(c2)
                draw.line((0,y,width,y),fill=tuple(round(x+(z-x)*p) for x,z in zip(a,b))+(255,))
                break
    mask=Image.new("L",img.size);ImageDraw.Draw(mask).rounded_rectangle((0,0,width-1,height-1),radius=9,fill=255)
    img.putalpha(mask);ImageDraw.Draw(img).rounded_rectangle((0,0,width-1,height-1),radius=9,outline=colors[0],width=1)
    return ImageTk.PhotoImage(img,master=master)

def auth_skin(width,height,radius,fill,border):
    im=Image.new("RGBA",(width*3,height*3));d=ImageDraw.Draw(im)
    d.rounded_rectangle((1,1,width*3-2,height*3-2),radius=radius*3,fill=fill,outline=border,width=4)
    return im.resize((width,height),Image.Resampling.LANCZOS)

def auth_eye(master,hidden=True):
    im=Image.new("RGBA",(72,72));d=ImageDraw.Draw(im)
    d.arc((8,17,64,55),180,360,fill="#e9e9ea",width=5)
    d.arc((8,17,64,55),0,180,fill="#e9e9ea",width=5)
    d.ellipse((27,27,45,45),outline="#e9e9ea",width=4)
    if not hidden:d.line((13,13,59,59),fill="#f3ca65",width=5)
    return ImageTk.PhotoImage(im.resize((24,24),Image.Resampling.LANCZOS),master=master)

def read_remembered_email():
    p=ROOT/"login-email.dpapi"
    try:
        email=win32crypt.CryptUnprotectData(p.read_bytes(),None,None,None,0)[1].decode("utf-8")
        return email if len(email)<=254 and re.fullmatch(r"[^\s@]+@[^\s@]+\.[^\s@]+",email) else ""
    except Exception:return ""

def remember_email(email,enabled):
    p=ROOT/"login-email.dpapi"
    try:
        if not enabled:
            p.unlink(missing_ok=True);return
        p.parent.mkdir(parents=True,exist_ok=True)
        tmp=p.with_name(p.name+"."+uuid.uuid4().hex+".tmp")
        try:
            tmp.write_bytes(win32crypt.CryptProtectData(email.encode("utf-8"),"JAPZ remembered email",None,None,None,0))
            os.replace(tmp,p)
        finally:tmp.unlink(missing_ok=True)
    except OSError:pass
    except Exception:pass

def saved_password(email,path=None):
    """Read only this Windows user's DPAPI-protected credential for the matching email."""
    p=path if path is not None else ROOT/"login-password.dpapi"
    try:
        if not email or p.stat().st_size>16384:return ""
        raw=win32crypt.CryptUnprotectData(p.read_bytes(),None,None,None,1)[1]
        data=json.loads(raw.decode("utf-8"))
        pw=data.get("password")
        if data.get("email","").casefold()==email.casefold() and isinstance(pw,str) and 0<len(pw)<=1024:return pw
    except Exception:pass
    return ""

def store_password(email,password,enabled,path=None):
    """Explicit opt-in only; never persist plaintext, never use machine-wide DPAPI."""
    p=path if path is not None else ROOT/"login-password.dpapi"
    tmp=None
    try:
        if not enabled:
            p.unlink(missing_ok=True);return True
        if not email or not password or len(password)>1024:return False
        p.parent.mkdir(parents=True,exist_ok=True)
        tmp=p.with_name(p.name+"."+uuid.uuid4().hex+".tmp")
        data=json.dumps({"email":email,"password":password},ensure_ascii=False).encode("utf-8")
        encrypted=win32crypt.CryptProtectData(data,"JAPZ saved customer login",None,None,None,1)
        tmp.write_bytes(encrypted);os.replace(tmp,p);return True
    except Exception:return False
    finally:
        if tmp is not None:
            try:tmp.unlink(missing_ok=True)
            except OSError:pass

def keep_awake(enabled):
    try:return bool(ctypes.windll.kernel32.SetThreadExecutionState(0x80000003 if enabled else 0x80000000))
    except Exception:return False
def view_defaults():return {"count":4,"page":0,"quality":"auto","rotate":0,"awake":False}
def read_view(path):
    result=view_defaults()
    try:
        data=json.loads(path.read_text(encoding="utf-8"))
        if data.get("count") in LAYOUTS:result["count"]=data["count"]
        if type(data.get("page")) is int:result["page"]=max(0,data["page"])
        if data.get("quality") in ("auto","main","sub"):result["quality"]=data["quality"]
        if data.get("rotate") in (0,10,30,60):result["rotate"]=data["rotate"]
        result["awake"]=data.get("awake") is True
    except Exception:pass
    return result
def write_view(path,data):
    path.parent.mkdir(parents=True,exist_ok=True);tmp=path.with_name(path.name+"."+uuid.uuid4().hex+".tmp")
    try:tmp.write_text(json.dumps(data),encoding="utf-8");os.replace(tmp,path)
    finally:
        if tmp.exists():tmp.unlink()
def version_tuple(tag):
    if not re.fullmatch(r"(?:windows-)?v?[0-9]{1,6}(\.[0-9]{1,6}){0,2}",tag):return None
    parts=[int(x) for x in tag.removeprefix("windows-").lstrip("v").split(".")]
    return tuple(parts+[0]*(3-len(parts)))
def update_log(message):
    try:
        ROOT.mkdir(parents=True,exist_ok=True)
        log=ROOT/"update.log"
        if log.exists() and log.stat().st_size>524288:log.unlink()
        with log.open("a",encoding="utf-8") as f:f.write(time.strftime("%Y-%m-%d %H:%M:%S")+" V"+VERSION+" "+str(message)[:500]+"\n")
    except OSError:pass
UPDATE_MANIFEST="https://raw.githubusercontent.com/"+REPO+"/windows-update-channel/windows-update.json"
RELEASE_API="https://api.github.com/repos/"+REPO+"/releases?per_page=100"
def metadata(url,limit):
    headers={"User-Agent":"JAPZ-Vision-Pro-Windows/"+VERSION,"Accept":"application/json","Cache-Control":"no-cache"}
    try:
        req=urllib.request.Request(url,headers=headers)
        with urllib.request.urlopen(req,timeout=12) as response:
            final=urlsplit(response.geturl());expected=urlsplit(url)
            if final.scheme!="https" or final.hostname!=expected.hostname or final.path!=expected.path:raise ValueError("Unexpected metadata URL")
            raw=response.read(limit+1)
    except Exception as first:
        update_log("Python HTTPS failed: "+type(first).__name__+" "+str(first))
        # Windows native HTTPS fallback; never disable TLS verification.
        import pythoncom
        import win32com.client
        pythoncom.CoInitialize()
        try:
            client=win32com.client.Dispatch("WinHttp.WinHttpRequest.5.1")
            client.SetTimeouts(10000,10000,10000,15000)
            client.Open("GET",url,False)
            for key,value in headers.items():client.SetRequestHeader(key,value)
            client.Send()
            if client.Status!=200:raise OSError("Windows HTTP "+str(client.Status))
            raw=bytes(client.ResponseBody)
        finally:pythoncom.CoUninitialize()
    if not raw or len(raw)>limit:raise ValueError("Invalid metadata length")
    return json.loads(raw)
def manifest_candidate(data):
    if not isinstance(data,dict):raise ValueError("Invalid Windows update manifest")
    tag=data.get("tag","");digest=data.get("sha256","")
    v=version_tuple(tag) if isinstance(tag,str) else None
    if v is None or not tag.startswith("windows-v") or data.get("asset")!=UPDATE_ASSET or not isinstance(digest,str) or not re.fullmatch(r"[0-9a-f]{64}",digest):raise ValueError("Invalid Windows release entry")
    return v,tag,"https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
def check_release():
    candidates=[]
    try:
        candidates.append(manifest_candidate(metadata(UPDATE_MANIFEST,65536)))
        update_log("Dedicated Windows update feed available")
    except Exception as e:update_log("Windows feed unavailable: "+type(e).__name__+" "+str(e))
    if not candidates or candidates[0][0]<=version_tuple(VERSION):
        try:
            for data in metadata(RELEASE_API,4194304):
                tag=data["tag_name"];v=version_tuple(tag)
                if v is None or data.get("draft") or data.get("prerelease"):continue
                expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
                if any(a.get("name")==UPDATE_ASSET and a.get("browser_download_url")==expected for a in data.get("assets",[])):candidates.append((v,tag,expected))
        except Exception as e:
            update_log("Release API failed: "+type(e).__name__+" "+str(e))
            if not candidates:raise
    if not candidates:raise ValueError("No published Windows release found")
    v,tag,url=max(candidates);update_log("Latest Windows release: "+tag)
    return ("update",tag,url) if v>version_tuple(VERSION) else ("current",tag,"")
def valid_download_host(url):
    final=urlsplit(url)
    return final.scheme=="https" and final.hostname in ("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com") and final.username is None and final.password is None
def read_update_asset(url,limit,output=None,native=False):
    if not valid_download_host(url):raise ValueError("Invalid download URL")
    req=urllib.request.Request(url,headers={"User-Agent":"JAPZ-Vision-Pro-Windows/"+VERSION,"Accept-Encoding":"identity"})
    digest=hashlib.sha256()
    try:
        if native:raise OSError("Retry with native Windows download")
        with urllib.request.urlopen(req,timeout=45) as response:
            if not valid_download_host(response.geturl()):raise ValueError("Unexpected download host")
            total=0;chunks=[]
            while True:
                chunk=response.read(65536)
                if not chunk:break
                total+=len(chunk)
                if total>limit:raise ValueError("Download too large")
                digest.update(chunk)
                if output is None:chunks.append(chunk)
                else:output.write(chunk)
            if not total:raise ValueError("Empty download")
        return b"".join(chunks) if output is None else digest.hexdigest()
    except (OSError,ValueError,http.client.HTTPException) as e:
        update_log("Python asset download failed: "+type(e).__name__+"; trying Windows curl")
        if output is not None:output.seek(0);output.truncate()
        import tempfile
        curl=Path(os.environ.get("SystemRoot",r"C:\Windows"))/"System32"/"curl.exe"
        if not curl.is_file():raise OSError("Windows curl unavailable; Python download failed") from e
        with tempfile.TemporaryDirectory() as directory:
            target=Path(directory)/"asset"
            args=[str(curl),"--disable","--silent","--show-error","--fail","--location","--max-redirs","5","--proto","=https","--proto-redir","=https","--connect-timeout","20","--max-time","600","--max-filesize",str(limit),"--retry","2","--output",str(target),"--write-out","%{url_effective}",url]
            r=subprocess.run(args,capture_output=True,timeout=650,creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))
            if r.returncode!=0:raise OSError("Windows curl failed, exit "+str(r.returncode))
            if not valid_download_host(r.stdout.decode("utf-8").strip()):raise ValueError("Unexpected download host")
            if not target.exists() or not 0<target.stat().st_size<=limit:raise ValueError("Invalid download size")
            if output is None:return target.read_bytes()
            actual=file_digest(target)
            with target.open("rb") as f:shutil.copyfileobj(f,output)
            return actual
def checksum_from_text(sums):
    for line in sums.lstrip("\ufeff").splitlines():
        parts=line.split()
        if len(parts)==2 and parts[1].lstrip("*")==UPDATE_ASSET and re.fullmatch(r"[0-9a-fA-F]{64}",parts[0]):return parts[0].lower()
    raise ValueError("Checksum missing")
def expected_checksum(tag,url):
    expected=None
    try:
        data=metadata(UPDATE_MANIFEST,65536)
        _,manifest_tag,_=manifest_candidate(data)
        if manifest_tag==tag:expected=data["sha256"]
    except Exception:update_log("Matching feed checksum unavailable")
    try:published=checksum_from_text(read_update_asset(url.rsplit("/",1)[0]+"/SHA256SUMS.txt",65536).decode("utf-8-sig"))
    except Exception:
        if expected is None:raise
        update_log("Using matching published feed checksum");return expected
    if expected is not None and expected!=published:raise ValueError("Published checksums disagree")
    return published
def download_update(tag,url,destination):
    expected_url="https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
    if url!=expected_url or version_tuple(tag) is None or not tag.startswith("windows-v"):raise ValueError("Invalid release URL")
    expected=expected_checksum(tag,expected_url)
    target=Path(destination);temp=target.with_name(target.name+"."+uuid.uuid4().hex+".part")
    try:
        with temp.open("xb") as f:actual=read_update_asset(url,250*1024*1024,f)
        if actual!=expected or file_digest(temp)!=expected:
            update_log("Downloaded file did not match published SHA-256; retrying via Windows curl")
            with temp.open("wb") as f:actual=read_update_asset(url,250*1024*1024,f,native=True)
            if actual!=expected or file_digest(temp)!=expected:raise ValueError("Checksum mismatch after retry; update not installed")
        os.replace(temp,target)
        return str(target)
    finally:
        if temp.exists():temp.unlink()
def file_digest(path):
    h=hashlib.sha256()
    with Path(path).open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024),b""):h.update(chunk)
    return h.hexdigest()
def update_environment():
    env=os.environ.copy();env["PYINSTALLER_RESET_ENVIRONMENT"]="1";return env
def launch_executable(args,cwd):
    # PyInstaller alters the DLL search path of the process; reset it for a new independent executable.
    if os.name=="nt":ctypes.windll.kernel32.SetDllDirectoryW(None)
    try:return subprocess.Popen(args,cwd=str(cwd),env=update_environment(),close_fds=True)
    finally:
        if os.name=="nt" and getattr(sys,"frozen",False):ctypes.windll.kernel32.SetDllDirectoryW(str(sys._MEIPASS))
def installed_exe():
    return ROOT/"Application"/UPDATE_ASSET
def create_shortcut(target,folder=None):
    import win32com.client
    shell=win32com.client.Dispatch("WScript.Shell")
    folder=Path(folder) if folder is not None else Path(shell.SpecialFolders("Desktop"))
    if not folder.is_dir():raise OSError("Desktop folder unavailable")
    target=Path(target).resolve()
    link=folder/"JAPZ Vision Pro.lnk"
    if link.exists():
        previous=shell.CreateShortcut(str(link))
        if os.path.normcase(previous.TargetPath)!=os.path.normcase(str(target)):
            link=folder/"JAPZ Vision Pro (Windows).lnk"
            if link.exists() and os.path.normcase(shell.CreateShortcut(str(link)).TargetPath)!=os.path.normcase(str(target)):
                raise FileExistsError("Existing shortcut belongs to another application")
    shortcut=shell.CreateShortcut(str(link))
    shortcut.TargetPath=str(target);shortcut.WorkingDirectory=str(target.parent)
    shortcut.IconLocation=str(target)+",0";shortcut.Description="JAPZ Vision Pro | Professional video monitoring"
    shortcut.Save()
    return link
def install_desktop_app():
    if not getattr(sys,"frozen",False):raise RuntimeError("Use the Windows EXE")
    source=Path(sys.executable).resolve();target=installed_exe().resolve()
    if source!=target and target.exists() and file_digest(source)!=file_digest(target):
        # A freshly downloaded EXE may be newer than the existing installed copy. Use a verified staged copy;
        # never silently overwrite an installed binary from an unverified local file.
        status,tag,url=check_release()
        expected_url="https://github.com/"+REPO+"/releases/download/"+tag+"/"+UPDATE_ASSET
        if tag and version_tuple(tag)==version_tuple(VERSION):
            sums=read_update_asset(expected_url.rsplit("/",1)[0]+"/SHA256SUMS.txt",65536).decode("ascii")
            digest=file_digest(source)
            if any(line.split()==[digest,UPDATE_ASSET] for line in sums.splitlines()):
                staged=target.parent/(".japz-update-"+uuid.uuid4().hex+".exe")
                shutil.copyfile(source,staged)
                if file_digest(staged)!=digest:staged.unlink();raise ValueError("Install copy verification failed")
                launch_executable([str(staged),"--apply-update",str(target),digest],target.parent)
                return target,None
        # Keep existing install; its own updater will check the release channel.
    if source!=target and not target.exists():
        target.parent.mkdir(parents=True,exist_ok=True)
        pending=target.with_name(".japz-install-"+uuid.uuid4().hex+".tmp")
        try:
            shutil.copyfile(source,pending)
            if file_digest(pending)!=file_digest(source):raise ValueError("Copy verification failed")
            # Never overwrite another running or previously installed executable.
            try:os.rename(pending,target)
            except FileExistsError:pass
        finally:
            if pending.exists():pending.unlink()
    link=create_shortcut(target)
    return target,link
def apply_update(target_name,expected,restart=True):
    # Only replace a portable EXE in the same folder as this verified staged updater.
    source=Path(sys.executable).resolve();target=Path(target_name).resolve()
    if not re.fullmatch(r"\.japz-update-[a-f0-9]{32}\.exe",source.name) or source.parent!=target.parent or target==source or target.suffix.lower()!=".exe" or not target.is_file() or not re.fullmatch(r"[a-f0-9]{64}",expected) or file_digest(source)!=expected:
        raise ValueError("Invalid update request")
    pending=target.with_name(".japz-replace-"+uuid.uuid4().hex+".tmp")
    try:
        shutil.copyfile(source,pending)
        if file_digest(pending)!=expected:raise ValueError("Update verification failed")
        deadline=time.monotonic()+120
        while True:
            try:os.replace(pending,target);break
            except PermissionError:
                if time.monotonic()>=deadline:raise
                time.sleep(.5)
        update_log("Verified replacement complete: "+str(target))
        if restart:launch_executable([str(target)],target.parent)
    finally:
        if pending.exists():pending.unlink()
def stage_update(tag,url):
    if not getattr(sys,"frozen",False):raise RuntimeError("Run the packaged Windows executable")
    target=Path(sys.executable).resolve()
    # When desktop setup has been selected, update the canonical installation rather than a downloaded copy.
    canonical=installed_exe().resolve()
    if canonical.is_file():target=canonical
    staged=target.parent/(".japz-update-"+uuid.uuid4().hex+".exe")
    update_log("Downloading "+tag+" to update "+str(target))
    download_update(tag,url,staged)
    update_log("Download SHA-256 verified")
    return str(staged),str(target),file_digest(staged)
class StartupUpdater:
    def __init__(self,login):
        self.login=login;self.root=login.root;self.events=queue.Queue();self.busy=False;self.deferred=set();self.closed=False
        self.poll_id=self.root.after(150,self.poll);self.start_id=self.root.after(1500,self.check);self.period_id=self.root.after(300000,self.periodic)
        update_log("Started "+str(sys.executable))
    def periodic(self):
        if self.closed:return
        self.check()
        self.period_id=self.root.after(300000,self.periodic)
    def check(self,manual=False):
        if self.closed:return
        if self.busy:
            if manual:messagebox.showinfo("JAPZ updates","An update check or download is already running.",parent=self.parent())
            return
        self.busy=True
        if manual:update_log("Manual update check requested")
        def run():
            try:self.events.put(("check",manual,check_release()))
            except Exception as e:update_log("Release check failed: "+type(e).__name__+" "+str(e));self.events.put(("check",manual,("error","","")))
        threading.Thread(target=run,daemon=True).start()
    def parent(self):
        return self.login.dashboard.root if self.login.dashboard else self.root
    def poll(self):
        if self.closed:return
        try:
            kind,manual,result=self.events.get_nowait();self.busy=False
            if kind!="check" and getattr(self,"progress",None):self.progress.destroy();self.progress=None
            if kind=="check":
                status,tag,url=result
                if status=="update" and (manual or tag not in self.deferred):self.offer(tag,url)
                elif manual:
                    if status=="error":
                        if messagebox.askyesno("JAPZ updates","Both update sources failed. Details are saved in:\n"+str(ROOT/"update.log")+"\n\nOpen official Windows release downloads?",parent=self.parent()):webbrowser.open("https://github.com/"+REPO+"/releases")
                    else:messagebox.showinfo("JAPZ updates","Installed Windows V"+VERSION+"; latest published Windows release: "+tag,parent=self.parent())
            elif kind=="ready":
                staged,target,digest=result
                try:
                    launch_executable([staged,"--apply-update",target,digest],Path(target).parent)
                    update_log("Started independent update process")
                    self.login.exit_for_update();return
                except Exception as e:update_log("Updater launch failed: "+str(e));messagebox.showerror("Update","Unable to start verified updater. See update.log in your JAPZ data folder.",parent=self.parent())
            else:
                if messagebox.askyesno("Update failed","Could not download or verify the update ("+str(result)+"). Details: "+str(ROOT/"update.log")+"\n\nOpen update diagnostics?",parent=self.parent()):
                    try:os.startfile(str(ROOT/"update.log"))
                    except OSError:pass
        except queue.Empty:pass
        if not self.closed:self.poll_id=self.root.after(150,self.poll)
    def offer(self,tag,url):
        self.deferred.add(tag)
        ok=messagebox.askyesno("JAPZ Vision Pro update",f"New Windows version: {tag.removeprefix('windows-')}\nInstalled: V{VERSION}\n\nUpdate now? The EXE will download, verify its published SHA-256 checksum, replace the current portable EXE, and restart. Camera data stays unchanged. The publisher's EXE is not code-signed.\n\nYes = Update now    No = Later",parent=self.parent())
        if not ok:return
        self.busy=True
        self.progress=tk.Toplevel(self.parent());self.progress.title("Updating JAPZ Vision Pro");self.progress.geometry("440x170");self.progress.configure(bg=PANEL);self.progress.transient(self.parent());self.progress.grab_set()
        tk.Label(self.progress,text="Downloading and verifying update…",bg=PANEL,fg=GOLD,font=("Segoe UI",13,"bold")).pack(pady=22)
        bar=ttk.Progressbar(self.progress,mode="indeterminate",length=330);bar.pack(pady=8);bar.start(15)
        self.progress.protocol("WM_DELETE_WINDOW",lambda:None)
        def worker():
            try:self.events.put(("ready",True,stage_update(tag,url)))
            except Exception as e:update_log("Download failed: "+type(e).__name__+" "+str(e));self.events.put(("failure",True,type(e).__name__))
        threading.Thread(target=worker,daemon=True).start()
    def stop(self):
        self.closed=True
        for aid in (self.poll_id,self.start_id,self.period_id):
            try:self.root.after_cancel(aid)
            except tk.TclError:pass
def load(store=STORE):
    if not store.exists(): return []
    return json.loads(win32crypt.CryptUnprotectData(store.read_bytes(),None,None,None,0)[1].decode("utf-8"))
def save(devices,store=STORE):
    store.parent.mkdir(parents=True,exist_ok=True)
    data=win32crypt.CryptProtectData(json.dumps(devices).encode("utf-8"),"JAPZ Vision Pro",None,None,None,0)
    tmp=store.with_name(store.name+"."+uuid.uuid4().hex+".tmp")
    try:tmp.write_bytes(data);os.replace(tmp,store)
    finally:
        if tmp.exists():tmp.unlink()
def valid_rtsp(url):
    try:
        u=urlsplit(url); return u.scheme=="rtsp" and bool(u.hostname) and not u.fragment and not any(c.isspace() for c in url) and (u.port is None or 1<=u.port<=65535)
    except ValueError: return False
class Stream:
    def __init__(self,url,max_size=(1280,720),delay=0):
        self.url=url;self.stop=threading.Event();self.frames=queue.Queue(maxsize=1)
        self.status="Connecting";self.latest=None;self.size=(0,0);self.fps=0.0;self.last_frame=0.0;self.max_size=max_size;self.delay=delay
        self.thread=threading.Thread(target=self.run,daemon=True);self.thread.start()
    def run(self):
        if self.stop.wait(self.delay):return
        backoff=1
        while not self.stop.is_set():
            cap=None
            try:
                self.status="Connecting"
                cap=cv2.VideoCapture(self.url,cv2.CAP_FFMPEG,[cv2.CAP_PROP_OPEN_TIMEOUT_MSEC,5000,cv2.CAP_PROP_READ_TIMEOUT_MSEC,5000])
                if not cap.isOpened():self.status="Unavailable"
                else:
                    start=time.monotonic();frames=0;last_display=0
                    while not self.stop.is_set():
                        ok,frame=cap.read()
                        if not ok:self.status="Disconnected";break
                        now=time.monotonic();self.last_frame=now;self.status="Live";backoff=1
                        h,w=frame.shape[:2];self.size=(w,h);frames+=1
                        if now-start>=2:self.fps=frames/(now-start);start=now;frames=0
                        if now-last_display<.1:continue
                        last_display=now
                        scale=min(1,self.max_size[0]/max(w,1),self.max_size[1]/max(h,1))
                        if scale<1:frame=cv2.resize(frame,(max(1,int(w*scale)),max(1,int(h*scale))),interpolation=cv2.INTER_AREA)
                        rgb=cv2.cvtColor(frame,cv2.COLOR_BGR2RGB);self.latest=rgb
                        try:self.frames.get_nowait()
                        except queue.Empty:pass
                        try:self.frames.put_nowait(rgb)
                        except queue.Full:pass
            except Exception:self.status="Stream unavailable"
            finally:
                if cap is not None:cap.release()
                self.latest=None;self.fps=0
                try:self.frames.get_nowait()
                except queue.Empty:pass
            if not self.stop.is_set():self.status="Retrying"
            self.stop.wait(backoff);backoff=min(30,backoff*2)
        self.status="Stopped"
SERVER="https://japz-vision-pro.japztechnology.workers.dev"
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None
def api(action,payload=None,token=None):
    if action not in ("login","me","logout","reset-otp-request","reset-otp-confirm","register","verify-request"):raise ValueError("Invalid action")
    url=SERVER+"/api.php?action="+action
    headers={"Content-Type":"application/json","Accept":"application/json","User-Agent":"JAPZ-Vision-Pro-Windows/"+VERSION}
    if token:headers["Authorization"]="Bearer "+token
    req=urllib.request.Request(url,data=json.dumps(payload or {}).encode("utf-8"),headers=headers,method="POST")
    with build_opener(NoRedirect()).open(req,timeout=15) as response:
        if response.geturl()!=url:raise ValueError("Unexpected server response")
        raw=response.read(262145)
    if len(raw)>262144:raise ValueError("Response too large")
    data=json.loads(raw)
    if not isinstance(data,dict):raise ValueError("Invalid response")
    return data
def active_user(user):
    return isinstance(user,dict) and user.get("role")=="customer" and user.get("enabled") in (1,True) and type(user.get("id")) is int and user["id"]>0 and isinstance(user.get("email"),str) and bool(user["email"])
class Session:
    def __init__(self,response):
        self.token=response.get("token","");self.user=response.get("user")
        if not isinstance(self.token,str) or not re.fullmatch(r"[a-f0-9]{64}",self.token) or not active_user(self.user):raise ValueError("Invalid customer session")
        self.email=self.user["email"];self.id=self.user["id"];self.name=self.user.get("name") or self.email
        scope=hashlib.sha256((SERVER+"\n"+str(self.id)+"\n"+self.email).encode()).hexdigest()
        self.store=ROOT/"accounts"/scope/"devices.dpapi"
    def check(self):
        user=api("me",token=self.token).get("user")
        if not active_user(user) or user["id"]!=self.id or user["email"]!=self.email:raise ValueError("Invalid session")
    def revoke(self):
        try:api("logout",token=self.token)
        except Exception:pass
def auth_error(error):
    if isinstance(error,HTTPError):
        if error.code in (401,403):return "Sign-in denied. Check your credentials and account status."
        if error.code==429:return "Too many requests. Please try again later."
        if error.code==503:return "Account or email service unavailable. Contact JAPZ support."
    return "Secure connection failed or request rejected. Check your details and internet."
class Login:
    def __init__(self,root,smoke=False):
        self.root=root;self.smoke=smoke;self.busy=False;self.events=queue.Queue();self.session=None;self.dashboard=None;self.mode="login";self.email="" if smoke else read_remembered_email();self.remember=bool(self.email);self.remember_secret=bool(not smoke and saved_password(self.email));self.pending_password=None;self.auth_images=None
        root.title("JAPZ Vision Pro | Account access");root.configure(bg="#0c0d0f");self.compact_geometry()
        root.protocol("WM_DELETE_WINDOW",self.close)
        self.render();self.poll_id=root.after(100,self.poll);self.updater=None if smoke else StartupUpdater(self)
        if not smoke and getattr(sys,"frozen",False) and Path(sys.executable).resolve()!=installed_exe().resolve() and not (ROOT/"desktop-setup-offered").exists():root.after(250,self.offer_desktop_setup)
    def compact_geometry(self):
        # Fit the login to the usable desktop without covering the taskbar.
        left=top=0;right=self.root.winfo_screenwidth();bottom=self.root.winfo_screenheight()
        try:
            from ctypes import wintypes
            area=wintypes.RECT()
            if ctypes.windll.user32.SystemParametersInfoW(0x0030,0,ctypes.byref(area),0):
                left,top,right,bottom=area.left,area.top,area.right,area.bottom
        except Exception:pass
        available_w=max(320,right-left);available_h=max(320,bottom-top)
        width=min(1040,max(300,available_w-48));height=min(640,max(280,available_h-86))
        self.root.minsize(min(780,width),min(500,height))
        x=left+(available_w-width)//2;y=top+max(0,(available_h-height-30)//2)
        self.root.geometry(f"{width}x{height}{x:+d}{y:+d}")
    def offer_desktop_setup(self):
        if self.busy or self.dashboard or (self.updater and self.updater.busy):return
        if messagebox.askyesno("JAPZ Vision Pro desktop setup","Save JAPZ Vision Pro in your Windows user profile and create a desktop shortcut with the original JAPZ logo? No administrator access is required. Future updates will use the same application location.",parent=self.root):
            self.install_desktop()
        else:
            try:ROOT.mkdir(parents=True,exist_ok=True);(ROOT/"desktop-setup-offered").touch()
            except OSError:pass
    def install_desktop(self):
        if self.busy or (self.updater and self.updater.busy):return
        try:
            target,link=install_desktop_app()
            if link is None:
                self.exit_for_update();return
            try:ROOT.mkdir(parents=True,exist_ok=True);(ROOT/"desktop-setup-offered").touch()
            except OSError:pass
            if Path(sys.executable).resolve()!=target:
                self.desktop_ready_dialog()
                launch_executable([str(target)],target.parent)
                self.exit_for_update()
            else:self.desktop_ready_dialog()
        except Exception:messagebox.showerror("Desktop setup","Unable to create the desktop shortcut or copy the application. Check your Windows profile permissions.",parent=self.root)
    def desktop_ready_dialog(self):
        win=tk.Toplevel(self.root);win.title("JAPZ Vision Pro | Desktop setup");win.configure(bg="#0e1012");win.geometry("570x390");win.transient(self.root);win.grab_set()
        brand_label(win,100,"#0e1012").pack(pady=(16,6))
        tk.Label(win,text="Desktop Shortcut Ready",bg="#0e1012",fg=GOLD,font=("Segoe UI",21,"bold")).pack(pady=8)
        tk.Label(win,text="JAPZ Vision Pro is saved in your Windows profile.\nDouble-click the desktop logo to open the app.",bg="#0e1012",fg=WHITE,font=("Segoe UI",12),justify="center").pack(pady=8)
        tk.Label(win,text="Automatic updates supported",bg="#1f1b13",fg=GOLD,padx=18,pady=10).pack(pady=8)
        ttk.Button(win,text="Open JAPZ Vision Pro",style="Auth.TButton",command=win.destroy).pack(fill="x",padx=48,pady=12)
        self.root.wait_window(win)
    def render(self):
        for child in self.root.winfo_children():child.destroy()
        self.fields={};self.root.title("JAPZ Vision Pro | Secure Sign In")
        surface="#111316";edge="#85888c";gold="#f4ce72"
        style=ttk.Style(self.root);style.theme_use("clam")
        if self.auth_images is None:
            self.auth_images=[login_button_image(self.root,c) for c in [
                ("#fff2a3","#ffda63","#efa710","#a86808","#e4ae3d"),
                ("#fff6c2","#ffe387","#ffc433","#b8780b","#edb94d"),
                ("#c6a361","#e9b94a","#b77b09","#87560a","#b78a34"),
                ("#9f936e","#b1a17a","#8b7f61","#6a6048","#847755")]]
            normal,hover,pressed,disabled=self.auth_images
            style.element_create("Japz.Gold.button","image",normal,("disabled",disabled),("pressed",pressed),("active",hover),border=(9,0,9,0),sticky="nsew")
        style.layout("Auth.TButton",[("Japz.Gold.button",{"sticky":"nsew","children":[("Button.padding",{"sticky":"nsew","children":[("Button.label",{"sticky":"nsew"})]})]})])
        style.configure("Auth.TButton",foreground="#100d07",padding=(10,7),font=("Segoe UI",13,"bold"))
        style.map("Auth.TButton",foreground=[("disabled","#29251d")])
        if not hasattr(self,"secondary_images"):
            self.secondary_images=[ImageTk.PhotoImage(auth_skin(150,32,9,fill,border),master=self.root) for fill,border in (("#1b1e21","#d1d3d4"),("#32291b","#f3cc73"),("#28231a","#ae863e"),("#191b1d","#55585b"))]
            n,h,p,d=self.secondary_images
            style.element_create("Japz.Outline.button","image",n,("disabled",d),("pressed",p),("active",h),border=(9,0,9,0),sticky="nsew")
        style.layout("AuthSecondary.TButton",[("Japz.Outline.button",{"sticky":"nsew","children":[("Button.padding",{"sticky":"nsew","children":[("Button.label",{"sticky":"nsew"})]})]})])
        style.configure("AuthSecondary.TButton",foreground=WHITE,padding=(8,5),font=("Segoe UI",10))
        style.map("AuthSecondary.TButton",foreground=[("active",gold),("disabled",MUTED)])
        # The reference background contains decorative scenery only, not mock controls.
        footer=tk.Frame(self.root,bg="#0e1012");footer.pack(side="bottom",fill="x")
        tk.Label(footer,text="JAPZ Vision Pro  ·  Windows V"+VERSION,bg="#0e1012",fg=MUTED,font=("Segoe UI",9)).pack(side="left",padx=12,pady=4)
        tk.Label(footer,text="SECURE CUSTOMER ACCESS",bg="#0e1012",fg=gold,font=("Segoe UI",8)).pack(side="right",padx=12)
        viewport=tk.Canvas(self.root,bg="#101216",borderwidth=0,highlightthickness=0);viewport.pack(fill="both",expand=True)
        self.login_viewport=viewport
        background=Image.open(Path(__file__).resolve().parent/"japz_controlroom_background.webp").convert("RGB")
        self.login_background=background
        background_item=viewport.create_image(0,0,anchor="nw")
        # Artwork only behind functional native widgets.
        header_logo=Image.open(Path(__file__).resolve().parent/"japz_brand.webp").convert("RGBA")
        header_logo=ImageOps.contain(header_logo,(76,76),Image.Resampling.LANCZOS)
        self.header_logo=ImageTk.PhotoImage(header_logo,master=viewport)
        logo_item=viewport.create_image(0,0,image=self.header_logo,anchor="n")
        title_left=viewport.create_text(0,0,text="JAPZ",fill="#e8e9eb",font=("Segoe UI",26,"bold italic"),anchor="e")
        title_right=viewport.create_text(0,0,text=" Vision Pro",fill=gold,font=("Segoe UI",26,"bold italic"),anchor="w")
        subtitle=viewport.create_text(0,0,text="P R O F E S S I O N A L   V I D E O   M O N I T O R I N G",fill="#e3e4e6",font=("Segoe UI",8),anchor="n")
        backing=viewport.create_image(0,0,anchor="nw")
        shell=tk.Frame(viewport,bg=surface,padx=2,pady=1);self.login_card=shell
        item=viewport.create_window(0,0,anchor="n",window=shell)
        form=shell;self.auth_form=form
        self.panel_photo=None;self.panel_size=None
        def rounded_row(parent,height,fill,border,radius=10,pad=9):
            c=tk.Canvas(parent,height=height,bg=surface,highlightthickness=0,borderwidth=0)
            c.pack(fill="x",pady=(0,7))
            picture=c.create_image(0,0,anchor="nw")
            inner=tk.Frame(c,bg=fill)
            child=c.create_window(0,0,anchor="w",window=inner)
            state={"edge":border}
            def paint(event=None):
                width=c.winfo_width()
                if width<20:return
                c.photo=ImageTk.PhotoImage(auth_skin(width,height,radius,fill,state["edge"]),master=c)
                c.itemconfigure(picture,image=c.photo)
                c.coords(child,pad,height//2);c.itemconfigure(child,width=max(1,width-2*pad))
            def focus(active):
                state["edge"]=gold if active else border;paint()
            c.bind("<Configure>",paint);c.after_idle(paint)
            return c,inner,focus
        mode=self.mode
        if mode=="login":
            _,shared,_=rounded_row(form,50,"#211e18","#d4ab53",12,10)
            icons=tk.Canvas(shared,bg="#211e18",width=66,height=38,highlightthickness=0);icons.pack(side="left",padx=(2,8))
            icons.create_rectangle(7,4,23,33,outline=gold,width=2);icons.create_line(12,29,18,29,fill=gold,width=2)
            for x in (37,49):
                for y in (7,19):icons.create_rectangle(x,y,x+10,y+10,fill=gold,outline="")
            icons.create_line(30,4,30,34,fill="#75623d")
            tk.Label(shared,text="Mobile & Windows Sync",bg="#211e18",fg=WHITE,font=("Segoe UI",12,"bold")).pack(anchor="w")
            tk.Label(shared,text="Use the same account on both devices",bg="#211e18",fg="#d0c9bc",font=("Segoe UI",9)).pack(anchor="w")
        else:
            _,shared,_=rounded_row(form,42,"#211e18","#d4ab53",10,10)
            tk.Label(shared,text="SECURE ACCOUNT RECOVERY" if mode in ("forgot","reset") else "JAPZ CUSTOMER ACCOUNT",bg="#211e18",fg=gold,font=("Segoe UI",10,"bold")).pack()
        heading={"login":"CUSTOMER SIGN IN","forgot":"RESET PASSWORD","reset":"VERIFY SECURITY CODE","register":"CREATE ACCOUNT","resend":"VERIFY EMAIL"}[mode]
        section=tk.Frame(form,bg=surface);section.pack(fill="x",pady=(1,7))
        tk.Frame(section,bg="#89703c",height=1).pack(side="left",fill="x",expand=True,padx=(0,9))
        tk.Label(section,text=heading,bg=surface,fg=WHITE,font=("Segoe UI",11,"bold")).pack(side="left")
        tk.Frame(section,bg="#89703c",height=1).pack(side="left",fill="x",expand=True,padx=(9,0))
        def field(key,label,value="",secret=False):
            row,inner,focus=rounded_row(form,40,"#222427",edge,10,10)
            icon=tk.Canvas(inner,width=28,height=26,bg="#222427",highlightthickness=0);icon.pack(side="left",padx=(0,7))
            if secret:
                icon.create_arc(8,2,20,16,start=0,extent=180,style="arc",outline=gold,width=2);icon.create_rectangle(6,10,22,22,outline=gold,width=2);icon.create_line(14,14,14,18,fill=gold,width=2)
            elif key=="email":
                icon.create_rectangle(4,6,25,21,outline=gold,width=2);icon.create_line(4,6,15,14,25,6,fill=gold,width=2)
            else:icon.create_text(14,13,text="#" if key=="code" else "●",fill=gold,font=("Segoe UI",12))
            var=tk.StringVar(value=value)
            e=tk.Entry(inner,textvariable=var,bg="#222427",fg=WHITE,insertbackground=WHITE,relief="flat",font=("Segoe UI",12),show="•" if secret else "")
            e.pack(side="left",fill="x",expand=True,ipady=5,padx=(0,3));self.fields[key]=e
            e.auth_variable=var
            placeholder=tk.Label(inner,text=label,bg="#222427",fg="#b9bdc2",font=("Segoe UI",11),cursor="xterm")
            def hint(*args):
                if not var.get() and e.focus_get()!=e:placeholder.place(in_=e,x=1,rely=.5,anchor="w")
                else:placeholder.place_forget()
            placeholder.bind("<Button-1>",lambda _:e.focus_set());icon.bind("<Button-1>",lambda _:e.focus_set())
            var.trace_add("write",hint)
            e.bind("<FocusIn>",lambda _: (focus(True),hint()))
            e.bind("<FocusOut>",lambda _: (focus(False),hint()))
            if secret:
                eyes=(auth_eye(self.root,True),auth_eye(self.root,False))
                def toggle():
                    hidden=bool(e.cget("show"));e.configure(show="" if hidden else "•");btn.configure(image=eyes[1 if hidden else 0]);e.focus_set()
                btn=tk.Button(inner,image=eyes[0],command=toggle,bg="#222427",activebackground="#34302a",relief="flat",borderwidth=0,cursor="hand2",takefocus=True,highlightthickness=1,highlightbackground="#222427",highlightcolor=gold);btn.pack(side="right",padx=2);btn.images=eyes
                btn.bind("<Return>",lambda _: (toggle(),"break")[1])
            hint()
        def link(parent,text,command,side="left"):
            btn=tk.Button(parent,text=text,command=command,bg=surface,fg=gold,activebackground=surface,activeforeground=WHITE,relief="flat",cursor="hand2",font=("Segoe UI",9,"underline"),padx=2,pady=2)
            btn.pack(side=side);return btn
        if mode=="register":field("name","Full name")
        field("email","Email or username",self.email)
        if mode=="reset":field("code","Six-digit security code")
        if mode in ("login","register","reset"):
            prefill=saved_password(self.email) if mode=="login" and self.remember_secret and not self.smoke else ""
            field("password","New password" if mode=="reset" else "Password",value=prefill,secret=True)
        if mode in ("register","reset"):field("password_confirm","Confirm password",secret=True)
        if mode=="login":
            line=tk.Frame(form,bg=surface);line.pack(fill="x",pady=(3,0))
            self.remember_var=tk.BooleanVar(value=self.remember)
            self.secret_var=tk.BooleanVar(value=self.remember_secret)
            def clear_secret():
                self.remember_secret=False;self.secret_var.set(False);self.pending_password=None
                if not self.smoke and not store_password("","",False):
                    self.status.config(text="Could not remove saved password. Check Windows profile permissions.")
            def set_remember():
                self.remember=self.remember_var.get()
                if not self.remember:
                    clear_secret()
                    if not self.smoke:remember_email("",False)
            def set_secret():
                self.remember_secret=self.secret_var.get()
                if self.remember_secret:
                    self.remember=True;self.remember_var.set(True)
                else:clear_secret()
            self.remember_check=tk.Checkbutton(line,text="Remember username",variable=self.remember_var,command=set_remember,bg=surface,fg=WHITE,activebackground=surface,activeforeground=WHITE,selectcolor="#28231a",font=("Segoe UI",9),borderwidth=0)
            self.remember_check.pack(side="left")
            link(line,"Forgot password?",lambda:self.switch("forgot"),"right")
            save_line=tk.Frame(form,bg=surface);save_line.pack(fill="x")
            self.secret_check=tk.Checkbutton(save_line,text="Remember password",variable=self.secret_var,command=set_secret,bg=surface,fg=WHITE,activebackground=surface,activeforeground=WHITE,selectcolor="#28231a",font=("Segoe UI",9),borderwidth=0)
            self.secret_check.pack(side="left")
            tk.Label(save_line,text="Encrypted on this PC",bg=surface,fg=MUTED,font=("Segoe UI",8)).pack(side="right")
        self.status=tk.Label(form,text="",fg=gold,bg=surface,wraplength=400,justify="left",font=("Segoe UI",9));self.status.pack(fill="x",pady=(1,2))
        self.submit=ttk.Button(form,text={"login":"⇥  Sign in","forgot":"Send OTP","reset":"Verify and reset","register":"Create account","resend":"Send verification email"}[mode],style="Auth.TButton",command=self.perform);self.submit.pack(fill="x")
        links=tk.Frame(form,bg=surface);links.pack(pady=(6,1))
        if mode=="login":
            tk.Label(links,text="New customer?",bg=surface,fg=WHITE,font=("Segoe UI",9)).pack(side="left",padx=(0,6))
            ttk.Button(links,text="Create account",style="AuthSecondary.TButton",command=lambda:self.switch("register")).pack(side="left")
            extra=tk.Frame(form,bg=surface);extra.pack();link(extra,"Resend verification",lambda:self.switch("resend"))
        else:link(links,"Back to sign in",lambda:self.switch("login"))
        tk.Frame(form,bg="#53565b",height=1).pack(fill="x",pady=(5,7))
        tools=tk.Frame(form,bg=surface);tools.pack(fill="x");tools.columnconfigure(0,weight=1,uniform="tools");tools.columnconfigure(1,weight=1,uniform="tools")
        ttk.Button(tools,text="⟳  Check for updates",style="AuthSecondary.TButton",command=lambda:self.updater.check(True) if self.updater else None).grid(row=0,column=0,sticky="ew",padx=(0,4))
        ttk.Button(tools,text="▣  Create shortcut",style="AuthSecondary.TButton",command=self.install_desktop).grid(row=0,column=1,sticky="ew",padx=(4,0))
        # Responsive centering with a scrollable canvas only when required by small screens.
        self.login_background_photo=None;self.login_background_size=None
        def layout(event=None):
            if not viewport.winfo_exists():return
            vw=viewport.winfo_width();vh=viewport.winfo_height()
            if vw<50 or vh<50:return
            width=max(1,min(420,vw-66))
            if int(float(viewport.itemcget(item,"width")) or 0)!=width:viewport.itemconfigure(item,width=width)
            height=shell.winfo_reqheight()
            header_h=120;pad=17;total=header_h+height+2*pad+12
            full_h=max(vh,total)
            top_y=max(6,(vh-total)//2)
            card_y=top_y+header_h
            viewport.coords(logo_item,vw//2,top_y)
            viewport.coords(title_left,vw//2-28,top_y+81)
            viewport.coords(title_right,vw//2-28,top_y+81)
            viewport.coords(subtitle,vw//2,top_y+101)
            viewport.coords(item,vw//2,card_y+pad)
            card_size=(width+2*pad,height+2*pad)
            if self.panel_size!=card_size:
                self.panel_photo=ImageTk.PhotoImage(auth_skin(*card_size,24,surface,"#c9cccf"),master=viewport)
                viewport.itemconfigure(backing,image=self.panel_photo);self.panel_size=card_size
            viewport.coords(backing,(vw-card_size[0])//2,card_y)
            viewport.configure(scrollregion=(0,0,vw,full_h))
            if self.login_background_size!=(vw,full_h):
                # Keep the original scene proportions and cover the canvas.
                art=ImageOps.fit(background,(vw,full_h),method=Image.Resampling.LANCZOS,centering=(.5,.5))
                self.login_background_photo=ImageTk.PhotoImage(art,master=viewport)
                viewport.itemconfigure(background_item,image=self.login_background_photo)
                self.login_background_size=(vw,full_h)
            if full_h==vh:viewport.yview_moveto(0)
        def scroll_login(event):
            if shell.winfo_reqheight()+166>viewport.winfo_height():viewport.yview_scroll(-1 if event.delta>0 else 1,"units")
        def scroll_to_focus(event):
            if shell.winfo_reqheight()+166<=viewport.winfo_height():return
            try:
                top_y=event.widget.winfo_rooty()-viewport.winfo_rooty()+viewport.canvasy(0)
                if top_y<viewport.canvasy(0) or top_y+event.widget.winfo_height()>viewport.canvasy(0)+viewport.winfo_height():viewport.yview_moveto(max(0,(top_y-28)/(shell.winfo_reqheight()+166)))
            except tk.TclError:pass
        viewport.bind("<Configure>",layout);shell.bind("<Configure>",layout);self.login_layout=layout
        def wire(widget):
            widget.bind("<MouseWheel>",scroll_login,add="+")
            if isinstance(widget,(tk.Entry,tk.Button,tk.Checkbutton,ttk.Button)):widget.bind("<FocusIn>",scroll_to_focus,add="+")
            for child in widget.winfo_children():wire(child)
        wire(viewport)
        self.root.bind("<Return>",lambda _:self.perform());self.fields["email"].focus_set()
        viewport.after_idle(layout)
    def switch(self,mode):
        if self.busy:return
        self.email=self.fields["email"].get().strip();self.mode=mode;self.render()
    def perform(self):
        if self.busy or self.dashboard is not None:return
        data={k:e.get().strip() if k not in ("password","password_confirm") else e.get() for k,e in self.fields.items()}
        self.email=data["email"]
        if not re.fullmatch(r"[^\s@]+@[^\s@]+\.[^\s@]+",self.email) or len(self.email)>254:self.status.config(text="Enter a valid email address.");return
        mode=self.mode;pw=data.get("password","")
        if mode=="login" and not pw:self.status.config(text="Enter your password.");return
        if mode in ("register","reset") and (not 12<=len(pw)<=128 or pw!=data.get("password_confirm")):self.status.config(text="Enter matching passwords of 12–128 characters.");return
        if mode=="reset" and not re.fullmatch(r"[0-9]{6}",data.get("code","")):self.status.config(text="Enter the six-digit code.");return
        if mode=="register" and not data.get("name"):self.status.config(text="Enter your name.");return
        self.pending_password=pw if mode=="login" and self.remember_secret else None
        self.busy=True;self.submit.config(state="disabled");self.status.config(text="Connecting securely…")
        if mode=="login":self.secret_check.config(state="disabled");self.remember_check.config(state="disabled")
        for key in ("password","password_confirm","code"):
            if key in self.fields:self.fields[key].delete(0,"end")
        def worker():
            try:
                action={"login":"login","forgot":"reset-otp-request","reset":"reset-otp-confirm","register":"register","resend":"verify-request"}[mode]
                if mode=="login":data.update(platform="windows",version=VERSION)
                result=api(action,data)
                if mode=="login":
                    session=Session(result);session.check();result=session
                self.events.put((mode,result,None))
            except Exception as e:self.events.put((mode,None,auth_error(e)))
        threading.Thread(target=worker,daemon=True).start()
    def poll(self):
        try:
            mode,result,error=self.events.get_nowait();self.busy=False
            pending=self.pending_password;self.pending_password=None
            if error:
                self.submit.configure(state="normal");self.status.configure(text=error)
                if mode=="login":self.secret_check.config(state="normal");self.remember_check.config(state="normal")
            elif mode=="login":
                if not self.smoke:
                    remember_email(self.email,self.remember)
                    if not store_password(self.email,pending or "",bool(self.remember_secret and pending)):
                        self.remember_secret=False
                        messagebox.showwarning("Saved login","Sign in succeeded, but Windows could not save or remove the remembered password. Check profile permissions.",parent=self.root)
                self.open_dashboard(result)
            else:
                if mode=="reset":
                    self.remember_secret=False
                    if not self.smoke and not store_password("","",False):messagebox.showwarning("Saved login","Password reset succeeded, but Windows could not remove the old saved password.",parent=self.root)
                self.mode="reset" if mode=="forgot" else "login";self.render()
                self.status.configure(text=str(result.get("message","Request accepted. Check your email."))[:300])
        except queue.Empty:pass
        self.poll_id=self.root.after(100,self.poll)
    def open_dashboard(self,session):
        self.session=session;self.root.withdraw();self.root.unbind("<Return>")
        win=tk.Toplevel(self.root)
        self.dashboard=App(win,smoke=self.smoke,session=session,on_logout=self.return_to_login,updater=self.updater)
    def return_to_login(self,reason=""):
        session=self.session;self.session=None;self.dashboard=None
        if session and not self.smoke:threading.Thread(target=session.revoke,daemon=True).start()
        self.mode="login";self.busy=False;self.root.state("normal");self.compact_geometry();self.render();self.root.deiconify()
        self.status.config(text=reason or "Signed out. Sign in to reopen your workspace.")
    def exit_for_update(self):
        if self.dashboard:
            self.dashboard.on_logout=None;self.dashboard.close();self.dashboard=None
        if self.session and not self.smoke:
            # Server token remains bounded by expiry if revocation cannot finish on exit.
            threading.Thread(target=self.session.revoke,daemon=True).start();self.session=None
        self.close()
    def close(self):
        if self.dashboard:self.dashboard.close();return
        if self.updater:self.updater.stop()
        try:self.root.after_cancel(self.poll_id)
        except tk.TclError:pass
        self.root.destroy()
def own_server_profiles(ip,count,username,password,label):
    if ip!="10.66.0.1" or not 1<=count<=64 or not re.fullmatch(r"[A-Za-z0-9_-]{1,32}",username) or not re.fullmatch(r"[A-Za-z0-9_-]{16,128}",password):
        raise ValueError("Invalid JAPZ server settings")
    base="rtsp://"+ip+":8554"
    return [{"name":"Channel "+str(i),"group":(label or "JAPZ Own Server")+" ("+ip+")","url":onvif_local.stream_url(base+"/ch"+str(i)+"/main",ip,username,password),"sub":onvif_local.stream_url(base+"/ch"+str(i)+"/sub",ip,username,password),"source":str(i),"resolution":"Preview to verify","ip":ip,"manufacturer":"JAPZ Own Server"} for i in range(1,count+1)]

class DiscoveryWizard:
    def __init__(self,app):
        self.app=app;self.closed=False;self.busy=False;self.cancel=threading.Event();self.events=queue.Queue();self.found=[];self.rows=[];self.preview=None;self.preview_index=None;self.verified=set();self.job=None;self.adapters=[];self.adapter_index=0;self.adapter_loading=False;self.screen="manager";self.sdk_folder=None;self.add_another=False;self.import_group=True;self.auto_refresh=True;self.next_refresh=time.monotonic()+60;self.refreshing=False
        self.win=tk.Toplevel(app.root);self.win.title("JAPZ Vision Pro | Device management");self.win.geometry("1220x790");self.win.minsize(940,690);self.win.configure(bg=BG);self.win.transient(app.root);self.win.grab_set();self.win.protocol("WM_DELETE_WINDOW",self.close)
        top=tk.Frame(self.win,bg=PANEL);top.pack(fill="x",padx=12,pady=12);brand_label(top,48,PANEL).pack(side="left",padx=10,pady=8)
        tk.Label(top,text="Maintenance & device management",bg=PANEL,fg=GOLD,font=("Segoe UI",20,"bold")).pack(side="left")
        self.steps=tk.Label(self.win,text="DEVICE MANAGEMENT  /  ONLINE DEVICES",bg=BG,fg=GOLD,font=("Segoe UI",12,"bold"));self.steps.pack(pady=(0,10))
        self.content=tk.Frame(self.win,bg=BG);self.content.pack(fill="both",expand=True,padx=16)
        self.status=tk.Label(self.win,bg=PANEL,fg=WHITE,anchor="w",wraplength=830,justify="left",padx=12,pady=8);self.status.pack(fill="x",padx=16,pady=(8,0))
        self.progress=ttk.Progressbar(self.win,mode="indeterminate");self.progress.pack(fill="x",padx=16,pady=(4,0))
        self.buttons=tk.Frame(self.win,bg=BG);self.buttons.pack(fill="x",padx=16,pady=12)
        self.show_scan();self.timer=self.win.after(100,self.poll)
        if not app.smoke:self.load_adapters()
    def clear(self):
        self.stop_preview()
        for frame in (self.content,self.buttons):
            for c in frame.winfo_children():c.destroy()
    def action(self,label,fn,primary=False,side="right"):
        b=ttk.Button(self.buttons,text=label,command=fn,style="Gold.TButton" if primary else "TButton");b.pack(side=side,padx=4);return b
    def manager_table(self,parent,columns):
        frame=tk.Frame(parent,bg=BG);frame.pack(fill="both",expand=True)
        tree=ttk.Treeview(frame,columns=tuple(c[0] for c in columns),show="headings",selectmode="browse",style="Manager.Treeview")
        vertical=ttk.Scrollbar(frame,orient="vertical",command=tree.yview);vertical.pack(side="right",fill="y")
        horizontal=ttk.Scrollbar(frame,orient="horizontal",command=tree.xview);horizontal.pack(side="bottom",fill="x")
        tree.configure(yscrollcommand=vertical.set,xscrollcommand=horizontal.set)
        for key,title,width in columns:tree.heading(key,text=title);tree.column(key,width=width,minwidth=65,stretch=True)
        tree.pack(fill="both",expand=True);return tree
    def show_scan(self):
        self.clear();self.screen="manager";self.steps.config(text="DEVICE MANAGEMENT  /  ONLINE DEVICES")
        style=ttk.Style(self.win)
        style.configure("Manager.Treeview",background="#151719",fieldbackground="#151719",foreground=WHITE,rowheight=27,borderwidth=0,font=("Segoe UI",10))
        style.configure("Manager.Treeview.Heading",background="#292725",foreground=GOLD,font=("Segoe UI",10,"bold"))
        style.map("Manager.Treeview",background=[("selected","#574426")],foreground=[("selected",WHITE)])
        shell=tk.Frame(self.content,bg=BG);shell.pack(fill="both",expand=True)
        nav=tk.Frame(shell,bg=PANEL,width=166,highlightbackground=LINE,highlightthickness=1);nav.pack(side="left",fill="y",padx=(0,10));nav.pack_propagate(False)
        tk.Label(nav,text="Management",bg=PANEL,fg=GOLD,font=("Segoe UI",13,"bold")).pack(anchor="w",padx=10,pady=(14,10))
        ttk.Button(nav,text="Devices",style="Gold.TButton",command=self.show_scan).pack(fill="x",padx=8,pady=3)
        ttk.Button(nav,text="Add by IP",command=lambda:self.credentials(None)).pack(fill="x",padx=8,pady=3)
        ttk.Button(nav,text="Online devices",command=self.scan).pack(fill="x",padx=8,pady=3)
        ttk.Button(nav,text="Check NVR IP",command=self.check_ip).pack(fill="x",padx=8,pady=3)
        ttk.Button(nav,text="Manual RTSP",command=self.manual).pack(fill="x",padx=8,pady=3)
        ttk.Button(nav,text="JAPZ Own Server",command=self.own_server).pack(fill="x",padx=8,pady=3)
        tk.Label(nav,text="Private LAN / VPN\nAuthorized devices only",bg=PANEL,fg=MUTED,justify="left",wraplength=145).pack(side="bottom",anchor="w",padx=10,pady=12)
        main=tk.Frame(shell,bg=BG);main.pack(side="left",fill="both",expand=True)
        panes=tk.PanedWindow(main,orient="vertical",bg="#947332",sashwidth=5,showhandle=False,bd=0);panes.pack(fill="both",expand=True)
        saved=tk.Frame(panes,bg=PANEL,padx=8,pady=8);online=tk.Frame(panes,bg=PANEL,padx=8,pady=8)
        panes.add(saved,minsize=160,stretch="always");panes.add(online,minsize=230,stretch="always")
        head=tk.Frame(saved,bg=PANEL);head.pack(fill="x",pady=(0,6))
        tk.Label(head,text="Devices  /  Saved channels",bg=PANEL,fg=GOLD,font=("Segoe UI",14,"bold")).pack(side="left")
        self.saved_total=tk.Label(head,bg=PANEL,fg=MUTED);self.saved_total.pack(side="right")
        tools=tk.Frame(saved,bg=PANEL);tools.pack(fill="x",pady=(0,6))
        for label,cmd in [("+ Add",lambda:self.credentials(None)),("Edit",self.edit_saved),("Delete",self.remove_saved),("Live view",self.watch_saved),("Refresh",self.refresh_saved)]:
            ttk.Button(tools,text=label,command=cmd).pack(side="left",padx=(0,4))
        self.saved_filter=tk.StringVar();tk.Entry(tools,textvariable=self.saved_filter,bg=BG,fg=WHITE,insertbackground=WHITE,width=20).pack(side="right",ipady=5)
        tk.Label(tools,text="Filter",bg=PANEL,fg=MUTED).pack(side="right",padx=5)
        self.saved_tree=self.manager_table(saved,[("name","Name",160),("group","Group / recorder",170),("ip","IP address",130),("port","RTSP port",75),("type","Connection",110),("status","Status",115)])
        self.saved_filter.trace_add("write",lambda *_:self.refresh_saved());self.saved_tree.bind("<Double-Button-1>",lambda _:self.watch_saved());self.refresh_saved()
        head=tk.Frame(online,bg=PANEL);head.pack(fill="x",pady=(0,5))
        tk.Label(head,text="Online devices",bg=PANEL,fg=GOLD,font=("Segoe UI",14,"bold")).pack(side="left")
        self.online_total=tk.Label(head,text="Total ("+str(len(self.found))+")",bg=PANEL,fg=MUTED);self.online_total.pack(side="right")
        network_row=tk.Frame(online,bg=PANEL);network_row.pack(fill="x",pady=(0,5))
        tk.Label(network_row,text="Network",bg=PANEL,fg=GOLD).pack(side="left",padx=(0,5))
        self.adapter_choice=ttk.Combobox(network_row,state="readonly",width=26);self.adapter_choice.pack(side="left",fill="x",expand=True,padx=4)
        self.adapter_choice.bind("<<ComboboxSelected>>",lambda _:self.set_adapter())
        ttk.Button(network_row,text="Refresh adapters",command=self.load_adapters).pack(side="right",padx=4)
        self.populate_adapters()
        options=tk.Frame(online,bg=PANEL);options.pack(fill="x",pady=(0,5))
        self.fallback=tk.BooleanVar(value=True);self.auto_var=tk.BooleanVar(value=self.auto_refresh)
        tk.Checkbutton(options,text="Find possible CCTV devices",variable=self.fallback,bg=PANEL,fg=WHITE,selectcolor=BG,activebackground=PANEL,activeforeground=WHITE).pack(side="left")
        tk.Checkbutton(options,text="Refresh every 60s (ONVIF)",variable=self.auto_var,command=self.set_auto_refresh,bg=PANEL,fg=WHITE,selectcolor=BG,activebackground=PANEL,activeforeground=WHITE).pack(side="left")
        self.online_filter=tk.StringVar();tk.Entry(options,textvariable=self.online_filter,bg=BG,fg=WHITE,insertbackground=WHITE,width=16).pack(side="right",ipady=4)
        self.tree=self.manager_table(online,[("ip","IPv4",115),("name","Device name",145),("model","Model / hardware",140),("port","Service ports",105),("http","ONVIF / HTTP port",115),("status","Security / discovery",190),("added","Added",65)])
        self.tree.bind("<Double-Button-1>",lambda _:self.connect_selected());self.online_filter.trace_add("write",lambda *_:self.refresh_online());self.refresh_online()
        self.action("Close",self.close,side="left");self.action("Check NVR IP",self.check_ip,side="left")
        self.action("Add selected",self.connect_selected,True);self.action("Scan network",self.scan)
        self.status.config(text="Select Wi-Fi or Ethernet, scan, and add an online device. For a routed recorder, use Check NVR IP.")
    def set_auto_refresh(self):
        self.auto_refresh=self.auto_var.get();self.next_refresh=time.monotonic()+60
    def refresh_saved(self):
        if self.screen!="manager" or not self.saved_tree.winfo_exists():return
        self.saved_tree.delete(*self.saved_tree.get_children());term=self.saved_filter.get().strip().casefold()
        for idx,d in enumerate(self.app.devices):
            u=urlsplit(d.get("url",""));host=u.hostname or "";group=d.get("group","")
            if term and term not in (d.get("name","")+" "+group+" "+host).casefold():continue
            status="Saved"
            for stream in self.app.workers:
                if stream.url in (d.get("url"),d.get("sub")):status=stream.status;break
            self.saved_tree.insert("","end",iid=str(idx),values=(d.get("name","Camera"),group,host,u.port or 554,d.get("manufacturer") or ("ONVIF / RTSP" if d.get("profile") else "RTSP"),status))
        self.saved_total.config(text="Total ("+str(len(self.app.devices))+")")
    def refresh_online(self):
        if self.screen!="manager" or not self.tree.winfo_exists():return
        self.tree.delete(*self.tree.get_children());term=self.online_filter.get().strip().casefold()
        saved_ips={urlsplit(d.get("url","")).hostname for d in self.app.devices}
        for k,d in enumerate(self.found):
            if term and term not in (d["ip"]+" "+d["name"]+" "+d.get("hardware","")).casefold():continue
            u=urlsplit(d["endpoint"]);p=u.port or (443 if u.scheme=="https" else 80)
            confirmed=d.get("status","").startswith(("ONVIF discovered","SADP discovered"))
            self.tree.insert("","end",iid=str(k),values=(d["ip"],d["name"],d.get("hardware","Not reported"),d.get("ports") or str(p),str(p) if confirmed else "Unverified",d.get("status","ONVIF discovered"),"Yes" if d["ip"] in saved_ips else "No"))
        self.online_total.config(text="Total ("+str(len(self.found))+")")
    def saved_index(self):
        if self.busy:return None
        selected=self.saved_tree.selection()
        if not selected:self.status.config(text="Select a saved channel first.");return None
        return int(selected[0])
    def edit_saved(self):
        idx=self.saved_index()
        if idx is not None:self.close();self.app.edit(idx)
    def watch_saved(self):
        idx=self.saved_index()
        if idx is not None:self.close();self.app.page=idx;self.app.count=1;self.app.start_grid()
    def remove_saved(self):
        idx=self.saved_index()
        if idx is None or not messagebox.askyesno("Remove saved channel","Remove the selected saved channel from this account?",parent=self.win):return
        old=self.app.devices.copy();self.app.devices.pop(idx)
        if self.app.persist(old):self.app.refresh();self.app.start_grid();self.refresh_saved();self.refresh_online()
    def populate_adapters(self):
        self.adapter_choice["values"]=[a["name"]+"  |  "+a["ip"]+"/"+str(a["prefix"]) for a in self.adapters]
        if self.adapters:self.adapter_choice.current(min(self.adapter_index,len(self.adapters)-1))
        else:self.adapter_choice.set("No adapter listed — refresh or use Manual IP")
    def set_adapter(self):
        self.adapter_index=max(0,self.adapter_choice.current())
    def load_adapters(self):
        if self.busy or self.adapter_loading:return
        self.adapter_loading=True
        def work():
            try:self.events.put(("adapters",onvif_local.adapters()))
            except Exception:self.events.put(("adapters",[]))
        threading.Thread(target=work,daemon=True).start()
    def scan(self,automatic=False):
        if self.screen!="manager" or self.busy or self.adapter_loading:return
        if not self.adapters:
            self.status.config(text="No active local IPv4 adapter listed. Refresh adapters or use Manual IP.");return
        self.set_adapter();adapter=self.adapters[self.adapter_index];fallback=self.fallback.get() and not automatic;self.refreshing=automatic;self.next_refresh=time.monotonic()+60
        self.busy=True;self.status.config(text="Scanning "+adapter["name"]+" ("+adapter["ip"]+") for ONVIF devices…");self.progress.start(14)
        def work():
            try:self.events.put(("scan",onvif_local.discover(self.cancel,adapter,fallback,lambda msg:self.events.put(("progress",msg)))))
            except Exception:self.events.put(("error","Network discovery failed. Check the selected adapter and Windows firewall."))
        threading.Thread(target=work,daemon=True).start()
    def check_ip(self):
        if self.busy:return
        from tkinter import simpledialog
        ip=simpledialog.askstring("Check NVR IP","Enter the actual NVR or camera IPv4 address. Windows must have a route to this device.",parent=self.win)
        if not ip:return
        ip=onvif_local.local_ip(ip.strip())
        if not ip:self.status.config(text="Enter a valid private IPv4 device address.");return
        self.busy=True;self.progress.start(14);self.status.config(text="Checking service connectivity to "+ip+"…")
        def work():
            try:self.events.put(("ipcheck",(ip,onvif_local.check_device_ip(ip,self.cancel))))
            except Exception:self.events.put(("error","Device IP check failed."))
        threading.Thread(target=work,daemon=True).start()
    def own_server(self):
        if self.busy:return
        self.credentials(None)
        self.method.current(4);self.change_method()
    def manual(self):
        if self.busy:return
        self.close();self.app.edit(manual=True)
    def connect_selected(self):
        if self.busy:return
        selected=self.tree.selection()
        if not selected:self.status.config(text="Select a discovered device first.");return
        self.credentials(self.found[int(selected[0])])
    def credentials(self,device):
        if self.busy:return
        self.clear();self.screen="credentials";self.steps.config(text="ADD DEVICE  /  CONNECT BY IP");self.device=device
        tk.Label(self.content,text="Add device",bg=BG,fg=WHITE,font=("Segoe UI",20,"bold")).pack(anchor="w",pady=(4,6))
        tk.Label(self.content,text="Local LAN or remote VPN: enter the recorder IP and choose its actual protocol. Port 8000 is Hikvision SDK; RTSP is usually 554.",bg=BG,fg=MUTED,wraplength=850,justify="left").pack(anchor="w",pady=(0,8))
        form=tk.Frame(self.content,bg=PANEL,padx=18,pady=12,highlightbackground=LINE,highlightthickness=1);form.pack(fill="x");form.columnconfigure(1,weight=1)
        tk.Label(form,text="Adding mode",bg=PANEL,fg=GOLD).grid(row=0,column=0,sticky="w",padx=(0,14),pady=5)
        self.method=ttk.Combobox(form,state="readonly",values=("ONVIF (HTTP / HTTPS)","Hikvision / HiLook (RTSP)","Dahua (RTSP)","Hikvision SDK (8000 login + RTSP video)","JAPZ Own Server (WireGuard)"),font=("Segoe UI",12));self.method.grid(row=0,column=1,sticky="ew",pady=5)
        self.method.current(0)
        self.entries={}
        fields=[("name","Device name",device["name"] if device and device.get("kind")!="Candidate" else ""),("ip","IP address",device["ip"] if device else ""),("port","Service port",str(urlsplit(device["endpoint"]).port or (443 if device["endpoint"].startswith("https:") else 80)) if device else "80"),("username","User name","admin"),("password","Password",""),("count","Number of channels",str(device.get("count",1)) if device else "1"),("rtsp","RTSP video port","554")]
        for idx,(key,label,initial) in enumerate(fields,1):
            label_widget=tk.Label(form,text=label,bg=PANEL,fg=GOLD,font=("Segoe UI",11));label_widget.grid(row=idx,column=0,sticky="w",padx=(0,14),pady=5)
            if key=="port":self.port_label=label_widget
            line=tk.Frame(form,bg=BG,highlightbackground=LINE,highlightthickness=1);line.grid(row=idx,column=1,sticky="ew",pady=4)
            e=tk.Entry(line,bg=BG,fg=WHITE,insertbackground=WHITE,relief="flat",font=("Segoe UI",12),show="*" if key=="password" else "");e.pack(side="left",fill="x",expand=True,ipady=7,padx=8);e.insert(0,initial);self.entries[key]=e
            if key=="password":ttk.Button(line,text="Show / hide",command=lambda e=e:e.config(show="" if e.cget("show") else "*")).pack(side="right",padx=4)
        self.secure=tk.BooleanVar(value=bool(device and device["endpoint"].startswith("https:")))
        options=tk.Frame(form,bg=PANEL);options.grid(row=8,column=1,sticky="ew")
        tk.Checkbutton(options,text="Use HTTPS for ONVIF",variable=self.secure,bg=PANEL,fg=WHITE,selectcolor=BG,activebackground=PANEL,activeforeground=WHITE).pack(side="left")
        self.group_choice=tk.BooleanVar(value=True)
        tk.Checkbutton(options,text="Import to device group",variable=self.group_choice,bg=PANEL,fg=WHITE,selectcolor=BG,activebackground=PANEL,activeforeground=WHITE).pack(side="left",padx=8)
        sdkrow=tk.Frame(form,bg=PANEL);sdkrow.grid(row=9,column=1,sticky="ew",pady=4)
        ttk.Button(sdkrow,text="Select official Hikvision SDK folder",command=self.choose_sdk).pack(side="left")
        ttk.Button(sdkrow,text="Get SDK",command=lambda:webbrowser.open("https://pro-av.hikvision.com/en/support/tools/hitools/clc33f9cd4117c753a/")).pack(side="left",padx=5)
        self.sdk_note=tk.Label(sdkrow,text="SDK selected" if self.sdk_folder else "Optional SDK not selected",bg=PANEL,fg=MUTED);self.sdk_note.pack(side="left",padx=5)
        ttk.Button(sdkrow,text="Find RTSP port",command=self.find_rtsp_port).pack(side="left",padx=5)
        self.method.bind("<<ComboboxSelected>>",lambda _:self.change_method())
        if device and device.get("kind")=="SADP":
            self.method.current(1);self.change_method()
        self.action("Test connection",self.test_connection,side="left")
        self.action("Remote access help",self.remote_help,side="left")
        self.action("Cancel",self.show_scan,side="left");self.action("Add and new",lambda:self.connect_method(True));self.action("Add / preview",self.connect_method,True)
        self.status.config(text="ONVIF uses the web service port (usually 80/443). Direct RTSP usually uses 554. Enter the device's own credentials.")
    def change_method(self):
        mode=self.method.current();vendor=mode in (1,2,4);entry=self.entries["port"];entry.delete(0,"end");entry.insert(0,str((self.device or {}).get("sdk_port",8000)) if mode==3 else "8554" if mode==4 else "554" if vendor else ("443" if self.secure.get() else "80"))
        self.port_label.config(text="SDK port" if mode==3 else "RTSP port" if vendor else "ONVIF port")
        if mode==4:
            for key,value in (("ip","10.66.0.1"),("username","japzviewer"),("password",""),("rtsp","8554")):
                self.entries[key].delete(0,"end");self.entries[key].insert(0,value)
            self.status.config(text="Connect your WireGuard VPN first. Enter the gateway password, not the NVR password. Preview a channel before saving.");return
        self.status.config(text="SDK mode authenticates on the SDK port and uses RTSP for video. Select the official 64-bit SDK folder." if mode==3 else "Direct RTSP: enter the actual channel count; preview verifies video." if vendor else "ONVIF: enable the service and use an authorized ONVIF account.")
    def find_rtsp_port(self):
        if self.busy:return
        ip=onvif_local.local_ip(self.entries["ip"].get().strip())
        key="port" if self.method.current() in (1,2) else "rtsp"
        try:
            preferred=int(self.entries[key].get())
            if not 1<=preferred<=65535:raise ValueError()
        except ValueError:self.status.config(text="Enter a valid video port.");return
        if not ip:self.status.config(text="Enter the private recorder IP first.");return
        self.busy=True;self.progress.start(14);self.status.config(text="Checking RTSP protocol on the selected recorder…")
        def work():
            try:self.events.put(("rtspports",(key,onvif_local.rtsp_ports(ip,preferred,self.cancel))))
            except Exception:self.events.put(("error","RTSP service test failed."))
        threading.Thread(target=work,daemon=True).start()
    def remote_help(self):
        messagebox.showinfo("Remote NVR access","On the recorder site, use a trusted router VPN or an approved subnet gateway. Connect this Windows PC to that VPN, then enter the NVR's private IP and actual service port. No manufacturer cloud account is needed for this method.\n\nPlatform Access / Hik-Connect alone does not create a route for JAPZ. Do not expose NVR HTTP, RTSP or SDK ports directly to the internet.",parent=self.win)
    def test_connection(self):
        if self.busy:return
        ip=onvif_local.local_ip(self.entries["ip"].get().strip())
        try:
            port=int(self.entries["port"].get());assert 1<=port<=65535
            ports=(port,)
            if self.method.current()==3:
                rtsp=int(self.entries["rtsp"].get());assert 1<=rtsp<=65535
                ports=tuple(dict.fromkeys((port,rtsp)))
        except (ValueError,AssertionError):self.status.config(text="Enter valid service ports.");return
        if not ip:self.status.config(text="Enter the private NVR IP reachable through LAN or VPN.");return
        self.busy=True;self.progress.start(14);self.status.config(text="Testing configured service ports without sending credentials…")
        def work():
            try:
                reachable=onvif_local.candidate_ports(ip,None,self.cancel,ports)
                self.events.put(("connecttest",(ports,reachable)))
            except Exception:self.events.put(("error","Connection test failed. Verify LAN or VPN route."))
        threading.Thread(target=work,daemon=True).start()
    def choose_sdk(self):
        if self.busy:return
        folder=filedialog.askdirectory(parent=self.win,title="Select official Hikvision SDK library folder")
        if folder and (Path(folder)/"HCNetSDK.dll").is_file():
            self.sdk_folder=folder;self.sdk_note.config(text="SDK selected")
        elif folder:self.status.config(text="HCNetSDK.dll not found in this folder.")
    def connect_method(self,another=False):
        if self.busy:return
        self.add_another=another;self.import_group=self.group_choice.get()
        if self.method.current()==0:self.load_channels()
        elif self.method.current()==3:self.sdk_connect()
        elif self.method.current()==4:self.gateway_connect()
        else:self.vendor_connect()
    def sdk_connect(self):
        data={k:e.get() for k,e in self.entries.items()};ip=onvif_local.local_ip(data["ip"].strip())
        if not ip or not data["username"].strip() or not data["password"]:self.status.config(text="Enter a valid private IP, user name and password.");return
        if not self.sdk_folder:self.status.config(text="Select the official Hikvision 64-bit SDK library folder first. Alternatively choose Direct RTSP.");return
        try:
            port=int(data["port"]);rtsp=int(data["rtsp"])
            if not 1<=port<=65535 or not 1<=rtsp<=65535:raise ValueError()
        except ValueError:self.status.config(text="Enter valid SDK and RTSP ports.");return
        folder=self.sdk_folder;self.busy=True;self.progress.start(14);self.status.config(text="Authenticating with Hikvision SDK…")
        def work():
            try:
                info=hik_sdk.login(folder,ip,port,data["username"].strip(),data["password"])
                count=min(64,info["analog"]+info["digital"])
                if count<1:raise hik_sdk.SDKError("Login succeeded but no channel capacity was reported. Use direct RTSP with the configured channel count.")
                rows=onvif_local.vendor_profiles(ip,rtsp,"Hikvision",count,data["username"].strip(),data["password"])
                for row in rows:
                    row["group"]=(data["name"].strip() or "Hikvision")+" ("+ip+")"
                    row["sdk_port"]=port
                self.events.put(("sdkchannels",(rows,count)))
            except hik_sdk.SDKError as e:self.events.put(("error",str(e)))
            except Exception:self.events.put(("error","SDK connection failed. Verify the official SDK installation and recorder compatibility."))
        threading.Thread(target=work,daemon=True).start()
    def gateway_connect(self):
        data={k:e.get() for k,e in self.entries.items()}
        try:
            if int(data["port"])!=8554:raise ValueError()
            rows=own_server_profiles(data["ip"].strip(),int(data["count"]),data["username"].strip(),data["password"],data["name"].strip())
        except ValueError:self.status.config(text="Enter server 10.66.0.1, port 8554, 1–64 channels and the authorized gateway login.");return
        self.rows=rows;self.verified=set()
        self.entries["password"].delete(0,"end");self.channels()
        self.status.config(text="JAPZ Own Server channels configured. Preview actual video before saving. A running gateway and VPN are required.")
    def vendor_connect(self):
        if self.busy:return
        data={k:e.get() for k,e in self.entries.items()};ip=onvif_local.local_ip(data["ip"].strip())
        if not ip or not data["username"].strip() or not data["password"]:self.status.config(text="Enter device IP, username and password.");return
        try:
            port=int(data["port"]);count=int(data["count"])
            if not 1<=port<=65535 or not 1<=count<=64:raise ValueError()
        except ValueError:self.status.config(text="Enter a valid RTSP port and channel count (1–64).");return
        brand="Hikvision" if self.method.current()==1 else "Dahua"
        self.rows=onvif_local.vendor_profiles(ip,port,brand,count,data["username"].strip(),data["password"]);self.verified=set()
        if data["name"].strip():
            for row in self.rows:row["group"]=data["name"].strip()+" ("+ip+")"
        self.entries["password"].delete(0,"end");self.channels();self.status.config(text="Configured channel addresses — not discovered channels. Select a channel and preview live video before saving.")
    def load_channels(self):
        if self.busy:return
        data={k:e.get() for k,e in self.entries.items()};ip=onvif_local.local_ip(data["ip"].strip())
        try:port=int(data["port"]);assert 1<=port<=65535
        except Exception:self.status.config(text="Enter a valid ONVIF port.");return
        if not ip or not data["username"].strip() or not data["password"]:self.status.config(text="Enter a local IPv4 address, username and password.");return
        if port==8000:self.status.config(text="8000 is usually Hikvision SDK, not ONVIF. Select RTSP or enter the actual ONVIF web port.");return
        scheme="https" if self.secure.get() else "http"
        device={"ip":ip,"endpoint":scheme+"://"+ip+":"+str(port)+"/onvif/device_service","name":data["name"].strip() or "ONVIF device"}
        if self.device and self.device.get("kind")!="Candidate" and self.device["ip"]==ip:
            known=urlsplit(self.device["endpoint"])
            if known.scheme==scheme and (known.port or (443 if scheme=="https" else 80))==port:device["endpoint"]=self.device["endpoint"]
        self.busy=True;self.progress.start(14);self.status.config(text="Authenticating and reading ONVIF media profiles…")
        def work():
            try:self.events.put(("channels",onvif_local.profiles(device,data["username"].strip(),data["password"],self.cancel)))
            except HTTPError as e:
                detail="ONVIF HTTP "+str(e.code)+". "
                if e.code in (401,403):detail+="Check the separate ONVIF user and permissions. Do not keep retrying an incorrect password."
                elif e.code in (404,405):detail+="Check the ONVIF service port and URL."
                else:detail+="Check recorder ONVIF support and time settings."
                self.events.put(("error",detail+" Direct RTSP is available."))
            except (TimeoutError,OSError):self.events.put(("error","ONVIF connection timed out or was refused. Verify the service port and routing. Try Direct RTSP."))
            except Exception:self.events.put(("error","ONVIF Media1 or profile access failed. Verify ONVIF permissions, clock and support, or try Direct RTSP."))
        threading.Thread(target=work,daemon=True).start()
    def channels(self):
        self.clear();self.screen="channels";self.steps.config(text="ADD DEVICE  /  LIVE PREVIEW & CHANNEL SELECTION")
        tk.Label(self.content,text="Preview and select channels",bg=BG,fg=WHITE,font=("Segoe UI",18,"bold")).pack(anchor="w",pady=(0,8))
        body=tk.Frame(self.content,bg=BG);body.pack(fill="both",expand=True)
        self.channels_tree=ttk.Treeview(body,columns=("name","resolution","source"),show="headings",selectmode="extended")
        for key,title,width in [("name","Profile / channel",160),("resolution","Resolution",90),("source","Source",95)]:self.channels_tree.heading(key,text=title);self.channels_tree.column(key,width=width)
        self.channels_tree.pack(side="left",fill="both",expand=True,padx=(0,10))
        for i,row in enumerate(self.rows):self.channels_tree.insert("","end",iid=str(i),values=(row["name"],row["resolution"],row["source"][:36]))
        self.preview_box=tk.Frame(body,bg="#101113",width=420);self.preview_box.pack(side="right",fill="both",expand=True);self.preview_box.pack_propagate(False)
        self.preview_label=tk.Label(self.preview_box,text="Select one profile and click Preview",bg="#101113",fg=WHITE,wraplength=320);self.preview_label.pack(fill="both",expand=True)
        self.preview_status=tk.Label(self.preview_box,text="",bg=PANEL,fg=GOLD);self.preview_status.pack(fill="x")
        self.channels_tree.bind("<Double-Button-1>",lambda _:self.start_preview())
        self.action("Back",self.show_scan,side="left");self.action("Select all",lambda:self.channels_tree.selection_set(self.channels_tree.get_children()),side="left");self.action("Preview",self.start_preview);self.action("Add selected",self.add,True)
        self.status.config(text="Select one or more profiles (Ctrl/Shift). Preview at least one live stream before adding. Profiles can represent different qualities of the same camera.")
    def start_preview(self):
        selected=self.channels_tree.selection()
        if not selected:self.status.config(text="Select a channel to preview.");return
        self.stop_preview();self.preview_index=int(selected[0]);self.preview=Stream(self.rows[self.preview_index]["url"],(640,360));self.preview_status.config(text="Connecting…")
    def stop_preview(self):
        if self.preview:self.preview.stop.set();self.preview=None
    def add(self):
        selected=[int(x) for x in self.channels_tree.selection()]
        if not selected:self.status.config(text="Select the channels to add.");return
        if not self.verified:self.status.config(text="Preview a live stream before adding.");return
        if not set(selected).issubset(self.verified):
            if not messagebox.askyesno("Add channels","Some selected profiles have not been individually previewed. Add them anyway?",parent=self.win):return
        old=self.app.devices.copy();seen={d["url"] for d in old};added=0
        for i in selected:
            row=self.rows[i]
            if row["url"] in seen:continue
            record={k:v for k,v in row.items() if k not in ("resolution",)}
            if not self.import_group:record["group"]=""
            self.app.devices.append(record);seen.add(row["url"]);added+=1
        if not added:self.status.config(text="Selected profiles are already saved.");return
        if self.app.persist(old):
            self.app.refresh();self.app.start_grid()
            if self.add_another:
                self.rows=[];self.verified=set();self.credentials(None);self.status.config(text=str(added)+" channels saved. Enter the next device.")
            else:
                self.close();messagebox.showinfo("Devices added",str(added)+" camera profiles saved securely.",parent=self.app.root)
    def poll(self):
        if self.closed:return
        try:
            kind,result=self.events.get_nowait()
            if kind=="progress":self.status.config(text=result)
            elif kind=="adapters":
                self.adapter_loading=False;self.adapters=result;self.adapter_index=0
                if hasattr(self,"adapter_choice") and self.adapter_choice.winfo_exists():
                    self.populate_adapters()
                    if self.adapters and self.auto_refresh and not self.app.smoke:self.scan(automatic=True)
            elif kind=="scan":
                self.busy=False;self.progress.stop()
                if self.refreshing:
                    remembered={d["ip"]:d for d in self.found if not d.get("status","").startswith(("ONVIF discovered","SADP discovered"))};remembered.update({d["ip"]:d for d in result});self.found=list(remembered.values())
                else:self.found=result
                self.refreshing=False;self.refresh_online();confirmed=sum(d.get("status","").startswith(("ONVIF discovered","SADP discovered")) for d in self.found);result=self.found
                self.status.config(text=f"{confirmed} ONVIF/SADP device(s), {len(result)-confirmed} unverified CCTV candidate(s)." if result else "No device found. Verify NVR IP/subnet, Wi-Fi isolation, ONVIF and firewall. Manual IP is available.")
            elif kind=="ipcheck":
                self.busy=False;self.progress.stop();ip,rows=result
                if rows:
                    known=next((d for d in self.found if d["ip"]==ip and d.get("status","").startswith(("ONVIF discovered","SADP discovered"))),None)
                    if not known:self.found=[d for d in self.found if d["ip"]!=ip]+rows
                    self.refresh_online();self.status.config(text="Device service reachable at "+ip+". Select the row to connect. Device type is not verified.")
                else:self.status.config(text="No tested CCTV/web service reachable at "+ip+". Check routing, firewall, actual device address and service ports.")
            elif kind=="rtspports":
                self.busy=False;self.progress.stop();key,ports=result
                if ports:
                    from tkinter import simpledialog
                    selection=simpledialog.askinteger("Select RTSP video port","RTSP service confirmed on "+", ".join(map(str,ports))+". Choose a reported port:",initialvalue=ports[0],minvalue=1,maxvalue=65535,parent=self.win)
                    if selection in ports:
                        self.entries[key].delete(0,"end");self.entries[key].insert(0,str(selection));self.status.config(text="RTSP port "+str(selection)+" selected. Preview to verify login and video.")
                    else:self.status.config(text="No port changed.")
                else:self.status.config(text="No standard RTSP response on the configured port, 554, 10554 or 8554. Verify NVR configuration.")
            elif kind=="connecttest":
                self.busy=False;self.progress.stop();ports,reachable=result
                self.status.config(text="; ".join(str(p)+(": reachable" if p in reachable else ": not reachable") for p in ports)+". "+("Port access verified only; connect and preview to test login/video." if len(reachable)==len(ports) else "Check the configured service, firewall and LAN/VPN route."))
            elif kind=="sdkchannels":
                self.busy=False;self.progress.stop();self.rows,count=result;self.verified=set();self.channels()
                self.status.config(text="SDK login successful. "+str(count)+" reported channel slots; select and preview RTSP video to verify active cameras.")
            elif kind=="channels":
                self.busy=False;self.progress.stop();self.rows=result;self.verified=set()
                if self.rows:self.channels()
                else:self.status.config(text="No supported RTSP profiles returned. Use Manual RTSP if needed.")
            else:self.busy=False;self.progress.stop();self.status.config(text=result)
        except queue.Empty:pass
        if self.preview:
            self.preview_status.config(text=self.preview.status)
            try:
                frame=self.preview.frames.get_nowait()
                if self.preview.status=="Live":
                    self.verified.add(self.preview_index);im=Image.fromarray(frame);im.thumbnail((max(1,self.preview_label.winfo_width()),max(1,self.preview_label.winfo_height())));photo=ImageTk.PhotoImage(im,master=self.win);self.preview_label.config(image=photo,text="");self.preview_label.image=photo
            except queue.Empty:pass
            if self.preview.status!="Live":self.preview_label.config(image="",text=self.preview.status);self.preview_label.image=None
        if self.screen=="manager" and self.auto_refresh and not self.busy and not self.adapter_loading and not self.app.smoke and time.monotonic()>=self.next_refresh:
            self.next_refresh=time.monotonic()+60;self.scan(automatic=True)
        self.timer=self.win.after(100,self.poll)
    def close(self):
        if self.closed:return
        self.closed=True;self.cancel.set();self.stop_preview()
        try:self.win.after_cancel(self.timer)
        except (tk.TclError,AttributeError):pass
        self.win.destroy();self.rows=[];self.found=[];self.app.discovery=None

class App:
    def __init__(self,root,smoke=False,session=None,on_logout=None,updater=None):
        if not smoke and session is None:raise ValueError("Customer authentication required")
        self.root=root;self.session=session;self.on_logout=on_logout;self.updater=updater;self.closed=False;self.smoke=smoke;self.auth_events=queue.Queue();self.auth_checking=False;self.next_auth=time.monotonic()+45;self.store=session.store if session else STORE
        root.title("JAPZ Vision Pro | Windows "+VERSION);root.geometry("1480x860");root.minsize(1120,680);root.configure(bg=BG)
        self.devices=[];self.storage_ok=True;self.discovery=None
        if not smoke:
            try:
                if not self.store.exists() and STORE.exists():
                    if messagebox.askyesno("Import existing cameras","An older local camera library exists in this Windows profile. Import a copy into the signed-in account only if you are authorized to access these cameras?",parent=root):save(load(STORE),self.store)
                self.devices=load(self.store)
            except Exception:self.storage_ok=False;messagebox.showerror("Secure storage","Could not read encrypted devices. No data will be overwritten.")
        self.workers=[];self.tiles=[];self.full=False;self.snapshots=0;self.started_at=time.monotonic();self.update_queue=queue.Queue();self.checking=False;self.override=None;self.paused=False
        self.view_path=self.store.with_name("view.json");self.view=view_defaults() if smoke else read_view(self.view_path)
        self.count=self.view["count"];self.page=self.view["page"];self.quality=self.view["quality"];self.rotate=self.view["rotate"];self.awake=self.view["awake"];self.next_rotate=time.monotonic()+max(1,self.rotate);self.events=deque(maxlen=500);self.stream_state={};self.selected_stream=None
        if self.awake and not smoke and not keep_awake(True):self.awake=False
        style=ttk.Style(root);style.theme_use("clam")
        style.configure("TButton",padding=(10,8),background="#282623",foreground=WHITE,borderwidth=0,relief="flat",font=("Segoe UI",10))
        style.map("TButton",background=[("active","#403a30"),("disabled","#18212c")],foreground=[("disabled",MUTED)])
        style.configure("Gold.TButton",background=GOLD,foreground=BG,font=("Segoe UI",10,"bold"))
        style.map("Gold.TButton",background=[("active","#f9df96")])
        style.configure("Selected.TButton",background="#5a4929",foreground=GOLD,font=("Segoe UI",10,"bold"))
        style.configure("Devices.Treeview",background="#101113",fieldbackground="#101113",foreground=WHITE,rowheight=25,borderwidth=0,font=("Segoe UI",10))
        style.map("Devices.Treeview",background=[("selected","#554125")],foreground=[("selected",GOLD)])
        self.top=tk.Frame(root,bg="#0e1012",highlightbackground="#85672d",highlightthickness=1);self.top.pack(fill="x",padx=8,pady=(8,5))
        identity=tk.Frame(self.top,bg="#0e1012");identity.pack(side="left",padx=14,pady=6)
        brand_label(identity,70,"#0e1012").pack(side="left",padx=(0,12))
        brand=tk.Frame(identity,bg="#0e1012");brand.pack(side="left")
        line=tk.Frame(brand,bg="#0e1012");line.pack(anchor="w")
        tk.Label(line,text="JAPZ",fg=WHITE,bg="#0e1012",font=("Segoe UI",24,"bold italic")).pack(side="left")
        tk.Label(line,text=" Vision Pro",fg=GOLD,bg="#0e1012",font=("Segoe UI",24,"bold italic")).pack(side="left")
        tk.Label(brand,text="Professional Video Monitoring",fg=WHITE,bg="#0e1012",font=("Segoe UI",10,"italic")).pack(anchor="w")
        self.clock=tk.Label(self.top,bg="#0e1012",fg=WHITE,font=("Segoe UI",10));self.clock.pack(side="right",padx=12)
        ttk.Button(self.top,text="Sign out",command=self.close).pack(side="right",padx=8)
        account=tk.Frame(self.top,bg="#0e1012");account.pack(side="right",padx=6)
        tk.Label(account,text=("Customer"),bg="#0e1012",fg=WHITE,font=("Segoe UI",11,"bold")).pack(anchor="w")
        tk.Label(account,text="Customer workspace",bg="#0e1012",fg=GOLD,font=("Segoe UI",9)).pack(anchor="w")
        self.nav=tk.Frame(root,bg="#141416",highlightbackground="#85672d",highlightthickness=1);self.nav.pack(fill="x",padx=8,pady=(0,6))
        for n,(label,fn) in enumerate([("Live view",self.reconnect_live),("Device management",self.edit),("Playback",self.replay),("Events",self.show_events),("Monitoring settings",self.monitor_settings),("Updates",lambda:self.check_updates(True))]):
            self.nav.columnconfigure(n,weight=1)
            ttk.Button(self.nav,text=label,style="Gold.TButton" if n==0 else "TButton",command=fn).grid(row=0,column=n,sticky="ew",padx=4,pady=4)
        self.body=tk.Frame(root,bg=BG);self.body.pack(fill="both",expand=True,padx=8,pady=(0,6))
        self.sidebar=tk.Frame(self.body,bg=PANEL,width=245,highlightbackground="#79602d",highlightthickness=1);self.sidebar.pack(side="left",fill="y",padx=(0,12));self.sidebar.pack_propagate(False)
        tk.Label(self.sidebar,text="Device manager",fg=WHITE,bg=PANEL,font=("Segoe UI",17,"bold")).pack(anchor="w",padx=16,pady=(18,2))
        self.library_count=tk.Label(self.sidebar,bg=PANEL,fg=MUTED,font=("Segoe UI",10));self.library_count.pack(anchor="w",padx=16,pady=(0,12))
        ttk.Button(self.sidebar,text="+  Device management",style="Gold.TButton",command=self.edit).pack(fill="x",padx=14,pady=(0,10))
        tk.Label(self.sidebar,text="SEARCH DEVICES",bg=PANEL,fg=MUTED,font=("Segoe UI",9,"bold")).pack(anchor="w",padx=16)
        self.search=tk.StringVar();self.search.trace_add("write",lambda *_:self.refresh())
        entry=tk.Entry(self.sidebar,textvariable=self.search,bg=BG,fg=WHITE,insertbackground=WHITE,relief="flat",font=("Segoe UI",11),highlightthickness=1,highlightbackground=LINE,highlightcolor=GOLD)
        entry.pack(fill="x",ipady=7,padx=14,pady=(5,10))
        library=tk.Frame(self.sidebar,bg=BG);library.pack(fill="both",expand=True,padx=14,pady=(0,10))
        scroll=ttk.Scrollbar(library,orient="vertical");scroll.pack(side="right",fill="y")
        self.listbox=ttk.Treeview(library,show="tree",selectmode="browse",style="Devices.Treeview",yscrollcommand=scroll.set)
        self.listbox.column("#0",width=190,minwidth=60,stretch=True)
        self.listbox.pack(side="left",fill="both",expand=True,padx=3,pady=5);scroll.config(command=self.listbox.yview)
        self.listbox.bind("<Double-Button-1>",lambda _:self.watch());self.listbox.bind("<<TreeviewSelect>>",lambda _:self.selection_changed())
        self.empty_library=tk.Label(library,text="No devices yet\nAdd your first camera",bg=BG,fg=MUTED,font=("Segoe UI",11),justify="center")
        self.action_buttons=[]
        actions=tk.Frame(self.sidebar,bg=PANEL);actions.pack(fill="x",padx=12,pady=(0,10))
        for idx,(label,fn) in enumerate([("Live view",self.watch),("Edit",self.edit_selected),("Remove",self.remove)]):
            b=ttk.Button(actions,text=label,command=fn);b.grid(row=0,column=idx,sticky="ew",padx=2);actions.columnconfigure(idx,weight=1);self.action_buttons.append(b)
        ttk.Button(self.sidebar,text="Recording playback",command=self.replay).pack(fill="x",padx=14,pady=(0,8))
        statusbox=tk.Frame(self.sidebar,bg="#101113",highlightbackground="#80632d",highlightthickness=1);statusbox.pack(fill="x",padx=10,pady=(0,10))
        tk.Label(statusbox,text="Device status",bg="#101113",fg=GOLD,font=("Segoe UI",12,"bold")).pack(anchor="w",padx=9,pady=(8,4))
        self.device_status=tk.Label(statusbox,bg="#101113",fg=WHITE,justify="left",font=("Segoe UI",10));self.device_status.pack(anchor="w",padx=9,pady=(0,8))
        tk.Label(self.sidebar,text="Encrypted local device storage",bg=PANEL,fg=MUTED,font=("Segoe UI",9)).pack(pady=(0,8))
        self.inspector=tk.Frame(self.body,bg=PANEL,width=208,highlightbackground="#79602d",highlightthickness=1);self.inspector.pack(side="right",fill="y",padx=(6,0));self.inspector.pack_propagate(False)
        tk.Label(self.inspector,text="Camera controls",bg=PANEL,fg=GOLD,font=("Segoe UI",13,"bold")).pack(anchor="w",padx=12,pady=(12,6))
        self.selected_info=tk.Label(self.inspector,text="Select a live camera",bg="#101113",fg=WHITE,wraplength=180,justify="left",padx=10,pady=12);self.selected_info.pack(fill="x",padx=10,pady=6)
        for label,fn in [("Capture snapshot",self.snapshot_selected),("Enlarge selected",self.watch_selected_stream),("Reconnect all",self.reconnect),("Stop monitoring",self.pause_grid),("Playback URL",self.replay),("Connection events",self.show_events),("Monitoring settings",self.monitor_settings)]:
            ttk.Button(self.inspector,text=label,command=fn).pack(fill="x",padx=10,pady=3)
        tk.Label(self.inspector,text="PTZ / NVR controls",bg=PANEL,fg=GOLD,font=("Segoe UI",11,"bold")).pack(anchor="w",padx=12,pady=(14,4))
        tk.Label(self.inspector,text="Device-specific control is not yet supported in the Windows RTSP client.",bg=PANEL,fg=MUTED,wraplength=180,justify="left").pack(anchor="w",padx=12)
        self.right=tk.Frame(self.body,bg=BG);self.right.pack(side="left",fill="both",expand=True)
        self.heading=tk.Frame(self.right,bg=BG);self.heading.pack(fill="x",pady=(2,12))
        ht=tk.Frame(self.heading,bg=BG);ht.pack(side="left")
        tk.Label(ht,text="Live monitoring",font=("Segoe UI",18,"bold"),fg=WHITE,bg=BG).pack(anchor="w")
        tk.Label(ht,text="Monitor your authorized camera streams",font=("Segoe UI",10),fg=MUTED,bg=BG).pack(anchor="w")
        self.stats=tk.Label(self.heading,bg=PANEL,fg=LIVE,font=("Segoe UI",11,"bold"),padx=14,pady=12);self.stats.pack(side="right")
        self.toolbar=tk.Frame(self.right,bg=PANEL);self.toolbar.pack(fill="x",pady=(0,8))
        layouts=tk.Frame(self.toolbar,bg=PANEL);layouts.pack(side="left",padx=8,pady=8)
        self.layout_buttons={}
        for n in LAYOUTS:
            b=ttk.Button(layouts,text=str(n),width=3,command=lambda n=n:self.layout(n));b.pack(side="left",padx=1);self.layout_buttons[n]=b
        self.quality_choice=tk.StringVar(value=self.quality)
        quality=ttk.Combobox(self.toolbar,textvariable=self.quality_choice,values=("auto","main","sub"),state="readonly",width=6);quality.pack(side="right",padx=6,pady=8)
        quality.bind("<<ComboboxSelected>>",lambda _:self.change_quality())
        self.controls=tk.Frame(self.right,bg=BG);self.controls.pack(fill="x",pady=(0,8))
        self.range=tk.Label(self.controls,bg=BG,fg=MUTED,font=("Segoe UI",9));self.range.pack(side="left")
        for label,fn in [("Full screen",self.toggle),("Stop",self.pause_grid),("Reconnect",self.reconnect),("Next",lambda:self.shift(1)),("Previous",lambda:self.shift(-1))]:
            ttk.Button(self.controls,text=label,command=fn).pack(side="right",padx=(4,0))
        self.grid=tk.Frame(self.right,bg=BG);self.grid.pack(fill="both",expand=True)
        self.footer=tk.Label(root,text="",bg="#15120c",fg=GOLD,font=("Segoe UI",10),anchor="w",padx=12,pady=8);self.footer.pack(fill="x",padx=8,pady=(0,6))
        self.refresh();self.start_grid();self.tick_id=root.after(100,self.tick);root.protocol("WM_DELETE_WINDOW",self.close);root.bind("<Escape>",lambda _:self.escape());root.bind("<F11>",lambda _:self.toggle())
        self.update_id=None
    def selection_changed(self):
        state="normal" if self.selected() is not None else "disabled"
        for b in self.action_buttons:b.configure(state=state)
    def edit_selected(self):
        i=self.selected()
        if i is not None:self.edit(i)
    def refresh(self):
        self.filtered=[];self.listbox.delete(*self.listbox.get_children());q=self.search.get().strip().casefold();groups={}
        for i,d in enumerate(self.devices):
            if q and q not in (d["name"]+" "+d.get("group","")).casefold():continue
            self.filtered.append(i);group=d.get("group") or "Ungrouped"
            if group not in groups:groups[group]=self.listbox.insert("","end",text=group,open=True)
            self.listbox.insert(groups[group],"end",iid="camera-"+str(i),text=d["name"])
        self.library_count.config(text=f"{len(self.devices)} saved cameras / {len(self.filtered)} shown")
        if self.filtered:self.empty_library.place_forget()
        else:self.empty_library.configure(text="No matching cameras" if q else "No devices yet\nAdd your first camera");self.empty_library.place(relx=.5,rely=.5,anchor="center")
        self.selection_changed()
    def selected(self):
        sel=self.listbox.selection();return int(sel[0][7:]) if sel and sel[0].startswith("camera-") else None
    def persist(self,old):
        try: save(self.devices,self.store);return True
        except Exception: self.devices=old;messagebox.showerror("Save failed","Secure storage unavailable.");return False
    def edit(self,index=None,manual=False):
        if not self.storage_ok: return
        if index is None and not manual:
            if self.discovery and not self.discovery.closed:self.discovery.win.lift();return
            self.discovery=DiscoveryWizard(self);return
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
    def layout(self,n):
        if n not in LAYOUTS:return
        self.count=n;self.start_grid()
    def shift(self,d):
        last=max(0,((len(self.devices)-1)//self.count)*self.count);self.page=max(0,min(last,self.page+d*self.count));self.start_grid()
    def toggle(self):
        self.full=not self.full;self.root.attributes("-fullscreen",self.full)
        if self.full:self.top.pack_forget();self.nav.pack_forget();self.sidebar.pack_forget();self.inspector.pack_forget();self.heading.pack_forget();self.toolbar.pack_forget()
        else:self.top.pack(fill="x",padx=8,pady=(8,5),before=self.body);self.nav.pack(fill="x",padx=8,pady=(0,6),before=self.body);self.sidebar.pack(side="left",fill="y",padx=(0,6),before=self.right);self.inspector.pack(side="right",fill="y",padx=(6,0),before=self.right);self.heading.pack(fill="x",pady=(2,12),before=self.controls);self.toolbar.pack(fill="x",pady=(0,8),before=self.controls)
    def escape(self):
        if self.full:self.toggle()
    def stop(self):
        for w in self.workers:w.stop.set()
        self.workers=[];self.tiles=[];self.stream_state={};self.selected_stream=None
        for x in self.grid.winfo_children():x.destroy()
    def replay(self):
        from tkinter import simpledialog
        url=simpledialog.askstring("Recording playback","Enter a recorder-supplied RTSP playback URL",show="*",parent=self.root)
        if not url:return
        if not valid_rtsp(url):messagebox.showerror("Invalid URL","A valid RTSP playback URL is required.");return
        self.start_grid([{"name":"Recorder playback","url":url}])
    def reconnect_live(self):
        self.start_grid()
    def change_quality(self):
        self.quality=self.quality_choice.get();self.start_grid(self.override,paused=self.paused)
    def snapshot_selected(self):
        if self.selected_stream is None:messagebox.showinfo("Snapshot","Select a live camera tile first.",parent=self.root);return
        self.snapshot(self.selected_stream)
    def watch_selected_stream(self):
        if self.selected_stream is None:messagebox.showinfo("Live view","Select a live camera tile first.",parent=self.root);return
        for k,w in enumerate(self.workers):
            if w is self.selected_stream:
                if self.override is None:self.focus_camera(self.page+k)
                return
    def reconnect(self):
        self.start_grid(self.override)
    def pause_grid(self):
        self.start_grid(self.override,paused=True)
    def start_grid(self,override=None,paused=False):
        self.stop();self.override=override;self.paused=paused;items=self.devices if override is None else override
        if override is not None:self.count=1;self.page=0
        self.page=max(0,min(self.page,max(0,len(items)-1)));n=int(self.count**0.5)
        for k,b in self.layout_buttons.items():b.configure(style="Selected.TButton" if k==self.count else "TButton")
        for i in range(8):
            self.grid.grid_rowconfigure(i,weight=1 if i<n else 0,uniform="rows" if i<n else "")
            self.grid.grid_columnconfigure(i,weight=1 if i<n else 0,uniform="cols" if i<n else "")
        for k in range(self.count):
            panel=tk.Frame(self.grid,bg=PANEL,highlightthickness=1,highlightbackground=LINE)
            panel.grid(row=k//n,column=k%n,sticky="nsew",padx=4,pady=4);panel.pack_propagate(False)
            idx=self.page+k;d=items[idx] if idx<len(items) else None
            bar=tk.Frame(panel,bg=PANEL);bar.pack(fill="x")
            tk.Label(bar,text=f"CH {idx+1:02d}",bg=PANEL,fg=GOLD,font=("Segoe UI",8 if self.count>16 else 9,"bold")).pack(side="left",padx=3 if self.count>16 else 8,pady=4)
            status=tk.Label(bar,text="STOPPED" if paused else "CONNECTING" if d else "READY",bg=PANEL,fg=MUTED,font=("Segoe UI",8 if self.count>16 else 9));status.pack(side="right",padx=3)
            tk.Label(bar,text=d["name"] if d else "Unassigned",fg=WHITE if d else MUTED,bg=PANEL,font=("Segoe UI",10,"bold")).pack(side="left")
            if not d or paused:
                empty=tk.Frame(panel,bg="#101010");empty.pack(fill="both",expand=True,padx=1,pady=(0,1))
                center=tk.Frame(empty,bg="#101010");center.place(relx=.5,rely=.5,anchor="center")
                tk.Label(center,text="▣",fg="#53657a",bg="#101010",font=("Segoe UI Symbol",24)).pack()
                tk.Label(center,text="Monitoring paused" if paused and d else "No camera assigned",fg=MUTED,bg="#101010",font=("Segoe UI",10)).pack(pady=4)
                if self.count<=4 and not d:ttk.Button(center,text="+ Add camera",command=self.edit).pack(pady=6)
                if self.count<=4 and paused and d:ttk.Button(center,text="Resume",command=self.reconnect).pack(pady=6)
                continue
            image=tk.Label(panel,bg="#080808",text="Connecting to camera…",fg=MUTED,compound="center");image.pack(fill="both",expand=True)
            url=d["url"] if self.quality=="main" or (self.quality=="auto" and self.count==1) else (d.get("sub") or d["url"])
            size=(320,180) if self.count>16 else (640,360) if self.count>4 else (1280,720)
            w=Stream(url,size,min(k*.12,8));self.workers.append(w);self.tiles.append((w,image,status));self.stream_state[w]=("Connecting",d["name"])
            image.bind("<Button-1>",lambda _,w=w,panel=panel:self.select_stream(w,panel))
            image.bind("<Button-3>",lambda _,w=w:self.snapshot(w))
            if override is None:image.bind("<Double-Button-1>",lambda _,idx=idx:self.focus_camera(idx))
        self.range.config(text=f"{len(items)} cameras / {self.count} CH / {self.quality.upper()}");self.quality_choice.set(self.quality)
        self.next_rotate=time.monotonic()+max(1,self.rotate)
        if override is None and not paused:self.save_view()
        self.footer.config(text="F11 Full screen   •   Double-click camera to enlarge   •   Right-click live view for snapshot   •   V"+VERSION)
    def select_stream(self,w,panel):
        self.selected_stream=w
        for tile in self.grid.winfo_children():tile.config(highlightbackground=GOLD if tile==panel else LINE)
    def save_view(self):
        if self.smoke:return
        try:write_view(self.view_path,{"count":self.count,"page":self.page,"quality":self.quality,"rotate":self.rotate,"awake":self.awake})
        except Exception:pass
    def monitor_settings(self):
        win=tk.Toplevel(self.root);win.title("Live monitoring settings");win.geometry("460x350");win.configure(bg=PANEL);win.transient(self.root);win.grab_set()
        tk.Label(win,text="24/7 live monitoring",bg=PANEL,fg=GOLD,font=("Segoe UI",18,"bold")).pack(pady=14)
        q=tk.StringVar(value=self.quality);r=tk.StringVar(value=str(self.rotate));a=tk.BooleanVar(value=self.awake)
        for label,var,values in [("Stream quality",q,("auto","main","sub")),("Auto-switch page (seconds; 0 = off)",r,("0","10","30","60"))]:
            tk.Label(win,text=label,bg=PANEL,fg=WHITE).pack(anchor="w",padx=20,pady=(8,2));ttk.Combobox(win,textvariable=var,values=values,state="readonly").pack(fill="x",padx=20)
        tk.Checkbutton(win,text="Prevent Windows sleep during monitoring",variable=a,bg=PANEL,fg=WHITE,selectcolor=BG,activebackground=PANEL,activeforeground=WHITE).pack(anchor="w",padx=20,pady=12)
        tk.Label(win,text="Requires a valid account session and reachable cameras.",bg=PANEL,fg=MUTED,wraplength=400).pack()
        def apply():
            self.quality=q.get();self.rotate=int(r.get());self.awake=a.get()
            if not self.smoke and not keep_awake(self.awake):self.awake=False;messagebox.showwarning("Power settings","Windows sleep override unavailable.",parent=win)
            win.destroy();self.save_view();self.start_grid(self.override,paused=self.paused)
        ttk.Button(win,text="Apply settings",style="Gold.TButton",command=apply).pack(pady=12)
    def show_events(self):
        win=tk.Toplevel(self.root);win.title("Connection events");win.geometry("680x460");win.configure(bg=PANEL)
        tk.Label(win,text="Live connection history (current session)",bg=PANEL,fg=GOLD,font=("Segoe UI",16,"bold")).pack(pady=10)
        table=ttk.Treeview(win,columns=("time","camera","status"),show="headings")
        for k,width in (("time",160),("camera",230),("status",220)):table.heading(k,text=k.title());table.column(k,width=width)
        table.pack(fill="both",expand=True,padx=10,pady=10)
        for event in reversed(self.events):table.insert("","end",values=event)
        ttk.Button(win,text="Close",command=win.destroy).pack(pady=8)
    def focus_camera(self,idx):
        self.count=1;self.page=idx;self.start_grid()
    def snapshot(self,w):
        frame=w.latest
        if frame is None:messagebox.showinfo("Snapshot","No frame available.");return
        path=filedialog.asksaveasfilename(defaultextension=".png",filetypes=[("PNG image","*.png")],initialfile="JAPZ_"+time.strftime("%Y%m%d_%H%M%S")+".png")
        if path:
            try:Image.fromarray(frame).save(path);self.snapshots+=1
            except Exception:messagebox.showerror("Snapshot","Unable to save image.")
    def check_updates(self,manual=False):
        if self.updater:self.updater.check(manual);return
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
        if self.closed:return
        if self.session and not self.smoke:
            try:
                valid=self.auth_events.get_nowait();self.auth_checking=False
                if not valid:self.close("Account session unavailable. Please sign in again.");return
            except queue.Empty:pass
            if not self.auth_checking and time.monotonic()>=self.next_auth:
                self.auth_checking=True;self.next_auth=time.monotonic()+60
                def validate():
                    try:self.session.check();self.auth_events.put(True)
                    except Exception:self.auth_events.put(False)
                threading.Thread(target=validate,daemon=True).start()
        self.clock.config(text=time.strftime("%d %b %Y  |  %H:%M:%S"))
        live=sum(w.status=="Live" for w in self.workers);self.stats.config(text=f"{live} LIVE  /  {len(self.workers)-live} RETRY")
        self.device_status.config(text=f"Saved cameras   {len(self.devices)}\nLive on this page   {live}\nOther streams   {len(self.workers)-live}")
        w=self.selected_stream
        self.selected_info.config(text=(self.stream_state.get(w,("","Camera"))[1]+"\n"+w.status+"\n"+str(w.size[0])+" × "+str(w.size[1])+"  /  "+str(round(w.fps,1))+" fps") if w else "Select a live camera tile")
        minutes=int((time.monotonic()-self.started_at)//60);awake="On" if self.awake else "Off"
        self.footer.config(text=f"Snapshots: {self.snapshots}     |     Active streams: {live}/{len(self.workers)}     |     Auto reconnect: On     |     Sleep prevention: {awake}     |     Session uptime: {minutes//60}h {minutes%60}m     |     V{VERSION}")
        if self.rotate and not self.paused and self.override is None and len(self.devices)>self.count and time.monotonic()>=self.next_rotate:
            self.page=0 if self.page+self.count>=len(self.devices) else self.page+self.count;self.start_grid()
        try:
            manual,result=self.update_queue.get_nowait();self.update_result(manual,result)
        except queue.Empty:pass
        for w,label,status in self.tiles:
            previous,name=self.stream_state.get(w,("", "Camera"))
            if previous!=w.status:self.events.append((time.strftime("%Y-%m-%d %H:%M:%S"),name,w.status));self.stream_state[w]=(w.status,name)
            detail=f"{w.size[0]}x{w.size[1]} / {w.fps:.0f} fps" if w.status=="Live" and self.count<=4 else w.status.upper()
            status.config(text=detail,fg=LIVE if w.status=="Live" else MUTED)
            if w.status!="Live":label.configure(text=w.status,image="");label.image=None
            try:
                frame=w.frames.get_nowait()
                if w.status!="Live":continue
                img=Image.fromarray(frame);img.thumbnail((max(1,label.winfo_width()),max(1,label.winfo_height())));photo=ImageTk.PhotoImage(img);label.configure(image=photo,text="");label.image=photo
            except queue.Empty:pass
        self.tick_id=self.root.after(100,self.tick)
    def close(self,reason=""):
        if self.closed:return
        self.closed=True
        if self.discovery:self.discovery.close()
        if not self.smoke:keep_awake(False)
        self.stop()
        for aid in (self.tick_id,self.update_id):
            if aid is not None:
                try:self.root.after_cancel(aid)
                except tk.TclError:pass
        self.root.destroy()
        if self.on_logout:self.on_logout(reason)
if __name__=="__main__":
    if len(sys.argv)==4 and sys.argv[1]=="--apply-update":
        try:apply_update(sys.argv[2],sys.argv[3])
        except Exception as e:
            update_log("Replacement failed: "+type(e).__name__+" "+str(e))
            root=tk.Tk();root.withdraw();messagebox.showerror("JAPZ update","Automatic replacement failed. Details: "+str(ROOT/"update.log"));root.destroy();sys.exit(1)
        sys.exit(0)
    root=tk.Tk()
    if "--smoke-test" in sys.argv:
        login=Login(root,smoke=True);root.update();assert login.dashboard is None
        root.update_idletasks();assert login.login_background.size==(1100,700)
        login.login_layout();root.update_idletasks()
        assert login.login_viewport.winfo_width()>200
        assert abs(login.login_card.winfo_width()-min(420,login.login_viewport.winfo_width()-66))<=2
        assert abs(login.login_card.winfo_rootx()+login.login_card.winfo_width()/2-(login.login_viewport.winfo_rootx()+login.login_viewport.winfo_width()/2))<=2
        assert root.winfo_width()<=1040 and root.winfo_height()<=640
        root.geometry("1600x900");root.update();root.update_idletasks();login.login_layout();root.update_idletasks()
        assert abs(login.login_card.winfo_width()-min(420,login.login_viewport.winfo_width()-66))<=2
        for mode,fields in (("forgot",{"email"}),("reset",{"email","code","password","password_confirm"}),("register",{"name","email","password","password_confirm"}),("resend",{"email"}),("login",{"email","password"})):
            login.switch(mode);root.update();root.update_idletasks();login.login_layout();root.update_idletasks()
            assert set(login.fields)==fields
            assert login.panel_photo is not None
            if "password" in fields:assert login.fields["password"].cget("show")=="•"
        assert login.fields["email"].get()==""
        assert not login.secret_var.get() and login.fields["password"].get()==""
        login.secret_check.invoke();assert login.secret_var.get() and login.remember_var.get()
        login.remember_check.invoke();assert not login.secret_var.get()
        import tempfile
        with tempfile.TemporaryDirectory() as tmpdir:
            p=Path(tmpdir)/"test.dpapi";sample="Test-only!Password-123"
            assert store_password("test@example.invalid",sample,True,p)
            assert sample.encode() not in p.read_bytes()
            assert saved_password("TEST@example.invalid",p)==sample
            assert saved_password("other@example.invalid",p)==""
            assert store_password("","",False,p) and not p.exists()
        try:Session({"token":"a"*64,"user":{"id":1,"email":"test@example.invalid","role":"admin","enabled":1}});raise AssertionError("Admin accepted")
        except ValueError:pass
        session=Session({"token":"a"*64,"user":{"id":1,"email":"test@example.invalid","role":"customer","enabled":1}})
        login.open_dashboard(session);app=login.dashboard;root.update_idletasks()
        for n in LAYOUTS:
            app.layout(n);root.update_idletasks();assert len(app.grid.winfo_children())==n
        app.search.set("no-match");root.update_idletasks();assert not app.filtered
        app.search.set("");app.pause_grid();assert len(app.grid.winfo_children())==64
        app.toggle();root.update_idletasks();assert app.full
        app.toggle();root.update_idletasks();assert not app.full
        assert version_tuple("windows-v10.25")==version_tuple(VERSION)
        gateway=own_server_profiles("10.66.0.1",64,"japzviewer","abcdefghijklmnop","Office")
        assert len(gateway)==64 and gateway[63]["url"].endswith("/ch64/main") and gateway[0]["sub"].endswith("/ch1/sub")
        assert urlsplit(gateway[0]["sub"]).username=="japzviewer"
        sample=b"<ProbeMatch><Uuid>test</Uuid><Types>inquiry</Types><IPv4Address>10.0.0.2</IPv4Address><DeviceDescription>Test NVR</DeviceDescription><Activated>true</Activated><DigitalChannelNum>64</DigitalChannelNum></ProbeMatch>"
        assert onvif_local.sadp_response(sample,"10.0.0.2","test")["count"]==64
        assert onvif_local.sadp_response(sample,"10.0.0.3","test") is None
        info=hik_sdk.DeviceInfo();info.analog=4;info.ip_low=16;assert hik_sdk.channel_counts(info)==(4,16)
        assert checksum_from_text("\ufeff"+ "a"*64+"  "+UPDATE_ASSET)=="a"*64
        assert onvif_local.local_ip("192.168.1.20")=="192.168.1.20"
        assert onvif_local.local_ip("8.8.8.8") is None
        assert onvif_local.stream_url("rtsp://192.168.1.20:554/live","192.168.1.20","user","p@ss").endswith("user:p%40ss@192.168.1.20:554/live")
        app.edit();root.update_idletasks();assert app.discovery is not None
        manager=app.discovery;assert manager.saved_tree.winfo_exists() and manager.tree.winfo_exists()
        manager.found=[{"ip":"192.168.1.20","name":"Test recorder","endpoint":"http://192.168.1.20/onvif/device_service","status":"ONVIF discovered","hardware":"Test"}];manager.refresh_online();assert len(manager.tree.get_children())==1
        manager.credentials(None);root.update_idletasks();manager.method.current(1);manager.change_method();assert manager.entries["port"].get()=="554";manager.method.current(3);manager.change_method();assert manager.entries["port"].get()=="8000";manager.method.current(0);manager.change_method();assert manager.entries["port"].get()=="80";manager.close()
        assert manifest_candidate({"tag":"windows-v10.7","asset":UPDATE_ASSET,"sha256":"a"*64})[0]==(10,7,0)
        import tempfile
        with tempfile.TemporaryDirectory() as folder:
            target=Path(sys.executable).resolve();link=create_shortcut(target,folder)
            assert link.is_file()
            import win32com.client
            shortcut=win32com.client.Dispatch("WScript.Shell").CreateShortcut(str(link))
            assert os.path.normcase(shortcut.TargetPath)==os.path.normcase(str(target))
            # Exercise the real replacement function against harmless local fixtures.
            fixture=Path(folder)/(".japz-update-"+uuid.uuid4().hex+".exe");fixture.write_bytes(b"verified new executable fixture")
            old=Path(folder)/"test.exe";old.write_bytes(b"old executable fixture")
            saved=sys.executable
            try:
                sys.executable=str(fixture);apply_update(str(old),file_digest(fixture),restart=False);assert old.read_bytes()==fixture.read_bytes()
            finally:sys.executable=saved
        app.close();assert login.dashboard is None and login.session is None
        login.close()
    else:
        Login(root);root.mainloop()
