"""Local camera discovery and read-only ONVIF Media1 access, limited to selected connected LAN."""
import base64, datetime, hashlib, ipaddress, os, socket, time, uuid, json, subprocess
from concurrent.futures import ThreadPoolExecutor, as_completed
import urllib.request
from urllib.parse import urlsplit, urlunsplit, quote, unquote
from xml.etree import ElementTree as ET
from xml.sax.saxutils import escape

SOAP="http://www.w3.org/2003/05/soap-envelope"
DEVICE="http://www.onvif.org/ver10/device/wsdl"
MEDIA="http://www.onvif.org/ver10/media/wsdl"
SCHEMA="http://www.onvif.org/ver10/schema"
WSSE="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd"
WSU="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd"
TOKEN_BASE="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0"
MAX_XML=2*1024*1024
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):return None
def local_ip(value):
    try:
        ip=ipaddress.IPv4Address(value)
        return str(ip) if (ip.is_private or ip.is_link_local) and not (ip.is_loopback or ip.is_unspecified or ip.is_multicast or ip.is_reserved) else None
    except ValueError:return None
def safe_endpoint(value,ip):
    u=urlsplit(value)
    if u.scheme not in ("http","https") or u.hostname!=ip or not local_ip(ip) or u.username is not None or u.password is not None or u.fragment or not u.path or not (1<=(u.port or (443 if u.scheme=="https" else 80))<=65535):
        raise ValueError("Endpoint must be on the selected local device.")
    return value
def parse_xml(raw):
    if len(raw)>MAX_XML or b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper():raise ValueError("Invalid XML response")
    return ET.fromstring(raw)
def first(root,name):
    for node in root.iter():
        if node.tag.rsplit("}",1)[-1]==name:return node
    return None
def value(root,name,default=""):
    node=first(root,name)
    return (node.text or "").strip() if node is not None else default
def parse_discovery(raw,source_ip):
    if not local_ip(source_ip):return []
    try:root=parse_xml(raw)
    except Exception:return []
    results=[]
    for match in root.iter():
        if match.tag.rsplit("}",1)[-1]!="ProbeMatch":continue
        scopes=value(match,"Scopes").split()
        labels={}
        for scope in scopes:
            if scope.startswith("onvif://www.onvif.org/"):
                bits=scope.split("/",4)
                if len(bits)==5:labels.setdefault(bits[3],unquote(bits[4])[:100])
        for endpoint in value(match,"XAddrs").split():
            try:safe_endpoint(endpoint,source_ip)
            except Exception:continue
            results.append({"ip":source_ip,"endpoint":endpoint,"name":labels.get("name") or labels.get("hardware") or "ONVIF device","hardware":labels.get("hardware","Not reported"),"kind":labels.get("type","ONVIF device")})
            break
    return results
def adapters():
    """Read active Windows IPv4 interfaces without administrator privileges."""
    command = ("$ErrorActionPreference='Stop'; "
      "$up=@(Get-NetIPInterface -AddressFamily IPv4 | Where-Object {$_.ConnectionState -eq 'Connected'} | Select-Object -ExpandProperty InterfaceIndex); "
      "@(Get-NetIPAddress -AddressFamily IPv4 -AddressState Preferred | Where-Object {$up -contains $_.InterfaceIndex} | Select-Object InterfaceAlias,IPAddress,PrefixLength) | ConvertTo-Json -Compress")
    r=subprocess.run(["powershell.exe","-NoProfile","-NonInteractive","-Command",command],capture_output=True,timeout=12,creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0),check=True)
    return parse_adapters(json.loads(r.stdout.decode("utf-8-sig")))
def parse_adapters(rows):
    if isinstance(rows,dict):rows=[rows]
    result=[];seen=set()
    for row in rows or []:
        try:
            ip=local_ip(row["IPAddress"]);prefix=int(row["PrefixLength"])
            if not ip or not 1<=prefix<=32 or ip in seen:continue
            name=str(row["InterfaceAlias"])[:100];seen.add(ip)
            result.append({"ip":ip,"prefix":prefix,"name":name})
        except (ValueError,KeyError,TypeError):continue
    return sorted(result,key=lambda a:(0 if any(x in a["name"].casefold() for x in ("wi-fi","wifi","wireless","wlan")) else 1,a["name"]))
def scan_network(adapter):
    ip=ipaddress.IPv4Address(adapter["ip"]);prefix=int(adapter["prefix"])
    if not local_ip(str(ip)) or not 1<=prefix<=32:raise ValueError("Invalid interface")
    return ipaddress.IPv4Network((ip,max(24,prefix)),strict=False)
def probe_message(kind):
    types="<d:Types>"+kind+"</d:Types>" if kind else ""
    return ('<?xml version="1.0" encoding="UTF-8"?>'
      '<s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:dn="http://www.onvif.org/ver10/network/wsdl" xmlns:tds="http://www.onvif.org/ver10/device/wsdl">'
      '<s:Header><a:MessageID>urn:uuid:'+str(uuid.uuid4())+'</a:MessageID><a:To s:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To><a:Action s:mustUnderstand="true">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</a:Action></s:Header>'
      '<s:Body><d:Probe>'+types+'</d:Probe></s:Body></s:Envelope>').encode()
def multicast_discover(cancel,adapter=None,seconds=5):
    found={}
    with socket.socket(socket.AF_INET,socket.SOCK_DGRAM,socket.IPPROTO_UDP) as sock:
        sock.setsockopt(socket.IPPROTO_IP,socket.IP_MULTICAST_TTL,1)
        source=adapter["ip"] if adapter else ""
        sock.bind((source,0))
        if source:sock.setsockopt(socket.IPPROTO_IP,socket.IP_MULTICAST_IF,socket.inet_aton(source))
        sock.settimeout(.35)
        for kind in ("dn:NetworkVideoTransmitter","tds:Device",""):
            sock.sendto(probe_message(kind),("239.255.255.250",3702))
        deadline=time.monotonic()+seconds
        while not cancel.is_set() and time.monotonic()<deadline and len(found)<128:
            try:raw,peer=sock.recvfrom(65535)
            except socket.timeout:continue
            for d in parse_discovery(raw,peer[0]):
                outside=bool(adapter and ipaddress.IPv4Address(d["ip"]) not in ipaddress.IPv4Network((adapter["ip"],adapter["prefix"]),strict=False))
                d["status"]="ONVIF discovered (other subnet)" if outside else "ONVIF discovered";d["ports"]="";found.setdefault(d["ip"],d)
    return found
def sadp_response(raw,peer,request_id):
    # Discovery only, no activation, reset, cloud binding or configuration changes.
    if not local_ip(peer):return None
    try:
        root=parse_xml(raw)
        if root.tag.rsplit("}",1)[-1]!="ProbeMatch" or value(root,"Uuid").casefold()!=request_id.casefold() or value(root,"Types").casefold()!="inquiry":return None
        ip=local_ip(value(root,"IPv4Address") or value(root,"Ipv4Address"))
        if not ip or ip!=peer:return None
        model=value(root,"DeviceDescription")[:100]
        if not model:return None
        def number(key,default,maximum):
            try:n=int(value(root,key));return n if 0<n<=maximum else default
            except ValueError:return default
        port=number("HttpPort",80,65535);sdk=number("CommandPort",8000,65535)
        count=min(64,number("DigitalChannelNum",0,1024)+number("AnalogChannelNum",0,1024)) or 1
        state={"true":"Active","false":"Inactive"}.get(value(root,"Activated").lower(),"Activation unknown")
        return {"ip":ip,"name":model,"hardware":model,"endpoint":"http://"+ip+":"+str(port)+"/onvif/device_service","kind":"SADP","status":"SADP discovered · "+state,"ports":str(port)+", "+str(sdk),"sdk_port":sdk,"count":count,"activated":state}
    except Exception:return None

def sadp_discover(cancel,adapter=None,seconds=3):
    found={};request_id=str(uuid.uuid4()).upper();source=adapter["ip"] if adapter else ""
    probe=('<Probe><Uuid>'+request_id+'</Uuid><Types>inquiry</Types></Probe>').encode()
    group="239.255.255.250"
    with socket.socket(socket.AF_INET,socket.SOCK_DGRAM,socket.IPPROTO_UDP) as sock:
        sock.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1)
        sock.setsockopt(socket.IPPROTO_IP,socket.IP_MULTICAST_TTL,1)
        if source:sock.setsockopt(socket.IPPROTO_IP,socket.IP_MULTICAST_IF,socket.inet_aton(source))
        try:
            sock.bind(("",37020));sock.setsockopt(socket.IPPROTO_IP,socket.IP_ADD_MEMBERSHIP,socket.inet_aton(group)+socket.inet_aton(source or "0.0.0.0"))
        except OSError:
            # Some hosts reserve the discovery port; a fresh socket supports unicast replies.
            return {}
        sock.settimeout(.35);sock.sendto(probe,(group,37020))
        deadline=time.monotonic()+seconds
        while not cancel.is_set() and time.monotonic()<deadline and len(found)<128:
            try:raw,peer=sock.recvfrom(65535)
            except socket.timeout:continue
            row=sadp_response(raw,peer[0],request_id)
            if row:found[row["ip"]]=row
    return found

def candidate_ports(ip,source,cancel,ports=(554,8554,8000,37777)):
    if not local_ip(ip):raise ValueError("Private local device IP required")
    open_ports=[]
    for port in ports:
        if cancel.is_set():break
        try:
            with socket.socket(socket.AF_INET,socket.SOCK_STREAM) as sock:
                sock.settimeout(.8 if not source else .35)
                if source:sock.bind((source,0))
                if sock.connect_ex((ip,port))==0:open_ports.append(port)
        except OSError:continue
    return open_ports
def rtsp_ports(ip,preferred,cancel):
    """Confirm a protocol response, not just an open TCP port; no credentials sent."""
    if not local_ip(ip):raise ValueError("Private recorder IP required")
    results=[]
    for port in dict.fromkeys((preferred,554,10554,8554)):
        if cancel.is_set():break
        if not 1<=port<=65535:continue
        try:
            with socket.create_connection((ip,port),timeout=1.1) as conn:
                conn.settimeout(1.3)
                conn.sendall(("OPTIONS rtsp://"+ip+":"+str(port)+"/ RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: JAPZ-Vision-Pro\r\n\r\n").encode("ascii"))
                line=b""
                while len(line)<256 and b"\n" not in line:
                    block=conn.recv(256-len(line))
                    if not block:break
                    line+=block
                import re
                if re.fullmatch(rb"RTSP/1\.[01] [1-5][0-9]{2}[^\r\n]*\r?",line.split(b"\n",1)[0]):results.append(port)
        except OSError:continue
    return results

def check_device_ip(ip,cancel):
    """Check only the explicitly entered private device IP, using Windows routing."""
    ip=local_ip(ip)
    if not ip:raise ValueError("Enter the actual private NVR or camera IP.")
    ports=candidate_ports(ip,None,cancel,(80,443,554,10554,8554,8000,37777))
    if not ports:return []
    return [{"ip":ip,"endpoint":"http://"+ip+"/onvif/device_service","name":"Manually checked device","hardware":"Not verified","kind":"Candidate","status":"Reachable service; unverified","ports":", ".join(map(str,ports))}]
def discover(cancel,adapter=None,include_candidates=False,progress=None):
    found={}
    try:found=multicast_discover(cancel,adapter)
    except OSError:
        if not include_candidates:raise
    if not cancel.is_set():
        try:
            for ip,row in sadp_discover(cancel,adapter).items():
                if ip in found:
                    row["endpoint"]=found[ip]["endpoint"];row["onvif"]=True
                found[ip]=row
        except OSError:pass
    if adapter and include_candidates and not cancel.is_set():
        network=scan_network(adapter);source=adapter["ip"]
        hosts=[str(ip) for ip in network.hosts() if str(ip)!=source and local_ip(str(ip)) and str(ip) not in found]
        if progress:progress("Checking CCTV service ports on "+str(network)+" (unverified candidates)…")
        with ThreadPoolExecutor(max_workers=20) as pool:
            futures={pool.submit(candidate_ports,ip,source,cancel):ip for ip in hosts}
            for future in as_completed(futures):
                if cancel.is_set():
                    for f in futures:f.cancel()
                    break
                ip=futures[future]
                try:ports=future.result()
                except Exception:continue
                if ports:
                    found[ip]={"ip":ip,"endpoint":"http://"+ip+"/onvif/device_service","name":"Possible camera / recorder","hardware":"Not verified","kind":"Candidate","status":"CCTV port open; unverified","ports":", ".join(map(str,ports))}
    return sorted(found.values(),key=lambda d:(not d.get("status","").startswith(("ONVIF discovered","SADP discovered")),ipaddress.IPv4Address(d["ip"])))
def soap(endpoint,ip,namespace,action,body,username,password):
    safe_endpoint(endpoint,ip)
    nonce=os.urandom(20);created=datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    digest=base64.b64encode(hashlib.sha1(nonce+created.encode()+password.encode()).digest()).decode()
    auth=('<wsse:Security s:mustUnderstand="1"><wsse:UsernameToken><wsse:Username>'+escape(username)+'</wsse:Username><wsse:Password Type="'+TOKEN_BASE+'#PasswordDigest">'+digest+'</wsse:Password><wsse:Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">'+base64.b64encode(nonce).decode()+'</wsse:Nonce><wsu:Created>'+created+'</wsu:Created></wsse:UsernameToken></wsse:Security>')
    raw=('<s:Envelope xmlns:s="'+SOAP+'" xmlns:tds="'+DEVICE+'" xmlns:trt="'+MEDIA+'" xmlns:tt="'+SCHEMA+'" xmlns:wsse="'+WSSE+'" xmlns:wsu="'+WSU+'"><s:Header>'+auth+'</s:Header><s:Body>'+body+'</s:Body></s:Envelope>').encode()
    manager=urllib.request.HTTPPasswordMgrWithDefaultRealm();manager.add_password(None,endpoint,username,password)
    # No system proxy or redirect for local camera credentials; HTTP digest if requested.
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect(),urllib.request.HTTPDigestAuthHandler(manager))
    req=urllib.request.Request(endpoint,data=raw,headers={"Content-Type":'application/soap+xml; charset=utf-8; action="'+namespace+"/"+action+'"',"User-Agent":"JAPZ Vision Pro"},method="POST")
    with opener.open(req,timeout=6) as response:result=parse_xml(response.read(MAX_XML+1))
    if first(result,"Fault") is not None:raise ValueError("Camera rejected ONVIF request")
    return result
def stream_url(uri,ip,username,password):
    u=urlsplit(uri)
    # Do not follow stream URLs to a different host or accept embedded credentials from a device.
    if u.scheme!="rtsp" or u.hostname!=ip or u.fragment or u.username is not None or u.password is not None or not u.path or any(c.isspace() for c in uri):raise ValueError("Unsupported stream address")
    port=u.port or 554
    if not 1<=port<=65535:raise ValueError("Invalid RTSP port")
    return urlunsplit(("rtsp",quote(username,safe="")+":"+quote(password,safe="")+"@"+ip+":"+str(port),u.path,u.query,""))
def vendor_profiles(ip,port,brand,count,username,password):
    if not local_ip(ip) or not 1<=port<=65535 or not 1<=count<=64 or brand not in ("Hikvision","Dahua"):
        raise ValueError("Invalid recorder settings")
    rows=[]
    for ch in range(1,count+1):
        if brand=="Hikvision":
            main="/Streaming/channels/"+str(ch*100+1);sub="/Streaming/channels/"+str(ch*100+2)
        else:
            main="/cam/realmonitor?channel="+str(ch)+"&subtype=0";sub="/cam/realmonitor?channel="+str(ch)+"&subtype=1"
        base="rtsp://"+ip+":"+str(port)
        rows.append({"name":"Channel "+str(ch),"group":brand+" ("+ip+")","url":stream_url(base+main,ip,username,password),"sub":stream_url(base+sub,ip,username,password),"source":str(ch),"resolution":"Preview to verify","ip":ip,"manufacturer":brand})
    return rows
def profiles(device,username,password,cancel):
    ip=device["ip"];endpoint=device["endpoint"];safe_endpoint(endpoint,ip)
    info={}
    try:
        root=soap(endpoint,ip,DEVICE,"GetDeviceInformation","<tds:GetDeviceInformation/>",username,password)
        info={key:value(root,key) for key in ("Manufacturer","Model")}
    except Exception:pass
    if cancel.is_set():return []
    caps=soap(endpoint,ip,DEVICE,"GetCapabilities","<tds:GetCapabilities><tds:Category>Media</tds:Category></tds:GetCapabilities>",username,password)
    media=first(caps,"Media")
    if media is None:raise ValueError("ONVIF Media1 is unavailable")
    addr=value(media,"XAddr");safe_endpoint(addr,ip)
    result=soap(addr,ip,MEDIA,"GetProfiles","<trt:GetProfiles/>",username,password)
    rows=[]
    for p in result.iter():
        if cancel.is_set() or len(rows)>=64:break
        if p.tag.rsplit("}",1)[-1]!="Profiles" or not p.attrib.get("token"):continue
        token=p.attrib["token"]
        if len(token)>256:continue
        name=value(p,"Name","Profile "+str(len(rows)+1))[:100]
        source=value(p,"SourceToken",token)
        enc=first(p,"VideoEncoderConfiguration")
        resolution=(value(enc,"Width","?")+" × "+value(enc,"Height","?")) if enc is not None else "Not reported"
        try:
            body="<trt:GetStreamUri><trt:StreamSetup><tt:Stream>RTP-Unicast</tt:Stream><tt:Transport><tt:Protocol>RTSP</tt:Protocol></tt:Transport></trt:StreamSetup><trt:ProfileToken>"+escape(token)+"</trt:ProfileToken></trt:GetStreamUri>"
            root=soap(addr,ip,MEDIA,"GetStreamUri",body,username,password)
            url=stream_url(value(root,"Uri"),ip,username,password)
        except Exception:continue
        rows.append({"name":name,"group":device["name"]+" ("+ip+")","url":url,"sub":"","ip":ip,"profile":token,"source":source,"resolution":resolution,"manufacturer":info.get("Manufacturer",""),"model":info.get("Model","")})
    return rows
