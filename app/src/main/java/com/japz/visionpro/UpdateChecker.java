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
    static final String REPO="japztechnology/-JAPZ-Vision-Pro";
    static final String PREF="japz_updates_v5";
    static final String ASSET="JAPZ-Vision-Pro-Android.apk";
    static boolean running=false;
    static int[] version(String s){if(!s.matches("[vV]?[0-9]{1,6}(\\.[0-9]{1,6}){0,2}"))return null;String[] p=s.replaceFirst("^[vV]","").split("\\.");int[] a=new int[3];for(int i=0;i<p.length;i++)a[i]=Integer.parseInt(p[i]);return a;}
    static String installed(MainActivity a){try{return a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}catch(Exception e){return "5.0";}}
    static boolean newer(int[] a,int[] b){if(a==null||b==null)return false;for(int i=0;i<3;i++){if(a[i]!=b[i])return a[i]>b[i];}return false;}
    static void settings(MainActivity a){SharedPreferences p=a.getSharedPreferences(PREF,0);boolean enabled=p.getBoolean("auto",true);new AlertDialog.Builder(a).setTitle("Application updates").setMessage("Installed version: "+installed(a)+"\nSource: official JAPZ GitHub releases\nAutomatic check: "+(enabled?"On":"Off")+"\nAndroid requires installation confirmation.").setNeutralButton(enabled?"Disable auto":"Enable auto",(x,y)->{p.edit().putBoolean("auto",!enabled).apply();a.toast(!enabled?"Automatic checks enabled":"Automatic checks disabled");}).setNegativeButton("Close",null).setPositiveButton("Check now",(x,y)->check(a,true)).show();}
    static void check(MainActivity a,boolean manual){
        if(running||(!manual&&!a.getSharedPreferences(PREF,0).getBoolean("auto",true)))return;
        running=true;if(manual)a.toast("Checking official releases…");
        new Thread(()->{try{
            HttpURLConnection c=(HttpURLConnection)new URL("https://api.github.com/repos/"+REPO+"/releases/latest").openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(8000);c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("User-Agent","JAPZ-Vision-Pro");
            JSONObject j;
            try{if(c.getResponseCode()!=200)throw new Exception();try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>1048576)throw new Exception();out.write(b,0,n);}j=new JSONObject(out.toString(StandardCharsets.UTF_8.name()));}}finally{c.disconnect();}
            String tag=j.getString("tag_name"),current=installed(a);int[] v=version(tag);if(v==null||j.optBoolean("draft")||j.optBoolean("prerelease"))throw new Exception();
            String expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+ASSET;
            boolean found=false;JSONArray assets=j.getJSONArray("assets");for(int i=0;i<assets.length();i++){JSONObject asset=assets.getJSONObject(i);if(ASSET.equals(asset.optString("name"))&&expected.equals(asset.optString("browser_download_url"))){found=true;break;}}
            final boolean available=found&&newer(v,version(current));
            a.runOnUiThread(()->{if(a.isFinishing()||a.isDestroyed())return;if(available){new AlertDialog.Builder(a).setTitle("JAPZ update available").setMessage("Installed: "+current+"\nAvailable: "+tag+"\n\nDownload the new APK and confirm the Android update. Saved cameras remain when the signing key matches.").setNegativeButton("Later",null).setPositiveButton("Update now",(x,y)->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(expected)));}catch(Exception e){a.toast("No browser available.");}}).show();}else if(manual)a.toast(newer(v,version(current))?"New version exists but APK is not available.":"You are using the latest version ("+current+").");});
        }catch(Exception e){if(manual)a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed())a.toast("Cannot check stable releases. Check internet or try again later.");});}finally{a.runOnUiThread(()->running=false);}}).start();
    }
}
