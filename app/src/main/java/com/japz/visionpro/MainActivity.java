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
    private Accounts accounts;
    private boolean master(){return accounts!=null&&accounts.master();}
    private boolean signedIn(){return accounts!=null&&accounts.current!=null;}
    private boolean masterOnly(){if(master())return true;toast("Master account permission required.");return false;}
    private boolean allowed(String permission){return accounts!=null&&accounts.allowed(permission);}

    private int selected=0, count=1;
    private String replayUrl=null, replayName="";
    private boolean lowBandwidth=true;
    private String search="", groupFilter=""; private boolean favoritesOnly=false;
    private final java.util.Map<String,String> lastState=new java.util.HashMap<>();
    private final java.util.Map<String,Long> lastTime=new java.util.HashMap<>();
    private LinearLayout deviceList;
    private String homeTab="All", page="Devices", recorderFilter="";
    private final ArrayList<String> events=new ArrayList<>();
    private void event(String message){events.add(0,new java.text.SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(new java.util.Date())+"  •  "+message);if(events.size()>100)events.remove(events.size()-1);}
    private android.content.SharedPreferences localProfile(){return getSharedPreferences("japz_local_profile",0);}
    private String profileName(){return signedIn()?accounts.current.optString("name","JAPZ User"):"JAPZ User";}

    private TextView deviceCount;
    private void state(Device d,String value){String previous=lastState.put(d.url,value);lastTime.put(d.url,System.currentTimeMillis());if(!value.equals(previous))event(d.name+" — "+value);}
    private String stateText(Device d){String value=lastState.get(d.url);if(value==null)return "Not checked this session";long age=Math.max(0,(System.currentTimeMillis()-lastTime.get(d.url))/1000);return value+" • "+(age<60?age+"s ago":age/60+"m ago");}
    private void animate(View v){v.setAlpha(0f);v.setTranslationY(dp(6));v.animate().alpha(1f).translationY(0f).setDuration(180).start();}

    private boolean live=false, full=false, mute=true, storageOK=true;
    private Bitmap pendingSnapshot;
    private static final int SAVE_IMAGE=41;
    static class Device {
        String name,url,sub="",onvif="",profile="",group=""; boolean favorite=false;
        Device(String n,String u){name=n;url=u;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        vault=new Vault(this);
        try { JSONArray a=new JSONArray(vault.load()); for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i); Device d=new Device(o.getString("name"),o.getString("url"));d.sub=o.optString("sub");d.onvif=o.optString("onvif");d.profile=o.optString("profile");d.group=o.optString("group");d.favorite=o.optBoolean("favorite");devices.add(d);} }
        catch(Exception e){storageOK=false;toast("Saved device storage could not be opened. No data was overwritten.");}
        accounts=new Accounts(this);
        showLogin();
        UpdateChecker.check(this,false);
    }
    private boolean save(){
        if(!masterOnly())return false;
        if(!storageOK){toast("Secure storage unavailable. Reinstall only if you accept losing saved devices."); return false;}
        try{JSONArray a=new JSONArray();for(Device d:devices){JSONObject o=new JSONObject();o.put("name",d.name);o.put("url",d.url);o.put("sub",d.sub);o.put("onvif",d.onvif);o.put("profile",d.profile);o.put("group",d.group);o.put("favorite",d.favorite);a.put(o);}vault.save(a.toString());return true;}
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

    void showLogin(){
        page="Login";live=false;full=false;replayUrl=null;reset();dashboardBackground();heading("JAPZ VISION PRO","SECURE CAMERA WORKSPACE");
        ScrollView scroll=new ScrollView(this);LinearLayout panel=vertical();panel.setPadding(dp(16),dp(18),dp(16),dp(18));scroll.addView(panel);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(accounts==null||!accounts.ready){panel.addView(bold("Account storage unavailable",20,WHITE));panel.addView(txt("Your account data cannot be opened. Nothing was reset. Contact the device owner.",14,MUTED));return;}
        boolean first=accounts.users.length()==0;
        panel.addView(bold(first?"Create Master account":"Welcome back",26,WHITE));gap(panel,8);panel.addView(txt(first?"Set up the single main owner of this Android device. Use your Gmail or other email address and a new JAPZ password.":"Sign in to your local JAPZ account. This is not Google account login.",14,MUTED));gap(panel,18);
        EditText name=first?field(panel,"Full name","Master account owner","",InputType.TYPE_CLASS_TEXT):null;
        EditText email=field(panel,"Email address","name@gmail.com","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);gap(panel,8);
        EditText password=field(panel,"JAPZ password","At least 8 characters","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText confirm=first?field(panel,"Confirm password","Repeat your JAPZ password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD):null;gap(panel,16);
        Button go=button(first?"Create Master account":"Sign in",()->{String p=password.getText().toString();try{
            if(first){if(!p.equals(confirm.getText().toString()))throw new IllegalArgumentException("Passwords do not match.");accounts.bootstrap(email.getText().toString(),name.getText().toString(),p);}
            else if(!accounts.login(email.getText().toString(),p)){toast("Sign-in failed. Check credentials or account status; after five failures wait 30 seconds.");return;}
            password.setText("");event("Signed in • "+(master()?"Master":"Viewer"));showHome();
        }catch(Exception e){toast(e instanceof IllegalArgumentException?e.getMessage():"Unable to open or save account securely.");}});
        go.setBackground(bg(GOLD,0));go.setTextColor(BG);panel.addView(go,lp(-1,dp(52)));gap(panel,12);
        panel.addView(txt(first?"Keep your JAPZ password safely. No email verification, cloud recovery or password-reset email is available.":"Accounts and camera credentials remain on this device. Ask your Master to reset a secondary user's password.",12,MUTED));gap(panel,8);
        panel.addView(button("Check application updates",()->UpdateChecker.check(this,true)));
        root.setFocusableInTouchMode(true);root.requestFocus();
    }
    void signOut(){releasePlayers();accounts.current=null;events.clear();search="";groupFilter="";recorderFilter="";homeTab="All";favoritesOnly=false;selected=0;count=1;mute=true;if(pendingSnapshot!=null){pendingSnapshot.recycle();pendingSnapshot=null;}showLogin();}
    void showUsers(){
        if(!masterOnly())return;page="Users";live=false;full=false;replayUrl=null;reset();dashboardBackground();heading("Master console","USER MANAGEMENT  /  LOCAL DEVICE");
        int enabled=0;for(int i=0;i<accounts.users.length();i++)if(accounts.users.optJSONObject(i).optBoolean("enabled"))enabled++;
        LinearLayout summary=vertical();summary.setPadding(dp(16),dp(14),dp(16),dp(14));summary.setBackground(bg(0xff373022,GOLD));summary.addView(bold(accounts.users.length()+" accounts  •  "+enabled+" enabled",20,GOLD));summary.addView(txt("One permanent Master • secondary users have live access to all saved cameras",12,WHITE));root.addView(summary);gap(root,10);
        LinearLayout bar=horizontal();rowButton(bar,"＋ Create user",()->editUser(null));rowButton(bar,"Back",this::showAccount);root.addView(bar);gap(root,8);
        ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        for(int i=0;i<accounts.users.length();i++){JSONObject u=accounts.users.optJSONObject(i);boolean owner=u.optBoolean("master");String email=u.optString("email");
            menuLine(list,u.optString("name")+"  •  "+(owner?"MASTER":u.optBoolean("enabled")?"VIEWER":"DISABLED"),email+(owner?"\nPermanent owner":"\nSnapshot: "+(u.optBoolean("snapshot")?"On":"Off")+"  •  PTZ: "+(u.optBoolean("ptz")?"On":"Off")),()->{if(owner)toast("Master cannot be disabled or deleted.");else editUser(email);});}
        navigation("Account");
    }
    CheckBox toggle(LinearLayout f,String text,boolean checked){CheckBox c=new CheckBox(this);c.setText(text);c.setTextColor(WHITE);c.setChecked(checked);f.addView(c);return c;}
    void editUser(String email){
        if(!masterOnly())return;boolean create=email==null;JSONObject u=create?null:accounts.find(email);if(!create&&(u==null||u.optBoolean("master")))return;
        LinearLayout f=vertical();f.setPadding(dp(18),dp(10),dp(18),dp(10));
        EditText name=create?field(f,"Full name","Secondary user","",InputType.TYPE_CLASS_TEXT):null;
        EditText address=create?field(f,"Email address","user@gmail.com","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS):null;
        if(!create)f.addView(bold(email,15,WHITE));
        EditText pass=field(f,create?"Password":"Reset password (optional)","At least 8 characters","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox enabled=toggle(f,"Account enabled",create||u.optBoolean("enabled"));if(create)enabled.setEnabled(false);
        CheckBox snapshot=toggle(f,"Allow snapshots",!create&&u.optBoolean("snapshot")),ptz=toggle(f,"Allow PTZ camera movement",!create&&u.optBoolean("ptz"));
        f.addView(txt("Live viewing of all saved cameras is allowed. Device changes, account management, recorder playback and credential editing remain Master-only.",12,MUTED));
        ScrollView sc=new ScrollView(this);sc.addView(f);
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(create?"Create secondary user":"Manage secondary user").setView(sc).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if(!create)builder.setNeutralButton("Delete",(x,y)->new AlertDialog.Builder(this).setTitle("Delete secondary account?").setMessage(email).setNegativeButton("Cancel",null).setPositiveButton("Delete",(b,c)->{try{accounts.modify(email,false,false,false,"",true);event("Secondary account deleted");showUsers();}catch(Exception e){toast("Could not delete account.");}}).show());
        AlertDialog dialog=builder.create();dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{
            if(create)accounts.add(address.getText().toString(),name.getText().toString(),pass.getText().toString(),snapshot.isChecked(),ptz.isChecked());
            else accounts.modify(email,enabled.isChecked(),snapshot.isChecked(),ptz.isChecked(),pass.getText().toString(),false);
            pass.setText("");event(create?"Secondary account created":"Secondary account updated");dialog.dismiss();showUsers();
        }catch(Exception e){toast(e instanceof IllegalArgumentException?e.getMessage():"Could not save user securely.");}});
    }
    void changePassword(){
        if(!signedIn())return;LinearLayout f=vertical();f.setPadding(dp(18),dp(12),dp(18),dp(12));int type=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;
        EditText old=field(f,"Current password","","",type),next=field(f,"New password","At least 8 characters","",type),confirm=field(f,"Repeat new password","","",type);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Change JAPZ password").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{if(!next.getText().toString().equals(confirm.getText().toString()))throw new IllegalArgumentException("Passwords do not match.");accounts.changePassword(old.getText().toString(),next.getText().toString());d.dismiss();toast("Password changed.");}catch(Exception e){toast(e instanceof IllegalArgumentException?e.getMessage():"Could not save password.");}});
    }

    void showHome(){
        if(!signedIn()){showLogin();return;}
        page="Devices";replayUrl=null;live=false;full=false;reset();dashboardBackground();
        LinearLayout header=horizontal();LinearLayout titles=vertical();
        titles.addView(txt("JAPZ  /  VISION PRO",11,GOLD));titles.addView(bold("Welcome Home",26,WHITE));titles.addView(txt(profileName()+"  •  "+(master()?"MASTER":"VIEWER"),12,MUTED));header.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        Button searchButton=button("⌕",()->{EditText q=new EditText(this);q.setSingleLine(true);q.setText(search);q.setHint("Camera or group name");new AlertDialog.Builder(this).setTitle("Search devices").setView(q).setNegativeButton("Cancel",null).setNeutralButton("Clear",(x,y)->{search="";renderDevices();}).setPositiveButton("Search",(x,y)->{search=q.getText().toString();renderDevices();}).show();});searchButton.setContentDescription("Search devices");header.addView(searchButton,lp(dp(48),dp(48)));
        Button add=button("＋",this::addMenu);add.setContentDescription("Add device");if(master())header.addView(add,lp(dp(48),dp(48)));root.addView(header);gap(root,13);
        LinearLayout quick=horizontal();quickCard(quick,"◉","Live view",()->{if(devices.isEmpty())toast("Add a camera first.");else{selected=0;count=1;showLive();}});quickCard(quick,"▦","Multi screens",()->{if(devices.isEmpty())toast("Add a camera first.");else gridPicker();});if(master())quickCard(quick,"◷","Playback",this::playbackMenu);else quickCard(quick,"◷","Activity",this::showEvents);root.addView(quick);gap(root,12);
        LinearLayout tabs=horizontal();for(String name:new String[]{"All","Cameras","Storage devices"}){Button b=button(name,()->{homeTab=name;recorderFilter="";groupFilter="";favoritesOnly=false;showHome();});b.setTextSize(12);b.setBackground(bg(homeTab.equals(name)?0xff403725:0xff17191e,homeTab.equals(name)?GOLD:0));b.setTextColor(homeTab.equals(name)?GOLD:MUTED);tabs.addView(b,new LinearLayout.LayoutParams(0,dp(46),name.equals("Storage devices")?1.5f:1f));}root.addView(tabs);gap(root,8);
        LinearLayout filter=horizontal();rowButton(filter,favoritesOnly?"★ Favorites":"☆ Favorites",()->{favoritesOnly=!favoritesOnly;homeTab="Cameras";showHome();});rowButton(filter,groupFilter.isEmpty()?"Groups":groupFilter,this::groupPicker);if(master())rowButton(filter,"Discover",this::discoverOnvif);root.addView(filter);gap(root,6);
        deviceCount=bold("MY DEVICES",13,GOLD);root.addView(deviceCount);gap(root,6);ScrollView scroll=new ScrollView(this);deviceList=vertical();scroll.addView(deviceList);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));renderDevices();
        navigation("Devices");animate(header);
    }
    void dashboardBackground(){GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff282318,0xff111319,0xff101114});root.setBackground(background);}
    void quickCard(LinearLayout row,String glyph,String title,Runnable action){LinearLayout card=vertical();card.setGravity(Gravity.CENTER);card.setBackground(bg(0xff26282e,0xff3e3a30));TextView icon=bold(glyph,24,GOLD);icon.setGravity(Gravity.CENTER);card.addView(icon);TextView label=txt(title,12,WHITE);label.setGravity(Gravity.CENTER);card.addView(label);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(82),1);p.setMargins(dp(3),0,dp(3),0);row.addView(card,p);card.setOnClickListener(v->action.run());}
    void navigation(String active){gap(root,8);LinearLayout nav=horizontal();nav.setPadding(dp(5),dp(5),dp(5),dp(5));nav.setBackground(bg(0xff292a30,0xff424044));String[] labels={"Devices","Events","Account"},icons={"⌂","◷","◎"};for(int i=0;i<labels.length;i++){String name=labels[i];boolean selectedTab=name.equals(active);LinearLayout item=vertical();item.setGravity(Gravity.CENTER);item.setBackground(bg(selectedTab?GOLD:0xff292a30,0));int color=selectedTab?BG:MUTED;TextView icon=bold(icons[i],22,color);icon.setGravity(Gravity.CENTER);item.addView(icon);TextView title=bold(name,12,color);title.setGravity(Gravity.CENTER);item.addView(title);nav.addView(item,new LinearLayout.LayoutParams(0,dp(57),1));item.setOnClickListener(v->{if(name.equals("Devices"))showHome();else if(name.equals("Events"))showEvents();else showAccount();});}root.addView(nav);}
    void addMenu(){if(!masterOnly())return;new AlertDialog.Builder(this).setTitle("Add your device").setItems(new String[]{"IP camera / RTSP address","Scan connection QR code","Discover ONVIF devices","DVR / NVR — ONVIF profiles"},(a,b)->{if(b==0)editDevice(-1);else if(b==1)scanQr();else if(b==2)discoverOnvif();else onvifLogin("http://192.168.1.10/onvif/device_service");}).setNegativeButton("Close",null).show();}
    void showEvents(){if(!signedIn()){showLogin();return;}page="Events";replayUrl=null;live=false;full=false;reset();dashboardBackground();heading("Events","LOCAL ACTIVITY  /  THIS SESSION");LinearLayout bar=horizontal();rowButton(bar,"Refresh",this::showEvents);if(master())rowButton(bar,"Clear log",()->new AlertDialog.Builder(this).setTitle("Clear local activity?").setNegativeButton("Cancel",null).setPositiveButton("Clear",(a,b)->{events.clear();showEvents();}).show());root.addView(bar);gap(root,8);ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));list.addView(txt("Stream and connection activity • not motion detection alerts",12,MUTED));gap(list,8);if(events.isEmpty())menuLine(list,"No activity yet","Watch a camera or run a connection test",()->{});else for(String e:events){TextView t=txt(e,14,WHITE);t.setPadding(dp(12),dp(14),dp(12),dp(14));t.setBackground(bg(PANEL,0));list.addView(t);gap(list,7);}navigation("Events");}
    void menuLine(LinearLayout list,String name,String detail,Runnable action){LinearLayout row=horizontal();row.setPadding(dp(14),dp(13),dp(14),dp(13));row.setBackground(bg(PANEL,0xff38383c));LinearLayout words=vertical();words.addView(bold(name,16,WHITE));if(!detail.isEmpty())words.addView(txt(detail,12,MUTED));row.addView(words,new LinearLayout.LayoutParams(0,-2,1));row.addView(txt("›",25,GOLD));list.addView(row);gap(list,8);row.setOnClickListener(v->action.run());}
    void showAccount(){if(!signedIn()){showLogin();return;}page="Account";replayUrl=null;live=false;full=false;reset();dashboardBackground();heading(profileName(),(master()?"MASTER ACCOUNT":"SECONDARY USER")+"  •  JAPZ VISION PRO");ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout plan=vertical();plan.setPadding(dp(16),dp(16),dp(16),dp(16));plan.setBackground(bg(0xff373022,GOLD));plan.addView(bold("JAPZ FREE  /  LOCAL EDITION",18,GOLD));gap(plan,5);plan.addView(txt(accounts.current.optString("email"),14,WHITE));gap(plan,4);plan.addView(txt((master()?"Full administration":"Live-view access • restricted settings")+"  •  Local account",13,WHITE));list.addView(plan);gap(list,12);
        if(master())menuLine(list,"Master console","Create users • manage privileges • enable / disable",this::showUsers);
        menuLine(list,"Change password","Protect your local account",this::changePassword);
        menuLine(list,"Switch account / Sign out","Return to secure email login",this::signOut);
        menuLine(list,"Settings","Connection and update preferences",this::settingsMenu);if(allowed("snapshot"))menuLine(list,"My album","Open a saved snapshot",this::openAlbum);menuLine(list,"Security center","Encrypted device storage and safe connections",()->new AlertDialog.Builder(this).setTitle("Security center").setMessage("Saved camera credentials are encrypted with Android Keystore. Use trusted LAN or VPN. RTSP itself may be unencrypted. Only connect to devices you own or are authorized to monitor.").setPositiveButton("OK",null).show());
        menuLine(list,"Check for updates","V8.0 • official GitHub releases",()->UpdateChecker.check(this,true));menuLine(list,"Help center","Connection, playback and compatibility",()->new AlertDialog.Builder(this).setTitle("Connection help").setMessage("Add a camera using its RTSP stream address or discover ONVIF on the same network. Import recorder profiles to create a storage device card. Use H.264 and a low-resolution substream for multi-view. Cloud serial-number pairing and motion notifications are not supported.").setPositiveButton("OK",null).show());
        menuLine(list,"About JAPZ Vision Pro","V8.0 • Android local edition",()->new AlertDialog.Builder(this).setTitle("JAPZ Vision Pro").setMessage("Version 8.0 — free local CCTV client. Camera compatibility depends on the recorder, firmware and codec.").setPositiveButton("OK",null).show());navigation("Account");}
    void openAlbum(){if(!allowed("snapshot"))return;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");try{startActivityForResult(intent,72);}catch(Exception e){toast("No image picker available.");}}
    String recorderKey(Device d){return d.onvif.isEmpty()?"":d.onvif;}
    void renderRecorders(){java.util.LinkedHashMap<String,ArrayList<Device>> groups=new java.util.LinkedHashMap<>();for(Device d:devices)if(!recorderKey(d).isEmpty())groups.computeIfAbsent(recorderKey(d),k->new ArrayList<>()).add(d);int shown=0;for(java.util.Map.Entry<String,ArrayList<Device>> entry:groups.entrySet()){String key=entry.getKey();ArrayList<Device> channels=entry.getValue();Device first=channels.get(0);String label=first.group.isEmpty()?"ONVIF device • "+Uri.parse(key).getHost():first.group;if(!search.isEmpty()&&!(label+" "+first.name).toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)))continue;shown++;menuLine(deviceList,"▤  "+label,channels.size()+" imported stream profiles",()->{recorderFilter=key;homeTab="Cameras";groupFilter="";favoritesOnly=false;search="";showHome();});}deviceCount.setText("STORAGE / ONVIF DEVICES  •  "+shown);if(shown==0)menuLine(deviceList,"No imported recorders","Add DVR / NVR using ONVIF",this::addMenu);}
    void groupPicker(){java.util.TreeSet<String> groups=new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);for(Device d:devices)if(!d.group.isEmpty())groups.add(d.group);java.util.ArrayList<String> names=new java.util.ArrayList<>();names.add("All groups");names.addAll(groups);new AlertDialog.Builder(this).setTitle("Camera groups").setItems(names.toArray(new String[0]),(a,b)->{groupFilter=b==0?"":names.get(b);recorderFilter="";homeTab="Cameras";showHome();}).setNegativeButton("Close",null).show();}
    void settingsMenu(){if(!master()){UpdateChecker.settings(this);return;}new AlertDialog.Builder(this).setTitle("JAPZ settings").setItems(new String[]{"Scan connection QR","Check for update","Update settings","Clear filters","About / compatibility"},(a,b)->{if(b==0)scanQr();else if(b==1)UpdateChecker.check(this,true);else if(b==2)UpdateChecker.settings(this);else if(b==3){search="";groupFilter="";recorderFilter="";favoritesOnly=false;homeTab="All";showHome();}else new AlertDialog.Builder(this).setTitle("JAPZ Vision Pro V8").setMessage("Local RTSP and ONVIF camera / NVR monitoring. Use trusted Wi-Fi or a VPN. Manufacturer cloud pairing, two-way audio and time-range recording search are not implemented. Multi-view depends on device decoder capacity.").setPositiveButton("OK",null).show();}).setNegativeButton("Close",null).show();}
    void playbackMenu(){if(!masterOnly())return;new AlertDialog.Builder(this).setTitle("Recording center").setItems(new String[]{"Browse ONVIF recordings","Open recorder playback URL"},(a,b)->{if(b==0)onvifLogin("http://192.168.1.10/onvif/device_service");else manualReplay();}).setNegativeButton("Close",null).show();}
    void renderDevices(){if(deviceList==null)return;deviceList.removeAllViews();if(homeTab.equals("Storage devices")){renderRecorders();return;}int shown=0;String q=search.trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<devices.size();i++){final int pos=i;Device d=devices.get(i);if(!recorderFilter.isEmpty()&&!recorderFilter.equals(recorderKey(d)))continue;if(favoritesOnly&&!d.favorite)continue;if(!groupFilter.isEmpty()&&!groupFilter.equalsIgnoreCase(d.group))continue;if(!q.isEmpty()&&!(d.name+" "+d.group).toLowerCase(Locale.ROOT).contains(q))continue;shown++;
            LinearLayout card=vertical();card.setPadding(dp(12),dp(10),dp(12),dp(7));card.setBackground(bg(PANEL,0xff393a3e));LinearLayout top=horizontal();
            LinearLayout title=vertical();title.addView(bold(d.name,17,WHITE));Uri u=Uri.parse(d.url);title.addView(txt((d.group.isEmpty()?"Ungrouped":d.group)+(master()?"  •  "+(u.getHost()==null?"RTSP":u.getHost()):""),12,MUTED));top.addView(title,new LinearLayout.LayoutParams(0,-2,1));Button star=button(d.favorite?"★":"☆",()->{boolean old=d.favorite;d.favorite=!old;if(!save())d.favorite=old;renderDevices();});if(master())top.addView(star,lp(dp(46),dp(44)));card.addView(top);
            card.addView(txt(stateText(d),11,lastState.containsKey(d.url)&&lastState.get(d.url).equals("Last stream: live")?0xff78d7a6:MUTED));
            LinearLayout actions=horizontal();rowButton(actions,"Watch",()->{selected=pos;count=1;showLive();});if(master())rowButton(actions,"Edit",()->editDevice(pos));if(master())rowButton(actions,"More",()->new AlertDialog.Builder(this).setTitle(d.name).setItems(new String[]{"Test RTSP port","Remove camera"},(a,b)->{if(b==0)testDevice(d);else new AlertDialog.Builder(this).setTitle("Remove camera?").setMessage(d.name).setNegativeButton("Cancel",null).setPositiveButton("Remove",(x,y)->{Device old=devices.remove(pos);if(!save())devices.add(pos,old);showHome();}).show();}).setNegativeButton("Close",null).show());card.addView(actions);deviceList.addView(card);gap(deviceList,7);
        }
        deviceCount.setText((recorderFilter.isEmpty()?"MY DEVICES":"RECORDER CHANNELS")+"  •  "+shown+" / "+devices.size());
        if(shown==0){TextView empty=txt(devices.isEmpty()?"No cameras yet. Add an RTSP device or discover cameras on your network.":"No matching cameras. Change the filters.",15,MUTED);empty.setPadding(dp(16),dp(24),dp(16),dp(24));empty.setBackground(bg(PANEL,0));deviceList.addView(empty);}
    }
    void testDevice(Device d){if(!masterOnly())return;work("Checking RTSP port reachability…",()->{Uri uri=Uri.parse(d.url);int port=uri.getPort()<0?554:uri.getPort();try(java.net.Socket sock=new java.net.Socket()){sock.connect(new java.net.InetSocketAddress(uri.getHost(),port),3500);return true;}catch(Exception e){return false;}},ok->{state(d,ok?"RTSP port reachable":"RTSP port unreachable");renderDevices();toast(ok?"Port reachable; use Watch to verify video and credentials.":"Port unreachable. Check network, IP and RTSP port.");});}
    EditText field(LinearLayout l,String label,String hint,String value,int type){l.addView(txt(label,13,GOLD));EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);e.setInputType(type);e.setTextColor(WHITE);e.setHintTextColor(MUTED);l.addView(e);return e;}
    void editDevice(int index){editDevice(index,"");}
    void editDevice(int index,String scanned){if(!masterOnly())return;
        if(!storageOK){toast("Secure storage unavailable.");return;}
        Device old=index<0?new Device("",""):devices.get(index);Uri existing=Uri.parse(old.url);
        LinearLayout form=vertical();form.setPadding(dp(20),dp(10),dp(20),dp(10));
        EditText name=field(form,"Camera / NVR channel name","Entrance / NVR CH 1",old.name,InputType.TYPE_CLASS_TEXT);
        EditText group=field(form,"Camera group","Home / Office / Warehouse",old.group,InputType.TYPE_CLASS_TEXT);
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
            Device d=new Device(n,u.toString());d.group=group.getText().toString().trim();d.favorite=old.favorite;d.sub=subRaw;if(index>=0&&old.url.equals(d.url)){d.onvif=old.onvif;d.profile=old.profile;}if(index<0)devices.add(d);else devices.set(index,d);if(save()){dialog.dismiss();showHome();}else{if(index<0)devices.remove(devices.size()-1);else devices.set(index,old);}
        });
    }
    void showLive(){if(!signedIn()){showLogin();return;}if(devices.isEmpty()){showHome();return;}live=true;selected=Math.max(0,Math.min(selected,devices.size()-1));reset();
        if(!full){heading("LIVE MONITOR","JAPZ VISION PRO  /  RTSP");}
        LinearLayout nav=horizontal();rowButton(nav,full?"Exit full":"Devices",()->{if(full){full=false;showLive();}else showHome();});rowButton(nav,count+"-view",this::gridPicker);rowButton(nav,mute?"Sound on":"Mute",()->{mute=!mute;for(int i=0;i<players.size();i++)players.get(i).setVolume(!mute&&i==0?1f:0f);((Button)nav.getChildAt(2)).setText(mute?"Sound on":"Mute");});if(!full)rowButton(nav,"Full screen",()->{full=true;showLive();});root.addView(nav);gap(root,5);
        int rows=(int)Math.sqrt(count),cols=rows;LinearLayout grid=vertical();root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        for(int r=0;r<rows;r++){LinearLayout line=horizontal();grid.addView(line,new LinearLayout.LayoutParams(-1,0,1));for(int c=0;c<cols;c++){int i=selected+r*cols+c;LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);p.setMargins(dp(2),dp(2),dp(2),dp(2));line.addView(i<devices.size()?tile(i):emptyTile(),p);}}
        if(!full){LinearLayout quality=horizontal();rowButton(quality,lowBandwidth?"Quality: Auto / low":"Quality: Main",()->{lowBandwidth=!lowBandwidth;showLive();});if(count==1&&allowed("ptz"))rowButton(quality,"PTZ",()->ptzDialog(devices.get(selected)));root.addView(quality);LinearLayout bottom=horizontal();rowButton(bottom,"Previous",()->{selected=Math.max(0,selected-count);showLive();});rowButton(bottom,"Reconnect",this::showLive);rowButton(bottom,"Next",()->{if(selected+count<devices.size()){selected+=count;showLive();}});root.addView(bottom);root.addView(txt("Channels "+(selected+1)+"–"+Math.min(selected+count,devices.size())+" of "+devices.size()+"  •  Audio: first channel only",11,MUTED));}
    }
    LinearLayout emptyTile(){LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER);tile.setBackground(bg(PANEL,0));tile.addView(txt("No channel",13,MUTED));return tile;}
    LinearLayout tile(int index){Device d=devices.get(index);LinearLayout card=vertical();card.setBackground(bg(PANEL,0));TextView name=bold(d.name,14,WHITE);name.setSingleLine(true);name.setPadding(dp(4),dp(2),dp(4),dp(2));if(count>=9)name.setTextSize(10);card.addView(name);TextView status=txt("Connecting…",11,GOLD);status.setPadding(dp(7),0,dp(7),dp(4));if(count<=4)card.addView(status);
        PlayerView pv=new PlayerView(this);pv.setUseController(false);pv.setKeepScreenOn(true);card.addView(pv,new LinearLayout.LayoutParams(-1,0,1));
        ExoPlayer player=new ExoPlayer.Builder(this).build();players.add(player);pv.setPlayer(player);player.setVolume(!mute&&index==selected?1f:0f);player.addListener(new Player.Listener(){public void onPlaybackStateChanged(int state){if(state==Player.STATE_BUFFERING)status.setText("Buffering…");else if(state==Player.STATE_READY)status.setText("Stream ready");else if(state==Player.STATE_ENDED)status.setText("Stream ended — reconnect");}public void onIsPlayingChanged(boolean playing){if(playing){status.setText("● LIVE");state(d,"Last stream: live");}}public void onPlayerError(PlaybackException e){status.setText("Stream unavailable • check network / H.264 / login");state(d,"Last stream: error");}});
        try{player.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(streamFor(d))));player.prepare();player.play();}catch(Exception e){status.setText("Invalid or unsupported stream");state(d,"Last stream: error");}
        if(count<=4){LinearLayout controls=horizontal();if(allowed("snapshot"))rowButton(controls,"Snapshot",()->snapshot(pv,player));if(count>1)rowButton(controls,"Expand",()->{selected=index;count=1;showLive();});card.addView(controls);}else{pv.setOnClickListener(v->{selected=index;count=1;showLive();});name.setOnClickListener(v->{selected=index;count=1;showLive();});}return card;
    }
    void snapshot(PlayerView view,ExoPlayer player){if(!allowed("snapshot")){toast("Snapshot permission required.");return;}if(player.getPlaybackState()!=Player.STATE_READY||!(view.getVideoSurfaceView() instanceof SurfaceView)){toast("Wait for a live camera image.");return;}SurfaceView surface=(SurfaceView)view.getVideoSurfaceView();if(surface.getWidth()<=0||surface.getHeight()<=0){toast("No camera frame available.");return;}
        Bitmap bitmap=Bitmap.createBitmap(surface.getWidth(),surface.getHeight(),Bitmap.Config.ARGB_8888);try{PixelCopy.request(surface,bitmap,result->{if(result!=PixelCopy.SUCCESS){bitmap.recycle();toast("Snapshot failed. Camera may restrict capture.");return;}if(pendingSnapshot!=null)pendingSnapshot.recycle();pendingSnapshot=bitmap;Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png").putExtra(Intent.EXTRA_TITLE,"JAPZ_"+System.currentTimeMillis()+".png");try{startActivityForResult(intent,SAVE_IMAGE);}catch(Exception e){pendingSnapshot.recycle();pendingSnapshot=null;toast("No file picker available.");}},handler);}catch(Exception e){bitmap.recycle();toast("Snapshot not available.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(!signedIn()){if(pendingSnapshot!=null){pendingSnapshot.recycle();pendingSnapshot=null;}return;}if(request==72){if(result==RESULT_OK&&data!=null&&data.getData()!=null){try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(data.getData(),"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){toast("No image viewer available.");}}return;}com.google.zxing.integration.android.IntentResult scan=com.google.zxing.integration.android.IntentIntegrator.parseActivityResult(request,result,data);if(scan!=null){if(scan.getContents()!=null)handleQr(scan.getContents());return;}if(request==SAVE_IMAGE&&pendingSnapshot!=null){if(!allowed("snapshot")){pendingSnapshot.recycle();pendingSnapshot=null;return;}try{if(result==RESULT_OK&&data!=null&&data.getData()!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null||!pendingSnapshot.compress(Bitmap.CompressFormat.PNG,100,out))throw new Exception();}toast("Snapshot saved.");}}catch(Exception e){toast("Could not save snapshot.");}finally{pendingSnapshot.recycle();pendingSnapshot=null;}}}

    interface Job<T>{T run() throws Exception;}
    interface Done<T>{void accept(T result);}
    <T> void work(String label,Job<T> job,Done<T> done){
        android.app.ProgressDialog p=new android.app.ProgressDialog(this);p.setMessage(label);p.setCancelable(false);p.show();
        new Thread(()->{try{T result=job.run();runOnUiThread(()->{if(isFinishing()||isDestroyed())return;p.dismiss();done.accept(result);});}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;p.dismiss();String m=e instanceof java.io.IOException?e.getMessage():"Check device address, ONVIF login and network.";new AlertDialog.Builder(this).setTitle("Connection unsuccessful").setMessage(m==null?"Check network and camera permissions.":m.replaceAll("(?i)rtsp://[^\\s]+","[stream address]")).setPositiveButton("OK",null).show();});}}).start();
    }
    void discoverOnvif(){if(!masterOnly())return;work("Discovering cameras on your local network…",()->{android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);android.net.wifi.WifiManager.MulticastLock lock=wifi==null?null:wifi.createMulticastLock("JAPZ-ONVIF");try{if(lock!=null)lock.acquire();return Onvif.discover();}finally{if(lock!=null&&lock.isHeld())lock.release();}},results->{if(results.isEmpty()){new AlertDialog.Builder(this).setTitle("No ONVIF replies").setMessage("Connect to the same network, enable ONVIF and check Wi-Fi isolation. You can also enter the service address manually.").setPositiveButton("Manual",(a,b)->onvifLogin("http://")).setNegativeButton("Close",null).show();return;}new AlertDialog.Builder(this).setTitle("Discovered devices — choose yours").setItems(results.toArray(new String[0]),(a,b)->onvifLogin(results.get(b))).setNegativeButton("Cancel",null).show();});}
    void onvifLogin(String address){if(!masterOnly())return;LinearLayout form=vertical();form.setPadding(dp(20),dp(10),dp(20),dp(10));EditText url=field(form,"ONVIF device service URL","http://IP/onvif/device_service",address,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);EditText user=field(form,"ONVIF username","admin","",InputType.TYPE_CLASS_TEXT);EditText pass=field(form,"ONVIF password","Device password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);form.addView(txt("Use an authorized device account. HTTPS or trusted LAN/VPN recommended. Enable ONVIF on the recorder first.",12,MUTED));ScrollView scroll=new ScrollView(this);scroll.addView(form);new AlertDialog.Builder(this).setTitle("Connect camera / NVR").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Connect",(a,b)->{String u=url.getText().toString().trim(),n=user.getText().toString(),pw=pass.getText().toString();work("Connecting to ONVIF services…",()->{Onvif c=new Onvif(u,n,pw);c.connect();return c;},this::onvifMenu);}).show();}
    void onvifMenu(Onvif c){if(!masterOnly())return;new AlertDialog.Builder(this).setTitle("ONVIF device • "+c.endpoint.getHost()).setItems(new String[]{"Import live profiles / NVR channels","Browse recordings (experimental)"},(a,b)->{if(b==0)work("Reading available profiles…",c::profiles,entries->chooseProfiles(c,entries));else work("Reading recorder recordings…",c::recordings,entries->chooseRecording(c,entries));}).setNegativeButton("Close",null).show();}
    void chooseProfiles(Onvif c,java.util.List<Onvif.Entry> entries){if(!masterOnly())return;if(entries.isEmpty()){toast("No Media1 profiles returned.");return;}String[] names=new String[entries.size()];boolean[] checked=new boolean[entries.size()];for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name+"  ("+entries.get(i).token+")";new AlertDialog.Builder(this).setTitle("Select channels / stream profiles").setMultiChoiceItems(names,checked,(a,b,value)->checked[b]=value).setNegativeButton("Cancel",null).setPositiveButton("Import",(a,b)->{java.util.ArrayList<Onvif.Entry> chosen=new java.util.ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(entries.get(i));if(chosen.isEmpty()){toast("Select at least one profile.");return;}if(chosen.size()>16){toast("Import up to 16 profiles at a time.");return;}work("Retrieving selected stream addresses…",()->{java.util.ArrayList<Device> found=new java.util.ArrayList<>();for(Onvif.Entry e:chosen){try{Device d=new Device(e.name,c.stream(e));d.onvif=c.endpoint.toString();d.profile=e.token;d.group="Recorder "+c.endpoint.getHost();found.add(d);}catch(Exception ignored){}}return found;},found->{int before=devices.size();java.util.ArrayList<Device> original=new java.util.ArrayList<>(devices);for(Device d:found){boolean exists=false;for(int k=0;k<devices.size();k++){Device old=devices.get(k);if(old.url.equals(d.url)){exists=true;d.name=old.name;d.sub=old.sub;d.group=old.group;d.favorite=old.favorite;devices.set(k,d);break;}}if(!exists)devices.add(d);}int added=devices.size()-before;if(!save()){devices.clear();devices.addAll(original);return;}showHome();toast(added+" channels added; "+(chosen.size()-found.size())+" failed; "+(found.size()-added)+" already saved.");});}).show();}
    void chooseRecording(Onvif c,java.util.List<Onvif.Entry> entries){if(!masterOnly())return;if(entries.isEmpty()){toast("No recordings returned by this recorder.");return;}String[] names=new String[entries.size()];for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name+" ("+entries.get(i).token+")";new AlertDialog.Builder(this).setTitle("Recorder recordings").setItems(names,(a,b)->{Onvif.Entry e=entries.get(b);work("Requesting replay stream…",()->c.replay(e),url->{replayName=e.name;replayUrl=url;showReplay();});}).setNegativeButton("Close",null).show();}
    void manualReplay(){if(!masterOnly())return;LinearLayout f=vertical();f.setPadding(dp(20),dp(10),dp(20),dp(10));EditText u=field(f,"Recorder playback RTSP URL","rtsp://IP:554/recording","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);f.addView(txt("Enter a playback URL supplied by your recorder. It is not saved.",12,MUTED));new AlertDialog.Builder(this).setTitle("Open recorded stream").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Play",(a,b)->{String raw=u.getText().toString().trim();Uri parsed=Uri.parse(raw);if(!"rtsp".equalsIgnoreCase(parsed.getScheme())||parsed.getHost()==null){toast("Valid RTSP playback URL required.");return;}replayName="Recorder playback";replayUrl=raw;showReplay();}).show();}
    void showReplay(){if(!masterOnly())return;live=false;full=false;reset();heading("RECORDING PLAYBACK","Experimental • Compatible RTSP replay");root.addView(button("Back to devices",this::showHome));root.addView(bold(replayName,16,GOLD));TextView status=txt("Connecting…",13,MUTED);root.addView(status);PlayerView pv=new PlayerView(this);pv.setUseController(true);root.addView(pv,new LinearLayout.LayoutParams(-1,0,1));ExoPlayer p=new ExoPlayer.Builder(this).build();players.add(p);pv.setPlayer(p);p.addListener(new Player.Listener(){public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY)status.setText("Recording stream ready");else if(state==Player.STATE_ENDED)status.setText("Playback ended");}public void onPlayerError(PlaybackException e){status.setText("Replay not supported by this player/recorder. Try the vendor playback URL.");}});try{p.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(replayUrl)));p.prepare();p.play();}catch(Exception e){status.setText("Invalid replay stream");}root.addView(txt("ONVIF clock-range playback and date/time search are not supported in this version. Some recorders require those extensions.",12,MUTED));}

    boolean validRtsp(Uri u){return "rtsp".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&!u.getHost().isEmpty()&&u.getFragment()==null&&u.getPort()!=0&&u.getPort()<=65535&&!u.toString().matches(".*\\s.*");}
    void gridPicker(){if(!signedIn())return;String[] labels={"1 camera","4 cameras","9 cameras","16 cameras (experimental)"};int[] sizes={1,4,9,16};new AlertDialog.Builder(this).setTitle("Live grid layout").setItems(labels,(a,b)->{count=sizes[b];if(count>=9)lowBandwidth=true;showLive();}).setNegativeButton("Cancel",null).show();}
    String streamFor(Device d){if(count==1||!lowBandwidth||d.sub.isEmpty())return d.url;Uri main=Uri.parse(d.url),sub=Uri.parse(d.sub);String auth=main.getEncodedUserInfo();return auth==null?sub.toString():sub.buildUpon().encodedAuthority(auth+"@"+sub.getEncodedAuthority()).build().toString();}
    void scanQr(){if(!masterOnly())return;new com.google.zxing.integration.android.IntentIntegrator(this).setDesiredBarcodeFormats(com.google.zxing.integration.android.IntentIntegrator.QR_CODE).setPrompt("Scan an authorized camera connection QR").setBeepEnabled(false).setOrientationLocked(false).initiateScan();}
    void handleQr(String raw){if(!masterOnly())return;if(raw.length()>4096){toast("QR payload too large.");return;}Uri u=Uri.parse(raw.trim());if(validRtsp(u)&&u.getUserInfo()==null){editDevice(-1,u.toString());return;}if(("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme()))&&u.getHost()!=null&&u.getUserInfo()==null&&u.getFragment()==null&&u.getPath()!=null&&u.getPath().contains("/onvif/")){onvifLogin(u.toString());return;}new AlertDialog.Builder(this).setTitle("Unsupported QR pairing format").setMessage("Only RTSP URLs without embedded credentials and ONVIF service URLs can be imported. Manufacturer serial-number QR codes require the official cloud integration. No connection was made.").setPositiveButton("OK",null).show();}
    void ptzDialog(Device d){if(!allowed("ptz")){toast("PTZ permission required.");return;}if(d.onvif.isEmpty()||d.profile.isEmpty()){toast("Import this camera via ONVIF to enable PTZ controls.");return;}Uri uri=Uri.parse(d.url);String info=uri.getUserInfo();String[] creds=info==null?new String[]{"",""}:info.split(":",2);work("Connecting to PTZ service…",()->{Onvif c=new Onvif(d.onvif,creds[0],creds.length>1?creds[1]:"");c.connect();c.service(Onvif.PTZ);return c;},c->{LinearLayout panel=vertical();panel.setPadding(dp(16),dp(8),dp(16),dp(8));panel.addView(txt("Short movement steps • supported ONVIF PTZ profiles only",13,MUTED));java.util.concurrent.ExecutorService queue=java.util.concurrent.Executors.newSingleThreadExecutor();java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean(false);class Move {void run(float x,float y,float z){if(!busy.compareAndSet(false,true)){toast("Wait for the current movement.");return;}queue.execute(()->{try{c.nudge(d.profile,x,y,z);runOnUiThread(()->toast("PTZ command accepted"));}catch(Exception e){runOnUiThread(()->toast("PTZ command rejected or unsupported."));}finally{busy.set(false);}});}}Move move=new Move();LinearLayout top=horizontal();rowButton(top,"↑",()->move.run(0,.15f,0));panel.addView(top);LinearLayout mid=horizontal();rowButton(mid,"←",()->move.run(-.15f,0,0));rowButton(mid,"↓",()->move.run(0,-.15f,0));rowButton(mid,"→",()->move.run(.15f,0,0));panel.addView(mid);LinearLayout zoom=horizontal();rowButton(zoom,"Zoom −",()->move.run(0,0,-.1f));rowButton(zoom,"Zoom +",()->move.run(0,0,.1f));panel.addView(zoom);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("PTZ • "+d.name).setView(panel).setPositiveButton("Close",null).create();dialog.setOnDismissListener(a->queue.shutdown());dialog.show();});}
    void releasePlayers(){for(ExoPlayer p:players)p.release();players.clear();}
    @Override protected void onStop(){super.onStop();releasePlayers();}
    @Override protected void onStart(){super.onStart();if(replayUrl!=null&&players.isEmpty())showReplay();else if(live&&players.isEmpty())showLive();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(replayUrl!=null)showReplay();else if(live)showLive();else if(!signedIn())showLogin();else if(page.equals("Account"))showAccount();else if(page.equals("Events"))showEvents();else if(page.equals("Users"))showUsers();else showHome();}
    @Override protected void onDestroy(){releasePlayers();if(pendingSnapshot!=null)pendingSnapshot.recycle();super.onDestroy();}
    @Override public void onBackPressed(){if(full){full=false;showLive();}else if(!signedIn())super.onBackPressed();else if(live||replayUrl!=null||!page.equals("Devices")||!recorderFilter.isEmpty()){recorderFilter="";showHome();}else super.onBackPressed();}
}
