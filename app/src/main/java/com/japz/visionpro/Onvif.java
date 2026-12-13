package com.japz.visionpro;

import android.net.Uri;
import android.util.Base64;
import org.w3c.dom.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;

/** ONVIF Media1, Recording, Replay and PTZ client for authorized devices. */
final class Onvif {
    static final String DEV="http://www.onvif.org/ver10/device/wsdl", MEDIA="http://www.onvif.org/ver10/media/wsdl", REC="http://www.onvif.org/ver10/recording/wsdl", REPLAY="http://www.onvif.org/ver10/replay/wsdl";
    static final String PTZ="http://www.onvif.org/ver20/ptz/wsdl";
    static final String SETUP="<tt:Stream>RTP-Unicast</tt:Stream><tt:Transport><tt:Protocol>RTSP</tt:Protocol></tt:Transport>";
    static class Entry { final String name,token; Entry(String n,String t){name=n;token=t;} }
    final URL endpoint; final String user,pass;
    final Map<String,URL> services=new HashMap<>();
    Onvif(String address,String user,String pass) throws Exception {
        endpoint=new URL(address); if(!Arrays.asList("http","https").contains(endpoint.getProtocol())||endpoint.getHost().isEmpty()||endpoint.getUserInfo()!=null||endpoint.getRef()!=null)throw new IOException("Enter a valid HTTP(S) ONVIF service URL without credentials.");this.user=user;this.pass=pass;
    }
    static String esc(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;");}
    static Document parse(byte[] bytes) throws Exception {
        String xml=new String(bytes,StandardCharsets.UTF_8);if(xml.contains("\u0000")||xml.toUpperCase(Locale.ROOT).contains("<!DOCTYPE")||xml.toUpperCase(Locale.ROOT).contains("<!ENTITY"))throw new IOException("Unsafe XML response");
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);f.setExpandEntityReferences(false);
        try{f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(Exception ignored){}
        javax.xml.parsers.DocumentBuilder builder=f.newDocumentBuilder();builder.setEntityResolver((a,b)->{throw new org.xml.sax.SAXException("External XML entity blocked");});return builder.parse(new ByteArrayInputStream(bytes));
    }
    static NodeList nodes(Node n,String name){return n instanceof Document?((Document)n).getElementsByTagNameNS("*",name):((Element)n).getElementsByTagNameNS("*",name);}
    static String first(Node n,String name){NodeList l=nodes(n,name);return l.getLength()==0?"":l.item(0).getTextContent().trim();}
    static String b64(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
    String security() throws Exception {if(user.isEmpty())return "";byte[] nonce=new byte[20];new SecureRandom().nextBytes(nonce);String created=Instant.now().toString();MessageDigest sha=MessageDigest.getInstance("SHA-1");sha.update(nonce);sha.update(created.getBytes(StandardCharsets.UTF_8));sha.update(pass.getBytes(StandardCharsets.UTF_8));return "<wsse:Security><wsse:UsernameToken><wsse:Username>"+esc(user)+"</wsse:Username><wsse:Password Type='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest'>"+b64(sha.digest())+"</wsse:Password><wsse:Nonce EncodingType='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary'>"+b64(nonce)+"</wsse:Nonce><wsu:Created>"+created+"</wsu:Created></wsse:UsernameToken></wsse:Security>";}
    Document call(URL url,String ns,String action,String inside) throws Exception {
        String envelope="<s:Envelope xmlns:s='http://www.w3.org/2003/05/soap-envelope' xmlns:m='"+ns+"' xmlns:tt='http://www.onvif.org/ver10/schema' xmlns:wsse='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd' xmlns:wsu='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd'><s:Header>"+security()+"</s:Header><s:Body><m:"+action+">"+inside+"</m:"+action+"></s:Body></s:Envelope>";
        HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(4500);c.setReadTimeout(6500);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/soap+xml; charset=utf-8; action=\""+ns+"/"+action+"\"");byte[] body=envelope.getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(body.length);
        try{try(OutputStream o=c.getOutputStream()){o.write(body);}int status=c.getResponseCode();if(status<200||status>=300)throw new IOException("ONVIF HTTP "+status+" (check ONVIF login, service and camera clock)");try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>2_000_000)throw new IOException("ONVIF response too large");out.write(buf,0,n);}Document d=parse(out.toByteArray());if(nodes(d,"Fault").getLength()>0)throw new IOException("ONVIF rejected "+action+" (check permissions / support)");return d;}}finally{c.disconnect();}
    }
    URL safeService(String raw) throws Exception {URL u=new URL(endpoint,raw);if(!u.getHost().equalsIgnoreCase(endpoint.getHost())||!Arrays.asList("http","https").contains(u.getProtocol())||u.getUserInfo()!=null||("https".equals(endpoint.getProtocol())&&!"https".equals(u.getProtocol())))throw new IOException("Device returned a different or insecure service host; use its correct address.");return u;}
    void connect() throws Exception {Document d=call(endpoint,DEV,"GetServices","<m:IncludeCapability>false</m:IncludeCapability>");NodeList list=nodes(d,"Service");for(int i=0;i<list.getLength();i++){Node n=list.item(i);String ns=first(n,"Namespace"),addr=first(n,"XAddr");if(Arrays.asList(MEDIA,REC,REPLAY,PTZ).contains(ns)&&!addr.isEmpty()){try{services.put(ns,safeService(addr));}catch(Exception ignored){}}}}
    URL service(String ns) throws Exception {URL u=services.get(ns);if(u==null)throw new IOException("Required ONVIF service not advertised by this device.");return u;}
    List<Entry> profiles() throws Exception {Document d=call(service(MEDIA),MEDIA,"GetProfiles","");List<Entry> result=new ArrayList<>();NodeList l=nodes(d,"Profiles");for(int i=0;i<l.getLength()&&result.size()<128;i++){Element e=(Element)l.item(i);String t=e.getAttribute("token"),n=first(e,"Name");if(!t.isEmpty())result.add(new Entry(n.isEmpty()?"Profile "+(i+1):n,t));}return result;}
    String stream(Entry e) throws Exception {Document d=call(service(MEDIA),MEDIA,"GetStreamUri","<m:StreamSetup>"+SETUP+"</m:StreamSetup><m:ProfileToken>"+esc(e.token)+"</m:ProfileToken>");return authenticated(first(d,"Uri"));}
    List<Entry> recordings() throws Exception {Document d=call(service(REC),REC,"GetRecordings","");NodeList l=nodes(d,"RecordingItem");List<Entry> result=new ArrayList<>();for(int i=0;i<l.getLength()&&result.size()<128;i++){Node n=l.item(i);String t=first(n,"RecordingToken"),name=first(n,"Name");if(name.isEmpty())name=first(n,"Content");if(!t.isEmpty())result.add(new Entry(name.isEmpty()?"Recording "+(i+1):name,t));}return result;}
    String replay(Entry e) throws Exception {return authenticated(first(call(service(REPLAY),REPLAY,"GetReplayUri","<m:StreamSetup>"+SETUP+"</m:StreamSetup><m:RecordingToken>"+esc(e.token)+"</m:RecordingToken>"),"Uri"));}
    String authenticated(String raw) throws Exception {Uri u=Uri.parse(raw);if(!"rtsp".equalsIgnoreCase(u.getScheme())||u.getHost()==null||!u.getHost().equalsIgnoreCase(endpoint.getHost())||u.getUserInfo()!=null||u.getFragment()!=null)throw new IOException("Recorder returned unsupported stream address or different host.");return user.isEmpty()?u.toString():u.buildUpon().encodedAuthority(Uri.encode(user)+":"+Uri.encode(pass)+"@"+u.getEncodedAuthority()).build().toString();}
    void nudge(String token,float x,float y,float z) throws Exception {String translation=z!=0?"<tt:Zoom x='"+z+"'/>":"<tt:PanTilt x='"+x+"' y='"+y+"'/>";call(service(PTZ),PTZ,"RelativeMove","<m:ProfileToken>"+esc(token)+"</m:ProfileToken><m:Translation>"+translation+"</m:Translation>");}
    static boolean privateIp(String ip) {
        if(ip==null||!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return false;
        String[] parts=ip.split("\\.");int[] n=new int[4];
        for(int i=0;i<4;i++){n[i]=Integer.parseInt(parts[i]);if(n[i]>255)return false;}
        return n[0]==10||(n[0]==172&&n[1]>=16&&n[1]<=31)||(n[0]==192&&n[1]==168)||(n[0]==169&&n[1]==254);
    }
    static boolean portReachable(String ip,int port){
        if(!privateIp(ip)||port<1||port>65535)return false;
        try(Socket socket=new Socket()){socket.connect(new InetSocketAddress(ip,port),2500);return true;}catch(IOException ignored){return false;}
    }
    // Read-only, credential-free probe of one explicitly selected private recorder.
    static List<Integer> rtspPorts(String ip,int preferred){
        LinkedHashSet<Integer> candidates=new LinkedHashSet<>(Arrays.asList(preferred,554,10554,8554));
        List<Integer> confirmed=new ArrayList<>();
        if(!privateIp(ip))return confirmed;
        for(int port:candidates){
            if(port<1||port>65535)continue;
            try(Socket sock=new Socket()){
                sock.connect(new InetSocketAddress(ip,port),1100);sock.setSoTimeout(1300);
                OutputStream out=sock.getOutputStream();
                out.write(("OPTIONS rtsp://"+ip+":"+port+"/ RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: JAPZ-Vision-Pro\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.flush();
                ByteArrayOutputStream line=new ByteArrayOutputStream();InputStream in=sock.getInputStream();
                for(int i=0;i<256;i++){int ch=in.read();if(ch<0||ch==10)break;line.write(ch);}
                if(line.toString("US-ASCII").matches("RTSP/1\\.[01] [1-5][0-9]{2}[^\\r\\n]*\\r?"))confirmed.add(port);
            }catch(IOException ignored){}
        }
        return confirmed;
    }
    static List<Integer> reachablePorts(String ip)throws Exception {
        if(!privateIp(ip))throw new IOException("Enter a private IPv4 address of your own NVR or camera.");
        List<Integer> ports=new ArrayList<>();
        for(int port:new int[]{80,443,554,10554,8554,8000,37777}){
            try(Socket socket=new Socket()){socket.connect(new InetSocketAddress(ip,port),900);ports.add(port);}catch(IOException ignored){}
        }
        return ports;
    }
    static byte[] discoveryProbe(String kind){
        String msg="<s:Envelope xmlns:s='http://www.w3.org/2003/05/soap-envelope' xmlns:a='http://schemas.xmlsoap.org/ws/2004/08/addressing' xmlns:d='http://schemas.xmlsoap.org/ws/2005/04/discovery' xmlns:dn='http://www.onvif.org/ver10/network/wsdl' xmlns:tds='http://www.onvif.org/ver10/device/wsdl'><s:Header><a:MessageID>urn:uuid:"+UUID.randomUUID()+"</a:MessageID><a:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To><a:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</a:Action></s:Header><s:Body><d:Probe>"+(kind.isEmpty()?"":"<d:Types>"+kind+"</d:Types>")+"</d:Probe></s:Body></s:Envelope>";
        return msg.getBytes(StandardCharsets.UTF_8);
    }
    static final class LocalDevice {
        final String ip,model,status,endpoint,serial;final int count,serverPort;final boolean sadp;
        LocalDevice(String i,String m,String s,String e,int c,boolean h){this(i,m,s,e,c,h,8000);}
        LocalDevice(String i,String m,String s,String e,int c,boolean h,int port){this(i,m,s,e,c,h,port,"");}
        LocalDevice(String i,String m,String s,String e,int c,boolean h,int port,String sn){ip=i;model=m;status=s;endpoint=e;count=c;sadp=h;serverPort=port;serial=sn;}
    }
    static int positive(String text,int fallback,int max){try{int n=Integer.parseInt(text);return n>0&&n<=max?n:fallback;}catch(Exception e){return fallback;}}
    static LocalDevice parseSadp(byte[] raw,String peer,String id){
        if(!privateIp(peer))return null;
        try{
            Document d=parse(raw);if(!"ProbeMatch".equals(d.getDocumentElement().getLocalName())||!id.equalsIgnoreCase(first(d,"Uuid"))||!"inquiry".equalsIgnoreCase(first(d,"Types")))return null;
            String ip=first(d,"IPv4Address");if(ip.isEmpty())ip=first(d,"Ipv4Address");
            if(!peer.equals(ip)||!privateIp(ip))return null;
            String model=first(d,"DeviceDescription");if(model.isEmpty())return null;model=model.substring(0,Math.min(100,model.length()));
            String active=first(d,"Activated");
            String state="true".equalsIgnoreCase(active)?"Active":"false".equalsIgnoreCase(active)?"Inactive":"Activation unknown";
            int count=Math.max(1,Math.min(64,positive(first(d,"DigitalChannelNum"),0,1024)+positive(first(d,"AnalogChannelNum"),0,1024)));
            String serial=first(d,"DeviceSN");if(serial.isEmpty())serial=first(d,"SerialNumber");if(serial.isEmpty())serial=first(d,"DeviceSerialNo");
            if(!serial.matches("[A-Za-z0-9_/-]{1,128}"))serial="";
            return new LocalDevice(ip,model,state,"http://"+ip+":"+positive(first(d,"HttpPort"),80,65535)+"/onvif/device_service",count,true,positive(first(d,"CommandPort"),8000,65535),serial);
        }catch(Exception ignored){return null;}
    }
    static List<LocalDevice> discoverSadp(android.net.Network network,String iface)throws Exception{
        Map<String,LocalDevice> results=new LinkedHashMap<>();
        String id=UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        byte[] request=("<Probe><Uuid>"+id+"</Uuid><Types>inquiry</Types></Probe>").getBytes(StandardCharsets.UTF_8);
        InetAddress group=InetAddress.getByName("239.255.255.250");
        try(MulticastSocket sock=new MulticastSocket(null)){
            sock.setReuseAddress(true);sock.bind(new InetSocketAddress(37020));if(network!=null)network.bindSocket(sock);
            NetworkInterface nic=iface==null?null:NetworkInterface.getByName(iface);
            if(nic!=null){sock.setNetworkInterface(nic);sock.joinGroup(new InetSocketAddress(group,37020),nic);}
            else sock.joinGroup(group);
            sock.setTimeToLive(1);sock.setSoTimeout(350);sock.send(new DatagramPacket(request,request.length,group,37020));
            long end=android.os.SystemClock.elapsedRealtime()+3500;
            while(android.os.SystemClock.elapsedRealtime()<end&&results.size()<128){
                byte[] buffer=new byte[32768];DatagramPacket packet=new DatagramPacket(buffer,buffer.length);
                try{sock.receive(packet);LocalDevice row=parseSadp(Arrays.copyOf(buffer,packet.getLength()),packet.getAddress().getHostAddress(),id);if(row!=null)results.put(row.ip,row);}catch(SocketTimeoutException ignored){}
            }
        }
        return new ArrayList<>(results.values());
    }
    static List<String> discover(android.net.Network network) throws Exception {
        Set<String> result=new LinkedHashSet<>();
        try(MulticastSocket socket=new MulticastSocket()){
            if(network!=null)network.bindSocket(socket);
            socket.setTimeToLive(1);socket.setSoTimeout(500);
            for(String kind:new String[]{"dn:NetworkVideoTransmitter","tds:Device",""}){
                byte[] data=discoveryProbe(kind);socket.send(new DatagramPacket(data,data.length,InetAddress.getByName("239.255.255.250"),3702));
            }
            long deadline=android.os.SystemClock.elapsedRealtime()+5000;
            while(android.os.SystemClock.elapsedRealtime()<deadline&&result.size()<64){
                byte[] buf=new byte[32768];DatagramPacket response=new DatagramPacket(buf,buf.length);
                try{
                    socket.receive(response);String peer=response.getAddress().getHostAddress();if(!privateIp(peer))continue;
                    Document d=parse(Arrays.copyOf(buf,response.getLength()));NodeList l=nodes(d,"XAddrs");
                    for(int i=0;i<l.getLength()&&result.size()<64;i++)for(String a:l.item(i).getTextContent().trim().split("\\s+")){
                        try{URL u=new URL(a);if(Arrays.asList("http","https").contains(u.getProtocol())&&peer.equals(u.getHost())&&u.getUserInfo()==null&&u.getRef()==null)result.add(a);}catch(Exception ignored){}
                    }
                }catch(SocketTimeoutException ignored){}catch(Exception ignored){}
            }
        }
        return new ArrayList<>(result);
    }

}
