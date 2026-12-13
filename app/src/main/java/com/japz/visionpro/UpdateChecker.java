package com.japz.visionpro;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONObject;
import org.json.JSONArray;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

final class UpdateChecker {
    static void toast(android.app.Activity a,String message){android.widget.Toast.makeText(a,message,android.widget.Toast.LENGTH_LONG).show();}
    static final String REPO="japztechnology/-JAPZ-Vision-Pro";
    static final String PREF="japz_updates_v5";
    static final String ASSET="JAPZ-Vision-Pro-Android.apk";
    static final long MAX_APK_BYTES=400L*1024*1024;
    static final long FREE_SPACE_MARGIN=64L*1024*1024;
    static boolean running=false,downloading=false;
    static long lastAttempt=0L;static String offeredTag="",pendingAddress=null,pendingTag=null;
    static java.lang.ref.WeakReference<android.app.Activity> foreground=new java.lang.ref.WeakReference<>(null);
    static void resume(android.app.Activity a){foreground=new java.lang.ref.WeakReference<>(a);if(pendingAddress!=null){String url=pendingAddress,tag=pendingTag;pendingAddress=null;pendingTag=null;if(a.getPackageManager().canRequestPackageInstalls()){download(a,url,tag);return;}}check(a,false);}
    static void pause(android.app.Activity a){if(foreground.get()==a)foreground.clear();}
    static android.app.Activity visible(){android.app.Activity a=foreground.get();return a!=null&&!a.isFinishing()&&!a.isDestroyed()?a:null;}
    static int[] version(String s){if(!s.matches("[vV]?[0-9]{1,6}(\\.[0-9]{1,6}){0,2}"))return null;String[] p=s.replaceFirst("^[vV]","").split("\\.");int[] a=new int[3];for(int i=0;i<p.length;i++)a[i]=Integer.parseInt(p[i]);return a;}
    static String installed(android.app.Activity a){try{return a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}catch(Exception e){return "9.0";}}
    static boolean newer(int[] a,int[] b){if(a==null||b==null)return false;for(int i=0;i<3;i++){if(a[i]!=b[i])return a[i]>b[i];}return false;}
    static void settings(android.app.Activity a){SharedPreferences p=a.getSharedPreferences(PREF,0);boolean enabled=p.getBoolean("auto",true);new AlertDialog.Builder(a).setTitle("Application updates").setMessage("Installed version: "+installed(a)+"\nSource: official JAPZ GitHub releases\nAutomatic check: "+(enabled?"On":"Off")+"\nAndroid requires installation confirmation.").setNeutralButton(enabled?"Disable auto":"Enable auto",(x,y)->{p.edit().putBoolean("auto",!enabled).apply();toast(a,!enabled?"Automatic checks enabled":"Automatic checks disabled");}).setNegativeButton("Close",null).setPositiveButton("Check now",(x,y)->check(a,true)).show();}
    static void check(android.app.Activity a,boolean manual){
        if(manual)foreground=new java.lang.ref.WeakReference<>(a);
        SharedPreferences prefs=a.getSharedPreferences(PREF,0);
        long now=android.os.SystemClock.elapsedRealtime();
        if((running||downloading)&&manual){toast(a,"Update check or download already running.");return;}
        if(running||downloading||(!manual&&(!prefs.getBoolean("auto",true)||(lastAttempt>0&&now-lastAttempt<60000L))))return;
        running=true;lastAttempt=now;if(manual)toast(a,"Checking official Android releases…");
        new Thread(()->{try{
            HttpURLConnection conn=(HttpURLConnection)new URL("https://api.github.com/repos/"+REPO+"/releases?per_page=100").openConnection();
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(8000);conn.setReadTimeout(10000);conn.setRequestProperty("Accept","application/vnd.github+json");conn.setRequestProperty("User-Agent","JAPZ-Vision-Pro");
            JSONArray releases;
            try{if(conn.getResponseCode()!=200)throw new Exception();try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>4194304)throw new Exception();out.write(b,0,n);}releases=new JSONArray(out.toString(StandardCharsets.UTF_8.name()));}}finally{conn.disconnect();}
            String bestTag="",bestUrl="";int[] best=null;
            for(int k=0;k<releases.length();k++){
                JSONObject r=releases.getJSONObject(k);String tag=r.optString("tag_name");int[] v=version(tag);
                if(v==null||r.optBoolean("draft")||r.optBoolean("prerelease"))continue;
                String expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+ASSET;JSONArray assets=r.optJSONArray("assets");if(assets==null)continue;
                for(int n=0;n<assets.length();n++){JSONObject asset=assets.getJSONObject(n);if(ASSET.equals(asset.optString("name"))&&expected.equals(asset.optString("browser_download_url"))&&(best==null||newer(v,best))){best=v;bestTag=tag;bestUrl=expected;}}
            }
            final String tag=bestTag,url=bestUrl,current=installed(a);final boolean available=best!=null&&newer(best,version(current));
            a.runOnUiThread(()->{
                running=false;android.app.Activity target=visible();if(target==null){lastAttempt=0;return;}
                if(available&&(manual||!tag.equals(offeredTag))){offeredTag=tag;new AlertDialog.Builder(target).setTitle("JAPZ Vision Pro update").setMessage("Installed: "+current+"\nAvailable: "+tag+"\n\nDownload the signed APK and install the update. Android will ask you to confirm installation. Your camera settings remain when updating in place.").setNegativeButton("Later",null).setPositiveButton("Update now",(x,y)->download(target,url,tag)).show();}
                else if(manual)toast(target,tag.isEmpty()?"No compatible Android release found.":"You are using the latest version ("+current+").");
            });
        }catch(Exception e){a.runOnUiThread(()->{running=false;android.app.Activity target=visible();if(manual&&target!=null)toast(target,"Cannot check releases. Check your internet connection.");});}}).start();
    }
    static boolean allowedAsset(URL url){
        String host=url.getHost();
        return "https".equals(url.getProtocol())&&("github.com".equals(host)||"release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host));
    }
    interface DownloadProgress {void update(long received,long expected);}
    static java.io.File retrieve(android.app.Activity a,String address,String tag,DownloadProgress progress) throws Exception {
        if(version(tag)==null||!address.equals("https://github.com/"+REPO+"/releases/download/"+tag+"/"+ASSET))throw new java.io.IOException("Invalid update address.");
        java.io.File dir=new java.io.File(a.getCacheDir(),"updates");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Cannot create update folder.");
        java.io.File temp=new java.io.File(dir,"pending.apk"),target=new java.io.File(dir,"JAPZ-"+tag+".apk");
        if(temp.exists()&&!temp.delete())throw new java.io.IOException("Cannot clear incomplete download.");
        java.io.File[] cached=dir.listFiles();if(cached!=null)for(java.io.File f:cached)if(f.isFile()&&f.getName().matches("JAPZ-[vV]?[0-9]+(?:\\.[0-9]+){0,2}\\.apk"))f.delete();
        URL url=new URL(address);HttpURLConnection c=null;
        try{
            for(int i=0;i<6;i++){
                if(!allowedAsset(url))throw new java.io.IOException("Unexpected download host.");
                c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(60000);c.setRequestProperty("User-Agent","JAPZ-Vision-Pro");
                int code=c.getResponseCode();
                if(code==200)break;
                if(code==301||code==302||code==303||code==307||code==308){String next=c.getHeaderField("Location");c.disconnect();c=null;if(next==null)throw new java.io.IOException("Missing redirect.");url=new URL(url,next);}
                else throw new java.io.IOException("Download failed: HTTP "+code);
            }
            if(c==null||c.getResponseCode()!=200)throw new java.io.IOException("Download unavailable.");
            long size=c.getContentLengthLong();if(size>MAX_APK_BYTES)throw new java.io.IOException("APK exceeds the 400 MiB update limit.");
            long needed=(size>0?size:MAX_APK_BYTES)+FREE_SPACE_MARGIN;
            if(dir.getUsableSpace()<needed)throw new java.io.IOException("Not enough free storage for the APK. Free space and retry.");
            progress.update(0,size);
            try(InputStream in=c.getInputStream();java.io.FileOutputStream out=new java.io.FileOutputStream(temp)){
                byte[] buf=new byte[65536];long total=0,last=0;int n;
                while((n=in.read(buf))!=-1){total+=n;if(total>MAX_APK_BYTES)throw new java.io.IOException("APK exceeds the 400 MiB update limit.");out.write(buf,0,n);long now=android.os.SystemClock.elapsedRealtime();if(now-last>=500){progress.update(total,size);last=now;}}
                progress.update(total,size);
                if(total==0||(size>=0&&total!=size))throw new java.io.IOException("Incomplete APK.");
            }
            android.content.pm.PackageManager pm=a.getPackageManager();
            int flag=android.content.pm.PackageManager.GET_SIGNATURES;
            android.content.pm.PackageInfo old=pm.getPackageInfo(a.getPackageName(),flag),next=pm.getPackageArchiveInfo(temp.getAbsolutePath(),flag);
            if(next==null||!a.getPackageName().equals(next.packageName)||next.versionCode<=old.versionCode||!java.util.Arrays.equals(version(next.versionName==null?"":next.versionName),version(tag))||!java.util.Arrays.equals(next.signatures,old.signatures)||old.signatures==null||old.signatures.length==0)throw new java.io.IOException("APK package, version or signing certificate does not match.");
            if(target.exists()&&!target.delete())throw new java.io.IOException("Cannot replace cached APK.");
            if(!temp.renameTo(target))throw new java.io.IOException("Cannot save update.");
            return target;
        }finally{if(c!=null)c.disconnect();if(temp.exists())temp.delete();}
    }
    static void download(android.app.Activity a,String address,String tag){
        if(downloading)return;
        if(!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setTitle("Allow JAPZ updates").setMessage("Android requires permission to install updates from JAPZ Vision Pro. Enable Allow from this source and return to JAPZ Vision Pro. The update will continue automatically.").setNegativeButton("Cancel",null).setPositiveButton("Open settings",(x,y)->{pendingAddress=address;pendingTag=tag;try{a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){pendingAddress=null;pendingTag=null;toast(a,"Open Android settings to allow this source.");}}).show();
            return;
        }
        downloading=true;android.app.ProgressDialog progress=new android.app.ProgressDialog(a);progress.setMessage("Downloading and verifying signed APK…");progress.setCancelable(false);progress.show();
        new Thread(()->{try{java.io.File file=retrieve(a,address,tag,(received,expected)->a.runOnUiThread(()->{if(a.isFinishing()||a.isDestroyed()||!progress.isShowing())return;String amount=String.format(java.util.Locale.ROOT,"%.1f MB",received/1000000.0);progress.setMessage(expected>0?"Downloading signed APK…\n"+amount+" / "+String.format(java.util.Locale.ROOT,"%.1f MB",expected/1000000.0)+" ("+Math.min(100,received*100/expected)+"%)":"Downloading signed APK…\n"+amount); }));a.runOnUiThread(()->{downloading=false;if(a.isFinishing()||a.isDestroyed()){lastAttempt=0;offeredTag="";return;}progress.dismiss();try{Uri uri=androidx.core.content.FileProvider.getUriForFile(a,a.getPackageName()+".updates",file);Intent install=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);a.startActivity(install);}catch(Exception e){toast(a,"Cannot open Android installer. Use the official Releases page.");}});}catch(Exception e){a.runOnUiThread(()->{downloading=false;offeredTag="";if(a.isFinishing()||a.isDestroyed())return;progress.dismiss();String reason=e instanceof java.net.SocketTimeoutException?"Download timed out. Try a stable Wi-Fi network.":e instanceof java.net.UnknownHostException?"Cannot resolve the update server. Check DNS and internet.":e instanceof java.io.IOException&&e.getMessage()!=null&&e.getMessage().matches("(APK exceeds.*|Not enough free storage.*|Download failed: HTTP [0-9]+|APK package, version or signing certificate does not match\\.|Incomplete APK\\.)")?e.getMessage():"Download or verification failed.";new AlertDialog.Builder(a).setTitle("Update failed").setMessage(reason+"\n\nYou can retry or download the signed APK from the official release page. Do not uninstall the existing app.").setPositiveButton("Retry",(x,y)->download(a,address,tag)).setNeutralButton("Official APK",(x,y)->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}catch(Exception ignored){toast(a,"Open the official GitHub releases page.");}}).setNegativeButton("Close",null).show();});}}).start();
    }
}
