package com.japz.visionpro;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.TreeMap;
import javax.net.ssl.HttpsURLConnection;

/** Official per-recorder channel list; never generates guessed channel IDs or sends secrets to arbitrary hosts. */
final class EzvizChannels {
    static final class Channel {
        final int number,status; final String name,recorderName;
        Channel(int n,String title,String recorder,int state){number=n;name=title;recorderName=recorder;status=state;}
        String label(){return String.format(java.util.Locale.ROOT,"%02d  %s  •  %s",number,name,status==1?"Online":status==0?"Offline":"Status unknown");}
    }
    static final class Rejected extends Exception {
        final String code;
        Rejected(String c){super("EZVIZ rejected channel-list request");code=c.matches("[0-9]{1,10}")?c:"unknown";}
    }
    static ArrayList<Channel> load(String serial,String token)throws Exception {
        if(!EzvizCloud.configured()||!serial.matches("[A-Z0-9]{9}")||token.isEmpty()||token.length()>4096)throw new IllegalArgumentException();
        URL url=new URL(BuildConfig.EZVIZ_API_URL+"/api/lapp/device/camera/list");
        if(!"https".equals(url.getProtocol())||!url.getHost().matches("[A-Za-z0-9-]+\\.ezviz(?:life)?\\.com")||url.getPort()!=-1||url.getUserInfo()!=null)throw new SecurityException();
        byte[] form=("accessToken="+URLEncoder.encode(token,"UTF-8")+"&deviceSerial="+URLEncoder.encode(serial,"UTF-8")).getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        try{
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(18000);c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8");c.setRequestProperty("Cache-Control","no-store");c.setFixedLengthStreamingMode(form.length);
            try(java.io.OutputStream out=c.getOutputStream()){out.write(form);}
            if(c.getResponseCode()!=200)throw new java.io.IOException("Cloud service unavailable");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>1048576)throw new java.io.IOException("Response too large");out.write(buffer,0,n);}
                return parse(serial,new JSONObject(out.toString("UTF-8")));
            }
        }finally{c.disconnect();java.util.Arrays.fill(form,(byte)0);}
    }
    static ArrayList<Channel> parse(String serial,JSONObject root)throws Exception {
        String code=root.optString("code","");if(!"200".equals(code))throw new Rejected(code);
        JSONArray array=root.optJSONArray("data");if(array==null)throw new java.io.IOException("Missing camera list");
        TreeMap<Integer,Channel> rows=new TreeMap<>();
        for(int i=0;i<array.length()&&i<4096;i++){
            JSONObject item=array.optJSONObject(i);if(item==null||!serial.equalsIgnoreCase(item.optString("deviceSerial")))continue;
            int ch=item.optInt("channelNo",-1);if(ch<1||ch>256)continue;
            String name=clean(item.optString("channelName"));if(name.isEmpty())name="Channel "+ch;
            String recorder=clean(item.optString("deviceName"));if(recorder.isEmpty())recorder="Cloud recorder";
            rows.putIfAbsent(ch,new Channel(ch,name,recorder,item.optInt("status",-1)));
        }
        return new ArrayList<>(rows.values());
    }
    private static String clean(String s){String v=s.replaceAll("[\\p{Cntrl}]"," ").trim();return v.substring(0,Math.min(100,v.length()));}
}
