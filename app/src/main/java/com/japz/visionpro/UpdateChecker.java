package com.japz.visionpro;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.EditText;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Optional public GitHub release notifications. Never installs APKs automatically. */
final class UpdateChecker {
    static final String PREF="japz_release_settings";
    static boolean running=false;
    static boolean valid(String repo){return repo.matches("[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}")&&!repo.endsWith("/.")&&!repo.endsWith("/..");}
    static void settings(MainActivity a){SharedPreferences p=a.getSharedPreferences(PREF,0);EditText input=new EditText(a);input.setSingleLine(true);input.setHint("owner/repository");input.setText(p.getString("repo","japztechnology/-JAPZ-Vision-Pro"));AlertDialog d=new AlertDialog.Builder(a).setTitle("APK update settings").setMessage("Enter your public GitHub release repository. Checks stable releases at app launch at most once per day after a successful check. Preview builds are available on GitHub Releases. Clear to disable.").setView(input).setNegativeButton("Close",null).setPositiveButton("Save & check",null).create();d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String repo=input.getText().toString().trim();if(!repo.isEmpty()&&!valid(repo)){a.toast("Enter a valid owner/repository.");return;}p.edit().putString("repo",repo).remove("last").apply();d.dismiss();if(repo.isEmpty())a.toast("Automatic checks disabled.");else check(a,true);});}
    static int[] version(String s){if(!s.matches("[vV]?[0-9]{1,6}(\\.[0-9]{1,6}){0,2}"))return null;String[] parts=s.replaceFirst("^[vV]","").split("\\.");int[] out=new int[3];for(int i=0;i<parts.length;i++)out[i]=Integer.parseInt(parts[i]);return out;}
    static boolean newer(int[] v){if(v==null)return false;int[] base={4,0,0};for(int i=0;i<3;i++){if(v[i]!=base[i])return v[i]>base[i];}return false;}
    static void check(MainActivity a,boolean manual){SharedPreferences p=a.getSharedPreferences(PREF,0);String repo=p.getString("repo","japztechnology/-JAPZ-Vision-Pro");if(!valid(repo)){if(manual)a.toast("Configure a release repository in Update settings.");return;}if(running)return;long now=System.currentTimeMillis(),last=p.getLong("last",0);if(!manual&&now>=last&&now-last<86400000L)return;running=true;if(manual)a.toast("Checking public releases…");new Thread(()->{try{HttpURLConnection c=(HttpURLConnection)new URL("https://api.github.com/repos/"+repo+"/releases/latest").openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(7000);c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("User-Agent","JAPZ-Vision-Pro");JSONObject j;try{if(c.getResponseCode()!=200)throw new Exception();try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>1048576)throw new Exception();out.write(buf,0,n);}j=new JSONObject(out.toString(StandardCharsets.UTF_8.name()));}}finally{c.disconnect();}String tag=j.getString("tag_name");int[] version=version(tag);if(version==null)throw new Exception();if(!repo.equals(p.getString("repo","japztechnology/-JAPZ-Vision-Pro")))return;p.edit().putLong("last",System.currentTimeMillis()).apply();a.runOnUiThread(()->{if(a.isFinishing()||a.isDestroyed())return;if(newer(version)){new AlertDialog.Builder(a).setTitle("JAPZ update available").setMessage("Release "+tag+" is available. Only install an APK signed with your trusted JAPZ signing key.").setNegativeButton("Later",null).setPositiveButton("Open releases",(x,y)->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/"+repo+"/releases")));}catch(Exception e){a.toast("No browser available.");}}).show();}else if(manual)a.toast("No newer stable release found.");});}catch(Exception e){if(manual)a.runOnUiThread(()->a.toast("Could not check releases. Verify the public repository and numeric release tag."));}finally{a.runOnUiThread(()->running=false);}}).start();}
}
