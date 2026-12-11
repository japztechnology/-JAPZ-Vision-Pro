package com.japz.visionpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;
import androidx.media3.ui.PlayerView;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import org.json.*;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;

@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends Activity {
    private final int BG=0xff101114, PANEL=0xff202227, GOLD=0xffe8c36a, WHITE=0xfff5f5f5, MUTED=0xffa5aab4;
    private final ArrayList<Device> devices = new ArrayList<>();
    private final ArrayList<ExoPlayer> players = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private Vault vault;
    private int selected=0, count=1;
    private String replayUrl=null, replayName="";
    private boolean lowBandwidth=true;
    private boolean live=false, full=false, mute=true, storageOK=true;
    private Bitmap pendingSnapshot;
    private static final int SAVE_IMAGE=41;
    static class Device {
        String name,url,sub="",onvif="",profile="";
        Device(String n,String u){name=n;url=u;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        vault=new Vault(this);
        try { JSONArray a=new JSONArray(vault.load()); for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i); Device d=new Device(o.getString("name"),o.getString("url"));d.sub=o.optString("sub");d.onvif=o.optString("onvif");d.profile=o.optString("profile");devices.add(d);} }
        catch(Exception e){storageOK=false;toast("Saved device storage could not be opened. No data was overwritten.");}
        showHome();
        UpdateChecker.check(this,false);
    }
    private boolean save(){
        if(!storageOK){toast("Secure storage unavailable. Reinstall only if you accept losing saved devices."); return false;}
        try{JSONArray a=new JSONArray();for(Device d:devices){JSONObject o=new JSONObject();o.put("name",d.name);o.put("url",d.url);o.put("sub",d.sub);o.put("onvif",d.onvif);o.put("profile",d.profile);a.put(o);}vault.save(a.toString());return true;}
        catch(Exception e){toast("Could not save device securely.");return false;}
    }
    int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+0.5f);}
    GradientDrawable bg(int c,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(14));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    TextView txt(String t,int size,int color){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;}
    TextView bold(String t,int size,int color){TextView v=txt(t,size,color);v.setTypeface(null,Typeface.BOLD);return v;}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,lp(1,dp(n)));}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    Button button(String s,Runnable action){Button b=new Button(this);b.setText(s);b.setTextColor(GOLD);b.setAllCaps(false);b.setTextSize(13);b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setPadding(dp(8),0,dp(8),0);b.setBackground(bg(PANEL,0xff424044));b.setOnClickListener(v->action.run());return b;}
    void rowButton(LinearLayout row,String label,Runnable fn){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(46),1);p.setMargins(dp(3),dp(3),dp(3),dp(3));row.addView(button(label,fn),p);}
    void reset(){releasePlayers();root=vertical();root.setBackgroundColor(BG);root.setPadding(dp(14),dp(12),dp(14),dp(10));root.setFitsSystemWindows(!full);setContentView(root);getWindow().getDecorView().setSystemUiVisibility(full? (View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY):0);}
    void heading(String title,String sub){LinearLayout r=horizontal();ImageView logo=new ImageView(this);logo.setImageResource(com.japz.visionpro.R.drawable.ic_japz);r.addView(logo,lp(dp(50),dp(50)));LinearLayout words=vertical();words.setPadding(dp(10),0,0,0);words.addView(bold(title,22,GOLD));words.addView(txt(sub,12,MUTED));r.addView(words,new LinearLayout.LayoutParams(0,-2,1));root.addView(r);gap(root,14);}
    void showHome(){replayUrl=null;live=false;full=false;reset();heading("JAPZ VISION PRO","SECURITY • LIVE MONITORING");
        LinearLayout summary=vertical();summary.setPadding(dp(16),dp(14),dp(16),dp(14));summary.setBackground(bg(PANEL,0xff51462d));summary.addView(bold(devices.size()+"  SAVED CHANNELS",20,WHITE));gap(summary,4);summary.addView(txt("Local network / trusted VPN • RTSP",13,MUTED));root.addView(summary);gap(root,10);
        LinearLayout bar=horizontal();rowButton(bar,"＋ Add camera",()->editDevice(-1));rowButton(bar,"Live view",()->{if(devices.isEmpty())toast("Add a camera first.");else{selected=0;count=1;showLive();}});rowButton(bar,"Grid",()->{if(devices.isEmpty())toast("Add a camera first.");else gridPicker();});root.addView(bar);LinearLayout tools=horizontal();rowButton(tools,"Discover ONVIF",this::discoverOnvif);rowButton(tools,"NVR / ONVIF",()->onvifLogin("http://192.168.1.10/onvif/device_service"));rowButton(tools,"Replay URL",this::manualReplay);root.addView(tools);LinearLayout more=horizontal();rowButton(more,"Scan QR",this::scanQr);rowButton(more,"Updates",()->UpdateChecker.settings(this));root.addView(more);gap(root,10);
        root.addView(bold("MY DEVICES",15,GOLD));gap(root,8);ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(devices.isEmpty()){TextView empty=txt("No cameras added yet.\n\nAdd the RTSP address from your camera, DVR or NVR. Each recorder channel can be saved separately.",16,MUTED);empty.setPadding(dp(18),dp(28),dp(18),dp(28));empty.setBackground(bg(PANEL,0));list.addView(empty);}
        for(int i=0;i<devices.size();i++){final int pos=i;Device d=devices.get(i);LinearLayout card=vertical();card.setPadding(dp(14),dp(12),dp(14),dp(8));card.setBackground(bg(PANEL,0));card.addView(bold(d.name,17,WHITE));Uri u=Uri.parse(d.url);card.addView(txt((u.getHost()==null?"RTSP":u.getHost())+"  •  Saved channel",12,MUTED));LinearLayout actions=horizontal();rowButton(actions,"Watch",()->{selected=pos;count=1;showLive();});rowButton(actions,"Edit",()->editDevice(pos));rowButton(actions,"Remove",()->new AlertDialog.Builder(this).setTitle("Remove camera?").setMessage(d.name).setNegativeButton("Cancel",null).setPositiveButton("Remove",(a,b)->{Device old=devices.remove(pos);if(!save())devices.add(pos,old);showHome();}).show());card.addView(actions);list.addView(card);gap(list,8);}
        TextView foot=txt("V3.0  •  Local viewer  |  Use only authorized cameras",11,MUTED);foot.setGravity(Gravity.CENTER);root.addView(foot);
    }
    EditText field(LinearLayout l,String label,String hint,String value,int type){l.addView(txt(label,13,GOLD));EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);e.setInputType(type);e.setTextColor(WHITE);e.setHintTextColor(MUTED);l.addView(e);return e;}
    void editDevice(int index){editDevice(index,"");}
    void editDevice(int index,String scanned){
        if(!storageOK){toast("Secure storage unavailable.");return;}
        Device old=index<0?new Device("",""):devices.get(index);Uri existing=Uri.parse(old.url);
        LinearLayout form=vertical();form.setPadding(dp(20),dp(10),dp(20),dp(10));
        EditText name=field(form,"Camera / NVR channel name","Entrance / NVR CH 1",old.name,InputType.TYPE_CLASS_TEXT);
        String authority=existing.getEncodedAuthority();String address=index<0?scanned:old.url;
        if(authority!=null && authority.contains("@"))address=existing.buildUpon().encodedAuthority(authority.substring(authority.lastIndexOf('@')+1)).build().toString();
        EditText url=field(form,"RTSP stream address (without credentials)","rtsp://192.168.1.10:554/stream",address,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        String info=existing.getUserInfo();String user="",pass="";if(info!=null){String[] s=info.split(":",2);user=s[0];if(s.length>1)pass=s[1];}
        EditText sub=field(form,"Optional substream RTSP URL (same login)","rtsp://IP:554/substream",old.sub,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText username=field(form,"Device username (optional)","admin",user,InputType.TYPE_CLASS_TEXT);
        EditText password=field(form,"Device password (optional)","Camera password",pass,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(txt("Use the actual RTSP path from your recorder manual. For 4-camera view, H.264 substreams are recommended.",12,MUTED));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(index<0?"Add camera":"Edit camera").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String n=name.getText().toString().trim();String raw=url.getText().toString().trim();Uri u=Uri.parse(raw);String un=username.getText().toString();String pw=password.getText().toString();
            if(n.isEmpty()||!"rtsp".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getHost().isEmpty()||u.getUserInfo()!=null||u.getFragment()!=null||u.getPort()>65535||u.getPort()==0||raw.matches(".*\\s.*")||(!pw.isEmpty()&&un.isEmpty())||un.contains(":")){toast("Enter a name, a valid RTSP URL without credentials, and username if using a password.");return;}
            if(!un.isEmpty()){u=u.buildUpon().encodedAuthority(Uri.encode(un)+":"+Uri.encode(pw)+"@"+u.getEncodedAuthority()).build();}
            String subRaw=sub.getText().toString().trim();Uri su=Uri.parse(subRaw);if(!subRaw.isEmpty()&&(!validRtsp(su)||su.getUserInfo()!=null||!u.getHost().equalsIgnoreCase(su.getHost()))){toast("Substream must be an RTSP URL on the same camera, without credentials.");return;}
            Device d=new Device(n,u.toString());d.sub=subRaw;if(index>=0&&old.url.equals(d.url)){d.onvif=old.onvif;d.profile=old.profile;}if(index<0)devices.add(d);else devices.set(index,d);if(save()){dialog.dismiss();showHome();}else{if(index<0)devices.remove(devices.size()-1);else devices.set(index,old);}
        });
    }
    void showLive(){if(devices.isEmpty()){showHome();return;}live=true;selected=Math.max(0,Math.min(selected,devices.size()-1));reset();
        if(!full){heading("LIVE MONITOR","JAPZ VISION PRO  /  RTSP");}
        LinearLayout nav=horizontal();rowButton(nav,full?"Exit full":"Devices",()->{if(full){full=false;showLive();}else showHome();});rowButton(nav,count+"-view",this::gridPicker);rowButton(nav,mute?"Sound on":"Mute",()->{mute=!mute;for(int i=0;i<players.size();i++)players.get(i).setVolume(!mute&&i==0?1f:0f);((Button)nav.getChildAt(2)).setText(mute?"Sound on":"Mute");});if(!full)rowButton(nav,"Full screen",()->{full=true;showLive();});root.addView(nav);gap(root,5);
        int rows=(int)Math.sqrt(count),cols=rows;LinearLayout grid=vertical();root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        for(int r=0;r<rows;r++){LinearLayout line=horizontal();grid.addView(line,new LinearLayout.LayoutParams(-1,0,1));for(int c=0;c<cols;c++){int i=selected+r*cols+c;LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);p.setMargins(dp(2),dp(2),dp(2),dp(2));line.addView(i<devices.size()?tile(i):emptyTile(),p);}}
        if(!full){LinearLayout quality=horizontal();rowButton(quality,lowBandwidth?"Quality: Auto / low":"Quality: Main",()->{lowBandwidth=!lowBandwidth;showLive();});if(count==1)rowButton(quality,"PTZ",()->ptzDialog(devices.get(selected)));root.addView(quality);LinearLayout bottom=horizontal();rowButton(bottom,"Previous",()->{selected=Math.max(0,selected-count);showLive();});rowButton(bottom,"Reconnect",this::showLive);rowButton(bottom,"Next",()->{if(selected+count<devices.size()){selected+=count;showLive();}});root.addView(bottom);root.addView(txt("Channels "+(selected+1)+"–"+Math.min(selected+count,devices.size())+" of "+devices.size()+"  •  Audio: first channel only",11,MUTED));}
    }
    LinearLayout emptyTile(){LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER);tile.setBackground(bg(PANEL,0));tile.addView(txt("No channel",13,MUTED));return tile;}
    LinearLayout tile(int index){Device d=devices.get(index);LinearLayout card=vertical();card.setBackground(bg(PANEL,0));TextView name=bold(d.name,14,WHITE);name.setSingleLine(true);name.setPadding(dp(4),dp(2),dp(4),dp(2));if(count>=9)name.setTextSize(10);card.addView(name);TextView status=txt("Connecting…",11,GOLD);status.setPadding(dp(7),0,dp(7),dp(4));if(count<=4)card.addView(status);
        PlayerView pv=new PlayerView(this);pv.setUseController(false);pv.setKeepScreenOn(true);card.addView(pv,new LinearLayout.LayoutParams(-1,0,1));
        ExoPlayer player=new ExoPlayer.Builder(this).build();players.add(player);pv.setPlayer(player);player.setVolume(!mute&&index==selected?1f:0f);player.addListener(new Player.Listener(){public void onPlaybackStateChanged(int state){if(state==Player.STATE_BUFFERING)status.setText("Buffering…");else if(state==Player.STATE_READY)status.setText("Stream ready");else if(state==Player.STATE_ENDED)status.setText("Stream ended — reconnect");}public void onIsPlayingChanged(boolean playing){if(playing)status.setText("● LIVE");}public void onPlayerError(PlaybackException e){status.setText("Stream unavailable • check network / H.264 / login");}});
        try{player.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(streamFor(d))));player.prepare();player.play();}catch(Exception e){status.setText("Invalid or unsupported stream");}
        if(count<=4){LinearLayout controls=horizontal();rowButton(controls,"Snapshot",()->snapshot(pv,player));if(count>1)rowButton(controls,"Expand",()->{selected=index;count=1;showLive();});card.addView(controls);}else{pv.setOnClickListener(v->{selected=index;count=1;showLive();});name.setOnClickListener(v->{selected=index;count=1;showLive();});}return card;
    }
    void snapshot(PlayerView view,ExoPlayer player){if(player.getPlaybackState()!=Player.STATE_READY||!(view.getVideoSurfaceView() instanceof SurfaceView)){toast("Wait for a live camera image.");return;}SurfaceView surface=(SurfaceView)view.getVideoSurfaceView();if(surface.getWidth()<=0||surface.getHeight()<=0){toast("No camera frame available.");return;}
        Bitmap bitmap=Bitmap.createBitmap(surface.getWidth(),surface.getHeight(),Bitmap.Config.ARGB_8888);try{PixelCopy.request(surface,bitmap,result->{if(result!=PixelCopy.SUCCESS){bitmap.recycle();toast("Snapshot failed. Camera may restrict capture.");return;}if(pendingSnapshot!=null)pendingSnapshot.recycle();pendingSnapshot=bitmap;Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png").putExtra(Intent.EXTRA_TITLE,"JAPZ_"+System.currentTimeMillis()+".png");try{startActivityForResult(intent,SAVE_IMAGE);}catch(Exception e){pendingSnapshot.recycle();pendingSnapshot=null;toast("No file picker available.");}},handler);}catch(Exception e){bitmap.recycle();toast("Snapshot not available.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);com.google.zxing.integration.android.IntentResult scan=com.google.zxing.integration.android.IntentIntegrator.parseActivityResult(request,result,data);if(scan!=null){if(scan.getContents()!=null)handleQr(scan.getContents());return;}if(request==SAVE_IMAGE&&pendingSnapshot!=null){try{if(result==RESULT_OK&&data!=null&&data.getData()!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null||!pendingSnapshot.compress(Bitmap.CompressFormat.PNG,100,out))throw new Exception();}toast("Snapshot saved.");}}catch(Exception e){toast("Could not save snapshot.");}finally{pendingSnapshot.recycle();pendingSnapshot=null;}}}

    interface Job<T>{T run() throws Exception;}
    interface Done<T>{void accept(T result);}
    <T> void work(String label,Job<T> job,Done<T> done){
        android.app.ProgressDialog p=new android.app.ProgressDialog(this);p.setMessage(label);p.setCancelable(false);p.show();
        new Thread(()->{try{T result=job.run();runOnUiThread(()->{if(isFinishing()||isDestroyed())return;p.dismiss();done.accept(result);});}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;p.dismiss();String m=e instanceof java.io.IOException?e.getMessage():"Check device address, ONVIF login and network.";new AlertDialog.Builder(this).setTitle("Connection unsuccessful").setMessage(m==null?"Check network and camera permissions.":m.replaceAll("(?i)rtsp://[^\\s]+","[stream address]")).setPositiveButton("OK",null).show();});}}).start();
    }
    void discoverOnvif(){work("Discovering cameras on your local network…",()->{android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);android.net.wifi.WifiManager.MulticastLock lock=wifi==null?null:wifi.createMulticastLock("JAPZ-ONVIF");try{if(lock!=null)lock.acquire();return Onvif.discover();}finally{if(lock!=null&&lock.isHeld())lock.release();}},results->{if(results.isEmpty()){new AlertDialog.Builder(this).setTitle("No ONVIF replies").setMessage("Connect to the same network, enable ONVIF and check Wi-Fi isolation. You can also enter the service address manually.").setPositiveButton("Manual",(a,b)->onvifLogin("http://")).setNegativeButton("Close",null).show();return;}new AlertDialog.Builder(this).setTitle("Discovered devices — choose yours").setItems(results.toArray(new String[0]),(a,b)->onvifLogin(results.get(b))).setNegativeButton("Cancel",null).show();});}
    void onvifLogin(String address){LinearLayout form=vertical();form.setPadding(dp(20),dp(10),dp(20),dp(10));EditText url=field(form,"ONVIF device service URL","http://IP/onvif/device_service",address,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);EditText user=field(form,"ONVIF username","admin","",InputType.TYPE_CLASS_TEXT);EditText pass=field(form,"ONVIF password","Device password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);form.addView(txt("Use an authorized device account. HTTPS or trusted LAN/VPN recommended. Enable ONVIF on the recorder first.",12,MUTED));ScrollView scroll=new ScrollView(this);scroll.addView(form);new AlertDialog.Builder(this).setTitle("Connect camera / NVR").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Connect",(a,b)->{String u=url.getText().toString().trim(),n=user.getText().toString(),pw=pass.getText().toString();work("Connecting to ONVIF services…",()->{Onvif c=new Onvif(u,n,pw);c.connect();return c;},this::onvifMenu);}).show();}
    void onvifMenu(Onvif c){new AlertDialog.Builder(this).setTitle("ONVIF device • "+c.endpoint.getHost()).setItems(new String[]{"Import live profiles / NVR channels","Browse recordings (experimental)"},(a,b)->{if(b==0)work("Reading available profiles…",c::profiles,entries->chooseProfiles(c,entries));else work("Reading recorder recordings…",c::recordings,entries->chooseRecording(c,entries));}).setNegativeButton("Close",null).show();}
    void chooseProfiles(Onvif c,java.util.List<Onvif.Entry> entries){if(entries.isEmpty()){toast("No Media1 profiles returned.");return;}String[] names=new String[entries.size()];boolean[] checked=new boolean[entries.size()];for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name+"  ("+entries.get(i).token+")";new AlertDialog.Builder(this).setTitle("Select channels / stream profiles").setMultiChoiceItems(names,checked,(a,b,value)->checked[b]=value).setNegativeButton("Cancel",null).setPositiveButton("Import",(a,b)->{java.util.ArrayList<Onvif.Entry> chosen=new java.util.ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(entries.get(i));if(chosen.isEmpty()){toast("Select at least one profile.");return;}if(chosen.size()>16){toast("Import up to 16 profiles at a time.");return;}work("Retrieving selected stream addresses…",()->{java.util.ArrayList<Device> found=new java.util.ArrayList<>();for(Onvif.Entry e:chosen){try{Device d=new Device(e.name,c.stream(e));d.onvif=c.endpoint.toString();d.profile=e.token;found.add(d);}catch(Exception ignored){}}return found;},found->{int before=devices.size();java.util.ArrayList<Device> original=new java.util.ArrayList<>(devices);for(Device d:found){boolean exists=false;for(int k=0;k<devices.size();k++){Device old=devices.get(k);if(old.url.equals(d.url)){exists=true;d.name=old.name;d.sub=old.sub;devices.set(k,d);break;}}if(!exists)devices.add(d);}int added=devices.size()-before;if(!save()){devices.clear();devices.addAll(original);return;}showHome();toast(added+" channels added; "+(chosen.size()-found.size())+" failed; "+(found.size()-added)+" already saved.");});}).show();}
    void chooseRecording(Onvif c,java.util.List<Onvif.Entry> entries){if(entries.isEmpty()){toast("No recordings returned by this recorder.");return;}String[] names=new String[entries.size()];for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name+" ("+entries.get(i).token+")";new AlertDialog.Builder(this).setTitle("Recorder recordings").setItems(names,(a,b)->{Onvif.Entry e=entries.get(b);work("Requesting replay stream…",()->c.replay(e),url->{replayName=e.name;replayUrl=url;showReplay();});}).setNegativeButton("Close",null).show();}
    void manualReplay(){LinearLayout f=vertical();f.setPadding(dp(20),dp(10),dp(20),dp(10));EditText u=field(f,"Recorder playback RTSP URL","rtsp://IP:554/recording","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);f.addView(txt("Enter a playback URL supplied by your recorder. It is not saved.",12,MUTED));new AlertDialog.Builder(this).setTitle("Open recorded stream").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Play",(a,b)->{String raw=u.getText().toString().trim();Uri parsed=Uri.parse(raw);if(!"rtsp".equalsIgnoreCase(parsed.getScheme())||parsed.getHost()==null){toast("Valid RTSP playback URL required.");return;}replayName="Recorder playback";replayUrl=raw;showReplay();}).show();}
    void showReplay(){live=false;full=false;reset();heading("RECORDING PLAYBACK","Experimental • Compatible RTSP replay");root.addView(button("Back to devices",this::showHome));root.addView(bold(replayName,16,GOLD));TextView status=txt("Connecting…",13,MUTED);root.addView(status);PlayerView pv=new PlayerView(this);pv.setUseController(true);root.addView(pv,new LinearLayout.LayoutParams(-1,0,1));ExoPlayer p=new ExoPlayer.Builder(this).build();players.add(p);pv.setPlayer(p);p.addListener(new Player.Listener(){public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY)status.setText("Recording stream ready");else if(state==Player.STATE_ENDED)status.setText("Playback ended");}public void onPlayerError(PlaybackException e){status.setText("Replay not supported by this player/recorder. Try the vendor playback URL.");}});try{p.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(replayUrl)));p.prepare();p.play();}catch(Exception e){status.setText("Invalid replay stream");}root.addView(txt("ONVIF clock-range playback and date/time search are not supported in V3. Some recorders require those extensions.",12,MUTED));}

    boolean validRtsp(Uri u){return "rtsp".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&!u.getHost().isEmpty()&&u.getFragment()==null&&u.getPort()!=0&&u.getPort()<=65535&&!u.toString().matches(".*\\s.*");}
    void gridPicker(){String[] labels={"1 camera","4 cameras","9 cameras","16 cameras (experimental)"};int[] sizes={1,4,9,16};new AlertDialog.Builder(this).setTitle("Live grid layout").setItems(labels,(a,b)->{count=sizes[b];if(count>=9)lowBandwidth=true;showLive();}).setNegativeButton("Cancel",null).show();}
    String streamFor(Device d){if(count==1||!lowBandwidth||d.sub.isEmpty())return d.url;Uri main=Uri.parse(d.url),sub=Uri.parse(d.sub);String auth=main.getEncodedUserInfo();return auth==null?sub.toString():sub.buildUpon().encodedAuthority(auth+"@"+sub.getEncodedAuthority()).build().toString();}
    void scanQr(){new com.google.zxing.integration.android.IntentIntegrator(this).setDesiredBarcodeFormats(com.google.zxing.integration.android.IntentIntegrator.QR_CODE).setPrompt("Scan an authorized camera connection QR").setBeepEnabled(false).setOrientationLocked(false).initiateScan();}
    void handleQr(String raw){if(raw.length()>4096){toast("QR payload too large.");return;}Uri u=Uri.parse(raw.trim());if(validRtsp(u)&&u.getUserInfo()==null){editDevice(-1,u.toString());return;}if(("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme()))&&u.getHost()!=null&&u.getUserInfo()==null&&u.getFragment()==null&&u.getPath()!=null&&u.getPath().contains("/onvif/")){onvifLogin(u.toString());return;}new AlertDialog.Builder(this).setTitle("Unsupported QR pairing format").setMessage("Only RTSP URLs without embedded credentials and ONVIF service URLs can be imported. Manufacturer serial-number QR codes require the official cloud integration. No connection was made.").setPositiveButton("OK",null).show();}
    void ptzDialog(Device d){if(d.onvif.isEmpty()||d.profile.isEmpty()){toast("Import this camera via ONVIF in V3 to enable PTZ controls.");return;}Uri uri=Uri.parse(d.url);String info=uri.getUserInfo();String[] creds=info==null?new String[]{"",""}:info.split(":",2);work("Connecting to PTZ service…",()->{Onvif c=new Onvif(d.onvif,creds[0],creds.length>1?creds[1]:"");c.connect();c.service(Onvif.PTZ);return c;},c->{LinearLayout panel=vertical();panel.setPadding(dp(16),dp(8),dp(16),dp(8));panel.addView(txt("Short movement steps • supported ONVIF PTZ profiles only",13,MUTED));java.util.concurrent.ExecutorService queue=java.util.concurrent.Executors.newSingleThreadExecutor();java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean(false);class Move {void run(float x,float y,float z){if(!busy.compareAndSet(false,true)){toast("Wait for the current movement.");return;}queue.execute(()->{try{c.nudge(d.profile,x,y,z);runOnUiThread(()->toast("PTZ command accepted"));}catch(Exception e){runOnUiThread(()->toast("PTZ command rejected or unsupported."));}finally{busy.set(false);}});}}Move move=new Move();LinearLayout top=horizontal();rowButton(top,"↑",()->move.run(0,.15f,0));panel.addView(top);LinearLayout mid=horizontal();rowButton(mid,"←",()->move.run(-.15f,0,0));rowButton(mid,"↓",()->move.run(0,-.15f,0));rowButton(mid,"→",()->move.run(.15f,0,0));panel.addView(mid);LinearLayout zoom=horizontal();rowButton(zoom,"Zoom −",()->move.run(0,0,-.1f));rowButton(zoom,"Zoom +",()->move.run(0,0,.1f));panel.addView(zoom);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("PTZ • "+d.name).setView(panel).setPositiveButton("Close",null).create();dialog.setOnDismissListener(a->queue.shutdown());dialog.show();});}
    void releasePlayers(){for(ExoPlayer p:players)p.release();players.clear();}
    @Override protected void onStop(){super.onStop();releasePlayers();}
    @Override protected void onStart(){super.onStart();if(replayUrl!=null&&players.isEmpty())showReplay();else if(live&&players.isEmpty())showLive();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(replayUrl!=null)showReplay();else if(live)showLive();else showHome();}
    @Override protected void onDestroy(){releasePlayers();if(pendingSnapshot!=null)pendingSnapshot.recycle();super.onDestroy();}
    @Override public void onBackPressed(){if(full){full=false;showLive();}else if(live||replayUrl!=null)showHome();else super.onBackPressed();}
}
