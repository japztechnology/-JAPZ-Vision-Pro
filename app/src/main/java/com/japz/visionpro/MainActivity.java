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
    private CentralSession central;
    private boolean onlineMode;
    String storageScope(){return central==null?null:central.scope;}
    private boolean foreground, checking;
    private AlertDialog centralCheckDialog;
    private final Runnable centralPoll=()->verifyCentral(false);
    private void centralExit(String reason){
        foreground=false;handler.removeCallbacks(centralPoll);releasePlayers();
        if(centralCheckDialog!=null){centralCheckDialog.dismiss();centralCheckDialog=null;}
        CentralSession old=central;BiometricAccess.clear(this);if(CentralSession.current==old)CentralSession.current=null;
        if(old!=null)new Thread(old::logout).start();
        if(!reason.isEmpty())toast(reason);
        startActivity(new Intent(this,CentralActivity.class).putExtra("email",old==null?"":old.email).putExtra("local_signin",old!=null&&old.local()).putExtra("signed_out",reason.isEmpty()).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK));finish();
    }
    private void verifyCentral(boolean resume){
        if(!onlineMode||!foreground||checking||isFinishing())return;
        if(central==null||CentralSession.current!=central){centralExit("Sign in to your central account.");return;}
        checking=true;
        if(resume){centralCheckDialog=new AlertDialog.Builder(this).setMessage("Checking central account…").setCancelable(false).create();centralCheckDialog.show();}
        new Thread(()->{boolean ok=false,rejected=false;try{central.check();ok=true;}catch(Exception error){String message=error.getMessage();rejected=message!=null&&(message.contains("(401)")||message.contains("(403)")||message.equals("Account unavailable."));}final boolean valid=ok,denied=rejected;runOnUiThread(()->{checking=false;if(isFinishing()||isDestroyed())return;if(centralCheckDialog!=null){centralCheckDialog.dismiss();centralCheckDialog=null;}if(!foreground)return;if(!valid){if(!denied&&BiometricAccess.enabled(this)){lockWorkspace(true);return;}centralExit("Account session expired, disabled or service unavailable.");return;}if(replayUrl!=null&&players.isEmpty())showReplay();else if(live&&players.isEmpty()&&inlineLive==null&&gridStreams.isEmpty())showLive();schedulePreviews();handler.removeCallbacks(centralPoll);handler.postDelayed(centralPoll,60000);});}).start();
    }

    private Accounts accounts;
    private boolean master(){return accounts!=null&&accounts.master();}
    private boolean signedIn(){return central!=null&&CentralSession.current==central&&accounts!=null&&accounts.current!=null;}
    private boolean masterOnly(){if(master())return true;toast("Camera owner permission required.");return false;}
    private boolean allowed(String permission){return accounts!=null&&accounts.allowed(permission);}
    private boolean canView(Device d){return signedIn()&&accounts.canView(d.id);}
    private ArrayList<Integer> visibleIndices(){ArrayList<Integer> result=new ArrayList<>();for(int i=0;i<devices.size();i++)if(canView(devices.get(i)))result.add(i);return result;}
    private int visibleCount(){return visibleIndices().size();}
    private int preferredGrid(){int n=localProfile().getInt("grid",1);return n==4||n==9||n==16?n:1;}
    private void applyPrivacy(){if(localProfile().getBoolean("secure_screen",false)||!allowed("snapshot"))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);}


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
    private android.content.SharedPreferences localProfile(){return getSharedPreferences(onlineMode?"japz_local_profile_"+central.scope:"japz_local_profile",0);}
    private String profileName(){return signedIn()?accounts.current.optString("name","JAPZ User"):"JAPZ User";}

    private TextView deviceCount;
    private void state(Device d,String value){String previous=lastState.put(d.url,value);lastTime.put(d.url,System.currentTimeMillis());if(!value.equals(previous))event(d.name+" — "+value);}
    private String stateText(Device d){String value=lastState.get(d.url);if(value==null)return "Not checked this session";long age=Math.max(0,(System.currentTimeMillis()-lastTime.get(d.url))/1000);return value+" • "+(age<60?age+"s ago":age/60+"m ago");}
    private void animate(View v){v.setAlpha(0f);v.setTranslationY(dp(6));v.animate().alpha(1f).translationY(0f).setDuration(180).start();}

    private boolean live=false, full=false, mute=true, storageOK=true;
    private Bitmap pendingSnapshot;
    private static final int SAVE_IMAGE=41;
    static class Device {
        String name,url,sub="",onvif="",profile="",group="",recorder="",verifiedStream="",id=java.util.UUID.randomUUID().toString(); boolean favorite=false;
        Device(String n,String u){name=n;url=u;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);CentralSession.init(this);
        onlineMode=true;central=CentralSession.current;if(central==null){startActivity(new Intent(this,CentralActivity.class).putExtra("locked",BiometricAccess.enabled(this)).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK));finish();return;}
        if(localProfile().getBoolean("awake",true))getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        vault=new Vault(this);
        try { JSONArray a=new JSONArray(vault.load()); for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i); Device d=new Device(o.getString("name"),o.getString("url"));d.sub=o.optString("sub");d.onvif=o.optString("onvif");d.profile=o.optString("profile");d.group=o.optString("group");d.recorder=o.optString("recorder");d.verifiedStream=o.optString("verifiedStream");d.favorite=o.optBoolean("favorite");d.id=o.optString("id",java.util.UUID.nameUUIDFromBytes(d.url.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());devices.add(d);} }
        catch(Exception e){storageOK=false;toast("Saved device storage could not be opened. No data was overwritten.");}
        accounts=new Accounts(this);
        lowBandwidth=localProfile().getBoolean("low_bandwidth",true);
        showLogin();
        
    }
    private boolean save(){
        if(!masterOnly())return false;
        if(!storageOK){toast("Secure storage unavailable. Reinstall only if you accept losing saved devices."); return false;}
        try{JSONArray a=new JSONArray();for(Device d:devices){JSONObject o=new JSONObject();o.put("name",d.name);o.put("url",d.url);o.put("sub",d.sub);o.put("onvif",d.onvif);o.put("profile",d.profile);o.put("group",d.group);o.put("recorder",d.recorder);o.put("verifiedStream",d.verifiedStream);o.put("favorite",d.favorite);o.put("id",d.id);a.put(o);}vault.save(a.toString());return true;}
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
    void reset(){releasePlayers();previewCards.clear();applyPrivacy();root=vertical();root.setBackgroundColor(BG);final boolean immersive=full;final LinearLayout frame=root;androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);frame.setFitsSystemWindows(false);frame.setPadding(dp(16),dp(12),dp(16),dp(12));setContentView(frame);
        androidx.core.view.WindowInsetsControllerCompat controller=androidx.core.view.WindowCompat.getInsetsController(getWindow(),frame);controller.setAppearanceLightStatusBars(false);controller.setAppearanceLightNavigationBars(false);controller.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);if(immersive)controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());else controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(frame,(v,insets)->{androidx.core.graphics.Insets bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout());androidx.core.graphics.Insets ime=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());int p=immersive?0:dp(16),top=immersive?0:dp(12),bottom=immersive?0:dp(12);v.setPadding(p+bars.left,top+bars.top,p+bars.right,bottom+Math.max(bars.bottom,ime.bottom));return insets;});androidx.core.view.ViewCompat.requestApplyInsets(frame);}
    void heading(String title,String sub){LinearLayout r=horizontal();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.japz_brand);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);r.addView(logo,lp(dp(50),dp(50)));LinearLayout words=vertical();words.setPadding(dp(10),0,0,0);words.addView(bold(title,22,GOLD));words.addView(txt(sub,12,MUTED));r.addView(words,new LinearLayout.LayoutParams(0,-2,1));root.addView(r);gap(root,14);}

    void showOnlineMembership(){if(signedIn()&&central.local()){info("Local account","Offline testing workspace. Online membership and payments are not available.");return;}
        if(!signedIn())return;
        final CentralSession active=central;
        work("Loading online account…",()->CentralSession.call(active.base,"me",new JSONObject(),active.token),data->{
            if(!signedIn())return;
            JSONObject u=data.optJSONObject("user");if(u==null){toast("Account details unavailable.");return;}
            long expiry=u.optLong("expires_at",0);
            String end=expiry>0?new java.text.SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(new java.util.Date(expiry*1000L)):"No paid membership assigned";
            info("Online account",u.optString("name",active.name)+"\n"+active.email+"\nCustomer ID: "+active.id+"\nAccount: Enabled and verified\nMembership: "+(data.optBoolean("membership_active")?"Active":"Not active")+"\nExpiry: "+end+"\nPayment checkout: "+(data.optBoolean("payments_enabled")?"Available":"Not connected"));
        });
    }
    void openCustomerPortal(){if(signedIn())showOnlineMembership();}
    void openOnlineLogin(){if(onlineMode||!CentralActivity.serviceAvailable())return;startActivity(new Intent(this,CentralActivity.class).putExtra("connect",true));finish();}
    void openPreviewRelease(){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/japztechnology/-JAPZ-Vision-Pro/actions")));}catch(Exception e){toast("Open the GitHub project in your browser.");}}
    void showLogin(){if(central==null||CentralSession.current!=central||accounts==null||!accounts.ready){centralExit("Sign in to your JAPZ account.");return;}try{JSONObject identity=new JSONObject();identity.put("email",central.email);identity.put("name",central.name);identity.put("master",true);identity.put("enabled",true);accounts.current=identity;showHome();}catch(Exception e){centralExit("Unable to open camera workspace.");}}
    void biometricSettings(){
        if(!signedIn()||central==null||central.local()){info("Fingerprint unlock","Available for online customer accounts.");return;}
        if(BiometricAccess.enabled(this)){new AlertDialog.Builder(this).setTitle("Fingerprint unlock enabled").setMessage("Fingerprint is optional. When enabled, reopening the app shows a fingerprint-only screen with a username and password alternative. Normal sign out closes your workspace and keeps fingerprint unlock. Full sign out removes the saved session.").setPositiveButton("Disable",(d,n)->{BiometricAccess.clear(this);toast("Fingerprint unlock disabled.");}).setNeutralButton("Lock now",(d,n)->lockWorkspace()).setNegativeButton("Close",null).show();return;}
        new AlertDialog.Builder(this).setTitle("Enable fingerprint unlock?").setMessage("Use your enrolled Android fingerprint or strong biometric automatically when reopening the app. Your password is not saved. Expired or revoked sessions require password sign-in.").setNegativeButton("Cancel",null).setPositiveButton("Enable",(d,n)->BiometricAccess.enable(this,central,(v,e)->{if(isFinishing()||isDestroyed())return;toast(e==null?"Fingerprint unlock enabled.":e);})).show();
    }
    void lockWorkspace(){lockWorkspace(false);}
    void lockWorkspace(boolean retryOnly){lockWorkspace(retryOnly,false);}
    void lockWorkspace(boolean retryOnly,boolean signedOutPages){if(!signedIn()||central==null||!BiometricAccess.enabled(this)){centralExit("");return;}foreground=false;handler.removeCallbacks(centralPoll);releasePlayers();if(centralCheckDialog!=null){centralCheckDialog.dismiss();centralCheckDialog=null;}CentralSession old=central;CentralSession.current=null;startActivity(new Intent(this,CentralActivity.class).putExtra("locked",true).putExtra("retry_only",retryOnly).putExtra("signed_out_pages",signedOutPages).putExtra("email",old.email).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK));finish();}
    void signOut(){if(onlineMode){if(BiometricAccess.enabled(this)){lockWorkspace(false,true);}else centralExit("");return;}if(signedIn())audit("Signed out");releasePlayers();accounts.current=null;sharingAccepted=false;events.clear();search="";groupFilter="";recorderFilter="";homeTab="All";favoritesOnly=false;selected=0;count=1;mute=true;if(pendingSnapshot!=null){pendingSnapshot.recycle();pendingSnapshot=null;}showLogin();}
    void showUsers(){if(onlineMode)return;
        if(!masterOnly())return;page="Users";live=false;full=false;replayUrl=null;reset();dashboardBackground();heading("Family access","USER MANAGEMENT  /  LOCAL DEVICE");
        int enabled=0;for(int i=0;i<accounts.users.length();i++)if(accounts.users.optJSONObject(i).optBoolean("enabled"))enabled++;
        LinearLayout summary=vertical();summary.setPadding(dp(16),dp(14),dp(16),dp(14));summary.setBackground(bg(0xff373022,GOLD));summary.addView(bold(accounts.users.length()+" accounts  •  "+enabled+" enabled",20,GOLD));summary.addView(txt("Camera owner • guests see only accepted camera shares",12,WHITE));root.addView(summary);gap(root,10);
        LinearLayout bar=horizontal();rowButton(bar,"＋ Create user",()->editUser(null));rowButton(bar,"Sharing",this::showSharing);rowButton(bar,"Back",this::showAccount);root.addView(bar);gap(root,8);
        ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        for(int i=0;i<accounts.users.length();i++){JSONObject u=accounts.users.optJSONObject(i);boolean owner=u.optBoolean("master");String email=u.optString("email");
            menuLine(list,u.optString("name")+"  •  "+(owner?"OWNER":u.optBoolean("enabled")?"VIEWER":"DISABLED"),email+(owner?"\nPermanent owner":"\nSnapshot: "+(u.optBoolean("snapshot")?"On":"Off")+"  •  PTZ: "+(u.optBoolean("ptz")?"On":"Off")),()->{if(owner)toast("Camera owner cannot be removed here.");else editUser(email);});}
        navigation("Account");
    }
    CheckBox toggle(LinearLayout f,String text,boolean checked){CheckBox c=new CheckBox(this);c.setText(text);c.setTextColor(WHITE);c.setChecked(checked);f.addView(c);return c;}
    void editUser(String email){if(onlineMode)return;
        if(!masterOnly())return;boolean create=email==null;JSONObject u=create?null:accounts.find(email);if(!create&&(u==null||u.optBoolean("master")))return;
        LinearLayout f=vertical();f.setPadding(dp(18),dp(10),dp(18),dp(10));
        EditText name=create?field(f,"Full name","Secondary user","",InputType.TYPE_CLASS_TEXT):null;
        EditText address=create?field(f,"Email address","user@gmail.com","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS):null;
        if(!create)f.addView(bold(email,15,WHITE));
        EditText pass=field(f,create?"Password":"Reset password (optional)","At least 8 characters","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox enabled=toggle(f,"Account enabled",create||u.optBoolean("enabled"));if(create)enabled.setEnabled(false);
        CheckBox snapshot=toggle(f,"Allow snapshots",!create&&u.optBoolean("snapshot")),ptz=toggle(f,"Allow PTZ camera movement",!create&&u.optBoolean("ptz"));
        f.addView(txt("Assign cameras from Family & Guests after saving. Device changes, account management, recorder playback and credential editing remain camera-owner only.",12,MUTED));
        ScrollView sc=new ScrollView(this);sc.addView(f);
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(create?"Create secondary user":"Manage secondary user").setView(sc).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if(!create)builder.setNeutralButton("Delete",(x,y)->new AlertDialog.Builder(this).setTitle("Delete secondary account?").setMessage(email).setNegativeButton("Cancel",null).setPositiveButton("Delete",(b,c)->{try{accounts.modify(email,false,false,false,"",true);audit("Secondary account deleted");event("Secondary account deleted");showUsers();}catch(Exception e){toast("Could not delete account.");}}).show());
        AlertDialog dialog=builder.create();dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{
            if(create)accounts.add(address.getText().toString(),name.getText().toString(),pass.getText().toString(),snapshot.isChecked(),ptz.isChecked());
            else accounts.modify(email,enabled.isChecked(),snapshot.isChecked(),ptz.isChecked(),pass.getText().toString(),false);
            pass.setText("");audit(create?"Secondary account created":"Secondary account updated");event(create?"Secondary account created":"Secondary account updated");dialog.dismiss();showUsers();
        }catch(Exception e){toast(e instanceof IllegalArgumentException?e.getMessage():"Could not save user securely.");}});
    }
    void changePassword(){if(onlineMode){if(!signedIn())return;if(central.local()){info("Local password reset","Ask the local Master to reset your password in Master Console.");return;}new AlertDialog.Builder(this).setTitle("Reset online password").setMessage("Send a secure password reset OTP? You will sign out of this workspace first.").setNegativeButton("Cancel",null).setPositiveButton("Continue",(a,b)->{String address=central.email;CentralSession old=central;foreground=false;handler.removeCallbacks(centralPoll);releasePlayers();CentralSession.current=null;BiometricAccess.clear(this);new Thread(old::logout).start();startActivity(new Intent(this,CentralActivity.class).putExtra("auth_mode","forgot").putExtra("email",address).putExtra("reset_notice",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK));finish();}).show();return;}
        if(!signedIn())return;LinearLayout f=vertical();f.setPadding(dp(18),dp(12),dp(18),dp(12));int type=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;
        EditText old=field(f,"Current password","","",type),next=field(f,"New password","At least 8 characters","",type),confirm=field(f,"Repeat new password","","",type);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Change JAPZ password").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{if(!next.getText().toString().equals(confirm.getText().toString()))throw new IllegalArgumentException("Passwords do not match.");accounts.changePassword(old.getText().toString(),next.getText().toString());audit("Password changed");d.dismiss();toast("Password changed.");}catch(Exception e){toast(e instanceof IllegalArgumentException?e.getMessage():"Could not save password.");}});
    }


    private long backgroundAt=0;private boolean externalResultPending=false;
    void audit(String action){
        if(!signedIn())return;
        try{Vault v=new Vault(this,"audit");JSONArray old=new JSONArray(v.load()),next=new JSONArray();
            JSONObject entry=new JSONObject();entry.put("time",System.currentTimeMillis());entry.put("email",accounts.current.optString("email"));entry.put("action",action);next.put(entry);
            for(int i=0;i<Math.min(199,old.length());i++)next.put(old.get(i));v.save(next.toString());
        }catch(Exception ignored){}
    }
    LinearLayout subPage(String name,String title,String subtitle){
        if(!signedIn()){showLogin();return null;}page=name;live=false;full=false;replayUrl=null;reset();dashboardBackground();
        LinearLayout top=horizontal();top.addView(button("‹",this::showAccount),lp(dp(44),dp(44)));TextView t=bold(title,23,WHITE);t.setGravity(Gravity.CENTER);top.addView(t,new LinearLayout.LayoutParams(0,-2,1));top.addView(new View(this),lp(dp(44),1));root.addView(top);gap(root,10);
        TextView hint=txt(subtitle,12,GOLD);hint.setPadding(dp(6),0,dp(6),dp(8));root.addView(hint);
        ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();list.setPadding(dp(2),0,dp(2),dp(8));scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));return list;
    }
    void section(LinearLayout list,String title){gap(list,7);TextView t=bold(title,13,GOLD);t.setPadding(dp(5),dp(8),0,dp(8));list.addView(t);}
    void info(String title,String message){new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("Close",null).show();}
    ArrayList<String> spaces(){
        java.util.TreeSet<String> names=new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        try{JSONArray saved=new JSONArray(localProfile().getString("spaces","[]"));for(int i=0;i<saved.length();i++)if(!saved.optString(i).isEmpty())names.add(saved.optString(i));}catch(Exception ignored){}
        for(Device d:devices)if(!d.group.isEmpty())names.add(d.group);
        return new ArrayList<>(names);
    }
    void createSpace(){
        if(!masterOnly())return;EditText e=new EditText(this);e.setSingleLine(true);e.setHint("Home / Office / Garage");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Create new space").setMessage("Create a space, then assign cameras when adding or editing them.").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Create",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String name=e.getText().toString().trim();if(name.isEmpty()||name.length()>60){toast("Enter a space name up to 60 characters.");return;}ArrayList<String> names=spaces();for(String n:names)if(n.equalsIgnoreCase(name)){toast("This space already exists.");return;}names.add(name);if(!localProfile().edit().putString("spaces",new JSONArray(names).toString()).commit()){toast("Could not save space.");return;}audit("Space created");dialog.dismiss();groupFilter=name;recorderFilter="";homeTab="Cameras";showHome();});
    }
    private boolean sharingAccepted=false;
    int grants(JSONObject u,boolean accepted){int n=0;for(Device d:devices)if(Accounts.contains(u.optJSONArray("shared"),d.id)&&(!accepted||Accounts.contains(u.optJSONArray("accepted"),d.id)))n++;return n;}
    void showSharing(){if(onlineMode){info("Family & Guests","Online camera sharing needs a future secure sharing service. Your camera credentials are kept on this device.");return;}
        LinearLayout list=subPage("Sharing","Family & Guests","JAPZ  /  LOCAL CAMERA ACCESS");if(list==null)return;
        LinearLayout tabs=horizontal();for(String name:new String[]{"Shared","Accepted"}){boolean active=sharingAccepted==name.equals("Accepted");Button b=button(name,()->{sharingAccepted=name.equals("Accepted");showSharing();});b.setBackground(bg(active?GOLD:PANEL,GOLD));b.setTextColor(active?BG:GOLD);tabs.addView(b,new LinearLayout.LayoutParams(0,dp(45),1));}list.addView(tabs);gap(list,12);
        list.addView(txt(master()?"Select a secondary account to grant or revoke camera access. Users must accept new shares on this device.":"Accept the camera invitations assigned to your account. Access works on this installation only.",13,MUTED));gap(list,10);
        if(master()){
            int shown=0;for(int i=0;i<accounts.users.length();i++){JSONObject u=accounts.users.optJSONObject(i);if(u.optBoolean("master"))continue;String email=u.optString("email");int n=grants(u,sharingAccepted);if(sharingAccepted&&n==0)continue;shown++;
                menuLine(list,u.optString("name")+"  •  "+(u.optBoolean("enabled")?"Enabled":"Disabled"),email+"\n"+n+(sharingAccepted?" accepted cameras":" assigned cameras")+"  •  "+grants(u,true)+" accepted",()->sharePicker(email));}
            if(shown==0)list.addView(txt(sharingAccepted?"No accepted shares yet.":"No secondary accounts. Create one in the Family access.",15,MUTED));
            if(!onlineMode)list.addView(button("Manage local family & guests",this::showUsers));Button add=button("＋ Add sharing",this::chooseShareUser);add.setTextColor(BG);add.setBackground(bg(GOLD,0));root.addView(add,lp(-1,dp(52)));gap(root,5);
        }else{
            JSONObject u=accounts.current;int shown=0;
            for(Device d:devices){if(!Accounts.contains(u.optJSONArray("shared"),d.id))continue;boolean accepted=Accounts.contains(u.optJSONArray("accepted"),d.id);if(sharingAccepted!=accepted)continue;shown++;
                menuLine(list,d.name,(d.group.isEmpty()?"Camera":d.group)+" • "+(accepted?"Accepted":"Pending acceptance"),()->new AlertDialog.Builder(this).setTitle(accepted?"Remove accepted access?":"Accept camera access?").setMessage(d.name).setNegativeButton("Cancel",null).setPositiveButton(accepted?"Remove":"Accept",(a,b)->{try{accounts.accept(d.id,!accepted);audit(accepted?"Camera share declined":"Camera share accepted");showSharing();}catch(Exception e){toast("Could not save sharing decision.");}}).show());}
            if(shown==0)list.addView(txt(sharingAccepted?"No accepted cameras.":"No pending camera invitations.",15,MUTED));
        }
    }
    void chooseShareUser(){if(onlineMode)return;
        if(!masterOnly())return;ArrayList<String> names=new ArrayList<>(),emails=new ArrayList<>();
        for(int i=0;i<accounts.users.length();i++){JSONObject u=accounts.users.optJSONObject(i);if(!u.optBoolean("master")){names.add(u.optString("name")+" • "+u.optString("email"));emails.add(u.optString("email"));}}
        if(names.isEmpty()){toast("Create a secondary user first.");showUsers();return;}
        new AlertDialog.Builder(this).setTitle("Share with").setItems(names.toArray(new String[0]),(a,b)->sharePicker(emails.get(b))).setNegativeButton("Cancel",null).show();
    }
    void sharePicker(String email){if(onlineMode)return;
        if(!masterOnly())return;JSONObject u=accounts.find(email);if(u==null||u.optBoolean("master"))return;
        if(devices.isEmpty()){toast("Add cameras before sharing.");return;}
        final ArrayList<Device> available=new ArrayList<>(devices);
        String[] labels=new String[available.size()];boolean[] chosen=new boolean[available.size()];
        for(int i=0;i<available.size();i++){Device d=available.get(i);labels[i]=(d.group.isEmpty()?"Ungrouped":d.group)+" / "+d.name;chosen[i]=Accounts.contains(u.optJSONArray("shared"),d.id);}
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Assign camera access").setMultiChoiceItems(labels,chosen,(a,b,c)->chosen[b]=c).setNegativeButton("Cancel",null).setNeutralButton("Select space",null).setPositiveButton("Save sharing",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{ArrayList<String> groups=spaces();groups.add(0,"All cameras");new AlertDialog.Builder(this).setTitle("Select all cameras in a space").setItems(groups.toArray(new String[0]),(a,b)->{for(int k=0;k<available.size();k++)if(b==0||groups.get(b).equalsIgnoreCase(available.get(k).group)){chosen[k]=true;dialog.getListView().setItemChecked(k,true);}}).setNegativeButton("Cancel",null).show();});
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{JSONArray ids=new JSONArray();for(int k=0;k<chosen.length;k++)if(chosen[k])ids.put(available.get(k).id);accounts.assign(email,ids);audit("Camera access updated");dialog.dismiss();toast("Sharing saved. New shares require acceptance.");showSharing();}catch(Exception e){toast("Could not save camera sharing.");}});
    }
    void showProfile(){if(onlineMode){LinearLayout list=subPage("Profile","My Profile","JAPZ CUSTOMER");if(list!=null){menuLine(list,"Name",central.name,()->info("Account name","Managed by your JAPZ account administrator."));menuLine(list,"Email",central.email,()->info(central.local()?"Local account email":"Verified email",central.email));menuLine(list,"Account & membership","View your online account status",this::showOnlineMembership);menuLine(list,"Change password",central.local()?"Ask the local Master":"Send a secure reset email",this::changePassword);}return;}
        LinearLayout list=subPage("Profile","My Profile","JAPZ  /  ACCOUNT IDENTITY");if(list==null)return;
        TextView avatar=bold(profileName().substring(0,1).toUpperCase(Locale.ROOT),32,BG);avatar.setGravity(Gravity.CENTER);avatar.setBackground(bg(GOLD,0));LinearLayout.LayoutParams p=lp(dp(78),dp(78));p.gravity=Gravity.CENTER;list.addView(avatar,p);gap(list,12);
        menuLine(list,"Display name",profileName(),this::editProfile);
        menuLine(list,"Email address",accounts.current.optString("email"),()->info("Local email identity","This email is the local JAPZ login ID. It is not verified by Google. The email cannot be changed in this version."));
        menuLine(list,"Phone number",accounts.current.optString("phone","Not set"),this::editProfile);
        menuLine(list,"Role",master()?"Camera owner":"Secondary user",()->info("Account role",master()?"You administer accounts and camera sharing.":"Your camera owner controls camera access and privileges."));
        section(list,"ACCOUNT SECURITY");menuLine(list,"Fingerprint unlock",BiometricAccess.enabled(this)?"Enabled · Manage or lock":"Disabled · Enable secure unlock",this::biometricSettings);menuLine(list,"Change password","Use a separate JAPZ password",this::changePassword);menuLine(list,"Login settings","Session timeout • password protection",this::loginSettings);menuLine(list,"Third-party accounts","Not linked • local edition",()->info("Third-party accounts","Google OAuth, SMS and email verification need external authentication services and are not connected."));
        Button out=button("Log out",this::signOut);out.setBackground(bg(PANEL,GOLD));root.addView(out,lp(-1,dp(48)));gap(root,4);root.addView(button("Switch account",()->centralExit("")),lp(-1,dp(48)));
    }
    void editProfile(){
        if(!signedIn())return;LinearLayout f=vertical();f.setPadding(dp(18),dp(10),dp(18),dp(10));EditText name=field(f,"Name","Display name",profileName(),InputType.TYPE_CLASS_TEXT),phone=field(f,"Phone (optional)","Contact only, not recovery",accounts.current.optString("phone",""),InputType.TYPE_CLASS_PHONE);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Edit profile").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{accounts.updateProfile(name.getText().toString(),phone.getText().toString());audit("Profile updated");d.dismiss();showProfile();}catch(Exception e){toast("Could not save profile. Check name and phone length.");}});
    }
    void showSettings(){
        LinearLayout list=subPage("Settings","Settings","JAPZ  /  PERSONALIZE & CONTROL");if(list==null)return;
        menuLine(list,"My Profile","Email, name, password",this::showProfile);
        section(list,"PREFERENCES");menuLine(list,"General Settings","Stream quality and screen behavior",this::generalSettings);menuLine(list,"Layout Settings","Default live-view grid",this::layoutSettings);menuLine(list,"Membership","Online account status",this::showOnlineMembership);
        if(master()){section(list,"DEVICE NETWORK");menuLine(list,"Device Network Tools","Check saved RTSP connections",this::networkTools);menuLine(list,"LAN Live View","Discover ONVIF cameras on your network",this::discoverOnvif);}
        section(list,"SYSTEM");menuLine(list,"Fingerprint unlock",BiometricAccess.enabled(this)?"Enabled":"Disabled",this::biometricSettings);menuLine(list,"System Permission Settings","Android application permissions",()->{try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}catch(Exception e){toast("Open Android Settings > Apps.");}});
        menuLine(list,"Application updates","Automatic updates and manual check",()->UpdateChecker.settings(this));menuLine(list,"About JAPZ Vision Pro","V"+BuildConfig.VERSION_NAME+" • online premium edition",()->info("JAPZ Vision Pro "+BuildConfig.VERSION_NAME,"Online customer authentication with private RTSP / ONVIF camera connections. Manufacturer cloud pairing is not included. Use authorized cameras only."));
    }
    void generalSettings(){
        if(!signedIn())return;LinearLayout f=vertical();f.setPadding(dp(18),dp(10),dp(18),dp(10));CheckBox low=toggle(f,"Prefer low bandwidth / substream",lowBandwidth),awake=toggle(f,"Keep screen awake",localProfile().getBoolean("awake",true));
        new AlertDialog.Builder(this).setTitle("General settings").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Save",(a,b)->{lowBandwidth=low.isChecked();localProfile().edit().putBoolean("low_bandwidth",lowBandwidth).putBoolean("awake",awake.isChecked()).apply();if(awake.isChecked())getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);toast("Preferences saved.");}).show();
    }
    void layoutSettings(){int[] sizes={1,4,9,16};String[] names={"1 camera","4 cameras","9 cameras","16 cameras (hardware dependent)"};int selected=0;for(int i=0;i<sizes.length;i++)if(sizes[i]==preferredGrid())selected=i;new AlertDialog.Builder(this).setTitle("Default multi-screen layout").setSingleChoiceItems(names,selected,(a,b)->{localProfile().edit().putInt("grid",sizes[b]).apply();count=sizes[b];a.dismiss();toast("Default layout saved.");}).setNegativeButton("Close",null).show();}
    void loginSettings(){if(!masterOnly())return;int[] values={0,1,5,15};String[] names={"When app closes only","After 1 minute away","After 5 minutes away","After 15 minutes away"};int current=localProfile().getInt("timeout",5),index=2;for(int i=0;i<values.length;i++)if(values[i]==current)index=i;new AlertDialog.Builder(this).setTitle("Require password when returning").setSingleChoiceItems(names,index,(a,b)->{localProfile().edit().putInt("timeout",values[b]).apply();a.dismiss();toast("Login setting saved.");}).setNegativeButton("Close",null).show();}
    void networkTools(){if(!masterOnly())return;if(devices.isEmpty()){toast("Add a device first.");return;}String[] names=new String[devices.size()];for(int i=0;i<names.length;i++)names[i]=devices.get(i).name;new AlertDialog.Builder(this).setTitle("Test saved RTSP connection").setItems(names,(a,b)->{Device d=devices.get(b);work("Checking saved device port…",()->{Uri u=Uri.parse(d.url);try(java.net.Socket socket=new java.net.Socket()){socket.connect(new java.net.InetSocketAddress(u.getHost(),u.getPort()<0?554:u.getPort()),3500);return true;}catch(Exception e){return false;}},ok->{state(d,ok?"RTSP port reachable":"RTSP port unreachable");info("Connection test",ok?"Port reachable. Live playback is required to verify video and credentials.":"Port unreachable. Check Wi-Fi, VPN, device IP and RTSP port.");});}).setNegativeButton("Close",null).show();}
    void showSecurity(){
        LinearLayout list=subPage("Security","Security Center","ACCOUNT & DEVICE PROTECTION");if(list==null)return;
        LinearLayout banner=vertical();banner.setPadding(dp(16),dp(17),dp(16),dp(17));banner.setBackground(bg(0xff393125,GOLD));banner.addView(bold("◈  JAPZ Secure",22,GOLD));banner.addView(txt("Local credential encryption active when secure storage is available. This is not a cloud security assessment.",13,WHITE));list.addView(banner);gap(list,10);
        section(list,"ACCOUNT SECURITY");LinearLayout a=horizontal();quickCard(a,"◇","Password",this::changePassword);quickCard(a,"◷","Account log",master()?this::showAudit:this::showEvents);list.addView(a);gap(list,7);
        LinearLayout b=horizontal();quickCard(b,"▣","Login timeout",this::loginSettings);quickCard(b,"◎","Lock app",this::lockWorkspace);list.addView(b);
        section(list,"DEVICE SECURITY");menuLine(list,"Screenshot protection",localProfile().getBoolean("secure_screen",false)?"Enabled":"Disabled",()->{if(!masterOnly())return;boolean next=!localProfile().getBoolean("secure_screen",false);localProfile().edit().putBoolean("secure_screen",next).apply();applyPrivacy();audit("Screen protection changed");showSecurity();});
        menuLine(list,"Privacy mode","Stop this app's streams and lock the account",this::signOut);
        menuLine(list,"Video encryption","Local credentials encrypted • RTSP may be unencrypted",()->info("Video security","Android Keystore protects saved credentials. JAPZ does not encrypt video sent by a camera using plain RTSP; use a trusted network or VPN. Privacy mode stops viewing on this device only."));
        menuLine(list,"Account verification",central.local()?"Offline testing":"Verified online account",()->info("Account verification",central.local()?"This local customer is managed by the local Master.":"Email verification is required for online sign-in."));
        section(list,"SUPPORT");menuLine(list,"Security FAQ","Accounts, devices and sharing",this::showHelp);
    }
    void totpSettings(){if(onlineMode){info("Two-step verification","Online account verification is managed by the server. Local authenticator settings are only for offline accounts.");return;}
        if(!signedIn())return;
        boolean enable=accounts.current.optString("totp","").isEmpty();String secret=enable?Accounts.newTotpSecret():"";
        LinearLayout f=vertical();f.setPadding(dp(18),dp(12),dp(18),dp(12));
        if(enable){f.addView(txt("Add a time-based account in an authenticator app with this setup key. Save a private backup before enabling. There is no account recovery service. If you lose the key, you may permanently lose access.",13,WHITE));
            TextView key=bold(Accounts.base32(secret),16,GOLD);key.setPadding(0,dp(12),0,dp(12));f.addView(key);
        }else f.addView(txt("Confirm your password and current authenticator code to disable two-step verification.",13,WHITE));
        EditText pass=field(f,"Current JAPZ password","","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD),otp=field(f,"Authenticator code","6-digit time-based code","",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        ScrollView sc=new ScrollView(this);sc.addView(f);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(enable?"Enable two-step verification":"Disable two-step verification").setView(sc).setNegativeButton("Cancel",null).setPositiveButton(enable?"Enable":"Disable",null).create();d.show();if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{accounts.setTotp(pass.getText().toString(),secret,otp.getText().toString().trim(),enable);audit(enable?"Two-step verification enabled":"Two-step verification disabled");d.dismiss();showSecurity();}catch(Exception e){toast(e instanceof IllegalArgumentException?e.getMessage():"Could not save two-step settings.");}});
    }
    void showAudit(){
        if(!masterOnly())return;LinearLayout list=subPage("Audit","Account Log","LAST 200 LOCAL ACCOUNT ACTIONS");if(list==null)return;
        try{JSONArray a=new JSONArray(new Vault(this,"audit").load());if(a.length()==0)list.addView(txt("No account activity yet.",14,MUTED));for(int i=0;i<a.length();i++){JSONObject e=a.getJSONObject(i);String time=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(new java.util.Date(e.optLong("time")));menuLine(list,e.optString("action"),time+" • "+e.optString("email"),()->{});}}catch(Exception e){list.addView(txt("Account log unavailable. Existing data was not reset.",14,MUTED));}
    }
    final String[] helpTitles={"Security cameras","DVR / NVR","LAN & network","Playback & storage","Account & sharing","Security & privacy","Application updates","Snapshots"};
    final String[] helpAnswers={"Add an authorized RTSP stream or discover ONVIF on the same local network. Use H.264 and a compatible substream.","Import recorder ONVIF profiles, then group them in a Space. The displayed count is imported profiles, not physical recorder capacity.","Use the same LAN or a trusted VPN. The camera owner can run saved device port tests. Never expose RTSP directly to the internet.","Playback is experimental and camera-owner only. Use ONVIF recording profiles or a recorder-provided RTSP replay URL. microSD management and cloud recording are not supported.","Create secondary accounts in Family access. Grant selected cameras in Family & Guests; the user accepts locally. No cross-device sync or email verification. Offline authenticator verification is optional.","Credentials use Android Keystore encryption. Plain RTSP video may be unencrypted. Lock the app and use a device password. No cloud recovery.","Open Settings > Application updates. APKs use the permanent signing key. Android requires installation confirmation; do not uninstall a matching signed version.","Capture a snapshot from a live tile if your camera owner grants permission. Save it through Android's file picker. My album opens the image picker."};
    void showHelp(){
        LinearLayout list=subPage("Help","Help Center","JAPZ  /  SEARCHABLE SUPPORT");if(list==null)return;EditText q=new EditText(this);q.setSingleLine(true);q.setHint("Search your question");q.setTextColor(WHITE);q.setHintTextColor(MUTED);list.addView(q);gap(list,9);LinearLayout results=vertical();list.addView(results);Runnable render=()->{results.removeAllViews();String term=q.getText().toString().trim().toLowerCase(Locale.ROOT);int shown=0;for(int i=0;i<helpTitles.length;i++){final int k=i;if(!(helpTitles[i]+" "+helpAnswers[i]).toLowerCase(Locale.ROOT).contains(term))continue;shown++;menuLine(results,helpTitles[i],"Read troubleshooting guide",()->info(helpTitles[k],helpAnswers[k]));}if(shown==0)results.addView(txt("No matching topics.",14,MUTED));};q.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){render.run();}public void afterTextChanged(android.text.Editable s){}});render.run();
        root.addView(button("Contact / report issue",()->new AlertDialog.Builder(this).setTitle("Public GitHub support").setMessage("Do not include camera URLs, IP addresses, passwords, signing keys or personal details in public issues.").setNegativeButton("Cancel",null).setPositiveButton("Open GitHub",(a,b)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/japztechnology/-JAPZ-Vision-Pro/issues")));}catch(Exception e){toast("No browser available.");}}).show()),lp(-1,dp(48)));
    }

    void showHome(){
        if(!signedIn()){showLogin();return;}
        page="Devices";recorderFilter="";replayUrl=null;live=false;full=false;reset();dashboardBackground();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);LinearLayout content=vertical();content.setPadding(0,0,0,dp(8));scroll.addView(content,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout brand=horizontal();brand.addView(brandIcon(64));LinearLayout brandWords=vertical();brandWords.setPadding(dp(10),0,0,0);TextView brandName=bold("JAPZ",22,GOLD);brandName.setLetterSpacing(.12f);brandWords.addView(brandName);TextView brandSub=txt("VISION PRO",11,WHITE);brandSub.setLetterSpacing(.20f);brandWords.addView(brandSub);brand.addView(brandWords,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout header=horizontal();LinearLayout titles=vertical();
        TextView welcome=bold("Welcome Home",24,WHITE);titles.addView(welcome);TextView who=txt(profileName()+"  •  "+(master()?"CUSTOMER":"GUEST"),12,MUTED);who.setMaxLines(2);who.setEllipsize(android.text.TextUtils.TruncateAt.END);titles.addView(who);header.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        Button searchButton=button("⌕",()->{EditText q=new EditText(this);q.setSingleLine(true);q.setText(search);q.setHint("Camera or group name");new AlertDialog.Builder(this).setTitle("Search devices").setView(q).setNegativeButton("Cancel",null).setNeutralButton("Clear",(x,y)->{search="";renderDevices();}).setPositiveButton("Search",(x,y)->{search=q.getText().toString();renderDevices();}).show();});searchButton.setContentDescription("Search devices");searchButton.setTextSize(22);searchButton.setBackground(premium(false));LinearLayout.LayoutParams sb=lp(dp(46),dp(48));sb.setMargins(dp(6),0,dp(6),0);brand.addView(searchButton,sb);
        Button add=button("＋",this::addMenu);add.setContentDescription("Add device");add.setTextSize(23);add.setBackground(premium(false));if(master())brand.addView(add,lp(dp(44),dp(44)));content.addView(brand);View accent=new View(this);accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0x00e8c36a,0xffd6a744,0x22e8c36a}));content.addView(accent,lp(-1,dp(2)));gap(content,12);content.addView(header);gap(content,14);
        LinearLayout quick=horizontal();quickCard(quick,"◉","Live view",()->{if(visibleCount()==0)toast("No accessible cameras. Ask the camera owner to share a camera.");else{selected=visibleIndices().get(0);count=1;showLive();}});quickCard(quick,"▦","Multi screens",()->{if(visibleCount()==0)toast("No accessible cameras.");else{count=preferredGrid();if(count==1)gridPicker();else showLive();}});if(master())quickCard(quick,"◷","Playback",this::playbackMenu);else quickCard(quick,"◷","Activity",this::showEvents);content.addView(quick);
        gap(content,12);
        LinearLayout tabs=horizontal();tabs.setPadding(dp(3),dp(3),dp(3),dp(3));tabs.setBackground(premium(false));for(String name:new String[]{"All","Cameras","Storage devices"}){Button b=button(name,()->{homeTab=name;recorderFilter="";groupFilter="";favoritesOnly=false;showHome();});b.setTextSize(12);b.setPadding(dp(3),0,dp(3),0);b.setMaxLines(2);b.setBackground(homeTab.equals(name)?premium(true):bg(0x00000000,0));b.setTextColor(homeTab.equals(name)?BG:WHITE);tabs.addView(b,new LinearLayout.LayoutParams(0,dp(46),name.equals("Storage devices")?1.5f:1f));}content.addView(tabs);gap(content,8);
        LinearLayout filter=horizontal();rowButton(filter,favoritesOnly?"★ Favorites":"☆ Favorites",()->{favoritesOnly=!favoritesOnly;homeTab="Cameras";showHome();});rowButton(filter,groupFilter.isEmpty()?"Spaces":groupFilter,this::groupPicker);if(master())rowButton(filter,"Discover",this::discoverOnvif);content.addView(filter);gap(content,6);Button previewToggle=button(localProfile().getBoolean("camera_previews_v1",true)?"Auto previews: On":"Auto previews: Off",()->{localProfile().edit().putBoolean("camera_previews_v1",!localProfile().getBoolean("camera_previews_v1",true)).apply();showHome();});content.addView(previewToggle,lp(-1,dp(42)));gap(content,10);
        deviceCount=bold("Cameras",16,GOLD);content.addView(deviceCount);gap(content,8);deviceList=vertical();content.addView(deviceList,lp(-1,-2));renderDevices();
        navigation("Devices");animate(header);
    }
    void dashboardBackground(){GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff2c2111,0xff0d0e10,0xff101114});root.setBackground(background);}
    GradientDrawable premium(boolean selected){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,selected?new int[]{0xffffe49b,0xffedbc53,0xffc58b25}:new int[]{0xff4a3419,0xff18191d,0xff111215});d.setCornerRadius(dp(18));d.setStroke(dp(1),selected?0xffffdb8d:0xffa07a3c);return d;}
    ImageView brandIcon(int size){ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.japz_brand);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setContentDescription("JAPZ Vision Pro");logo.setLayoutParams(lp(dp(size),dp(size)));return logo;}

    final class LineIcon extends View{
        final String symbol; final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        LineIcon(String s,int color){super(MainActivity.this);symbol=s;p.setColor(color);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(android.graphics.Canvas c){super.onDraw(c);c.save();c.scale(getWidth()/24f,getHeight()/24f);
          if(symbol.equals("◉")){c.drawCircle(12,12,9,p);android.graphics.Path t=new android.graphics.Path();t.moveTo(10,7.5f);t.lineTo(16,12);t.lineTo(10,16.5f);t.close();c.drawPath(t,p);}
          else if(symbol.equals("▦")){for(int i=0;i<2;i++)for(int j=0;j<2;j++)c.drawRoundRect(3+i*10,3+j*10,11+i*10,11+j*10,1.2f,1.2f,p);}
          else if(symbol.equals("◷")){c.drawCircle(12,12,9,p);c.drawLine(12,6,12,12,p);c.drawLine(12,12,17,12,p);}
          else if(symbol.equals("⌂")){android.graphics.Path t=new android.graphics.Path();t.moveTo(3,11);t.lineTo(12,3);t.lineTo(21,11);t.lineTo(21,21);t.lineTo(15,21);t.lineTo(15,14);t.lineTo(9,14);t.lineTo(9,21);t.lineTo(3,21);t.close();c.drawPath(t,p);}
          else{c.drawCircle(12,7,4,p);c.drawRoundRect(5,13,19,22,4,4,p);}c.restore();}
    }
    void quickCard(LinearLayout row,String glyph,String title,Runnable action){LinearLayout card=vertical();card.setGravity(Gravity.CENTER);card.setBackground(premium(false));card.setPadding(dp(4),dp(8),dp(4),dp(8));card.setContentDescription(title);card.addView(new LineIcon(glyph,GOLD),lp(dp(30),dp(30)));gap(card,7);TextView label=bold(title,12,WHITE);label.setGravity(Gravity.CENTER);card.addView(label);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(83),1);p.setMargins(dp(3),0,dp(3),0);row.addView(card,p);card.setOnClickListener(v->action.run());}
    void navigation(String active){gap(root,8);LinearLayout nav=horizontal();nav.setPadding(dp(5),dp(5),dp(5),dp(5));nav.setBackground(premium(false));String[] labels={"Devices","Events","Account"},icons={"⌂","◷","◎"};for(int i=0;i<labels.length;i++){String name=labels[i];boolean selectedTab=name.equals(active);LinearLayout item=vertical();item.setGravity(Gravity.CENTER);item.setBackground(selectedTab?premium(true):bg(0x00000000,0));item.setContentDescription(name);int color=selectedTab?BG:MUTED;item.addView(new LineIcon(icons[i],color),lp(dp(24),dp(24)));gap(item,3);TextView title=bold(name,12,color);title.setGravity(Gravity.CENTER);item.addView(title);nav.addView(item,new LinearLayout.LayoutParams(0,dp(54),1));item.setOnClickListener(v->{if(name.equals("Devices"))showHome();else if(name.equals("Events"))showEvents();else showAccount();});}root.addView(nav);}
    void addMenu(){addDeviceOptions();}
    void addTile(LinearLayout list,android.app.Dialog dialog,String symbol,String title,String description,Runnable action){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(16),dp(14),dp(16));row.setBackground(premium(false));
        TextView emblem=bold(symbol,27,GOLD);emblem.setGravity(Gravity.CENTER);row.addView(emblem,lp(dp(44),dp(48)));
        LinearLayout words=vertical();words.setPadding(dp(9),0,dp(6),0);words.addView(bold(title,17,WHITE));gap(words,3);words.addView(txt(description,12,MUTED));row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(txt("›",24,GOLD));row.setFocusable(true);row.setContentDescription(title+". "+description);
        row.setOnClickListener(v->{dialog.dismiss();if(masterOnly()&&signedIn())action.run();});
        list.addView(row,lp(-1,-2));gap(list,10);
    }
    void addDeviceOptions(){
        if(!masterOnly()||!signedIn())return;
        android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel=vertical();panel.setBackgroundColor(BG);panel.setPadding(dp(16),dp(12),dp(16),dp(12));
        LinearLayout header=horizontal();header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=button("‹",dialog::dismiss);back.setContentDescription("Back");header.addView(back,lp(dp(44),dp(44)));
        TextView title=bold("Add Device",23,WHITE);title.setGravity(Gravity.CENTER);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));header.addView(brandIcon(44));panel.addView(header);gap(panel,14);
        ScrollView sc=new ScrollView(this);sc.setFillViewport(false);LinearLayout list=vertical();sc.addView(list);panel.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        list.addView(txt("Choose how to add your camera or recorder",14,MUTED));gap(list,16);
        addTile(list,dialog,"▣","Scan QR code","Use the camera to scan the device label",this::startQrCamera);
        addTile(list,dialog,"◎","Online devices","Find cameras and NVRs on your Wi-Fi",this::discoverOnvif);
        addTile(list,dialog,"＋","IP address / port","Enter device IP, username and password",()->directRecorder(""));
        addTile(list,dialog,"▣","Hikvision Web Live View","Open the NVR browser interface • no RTSP required",()->webRecorderSetup(""));
        addTile(list,dialog,"▣","JAPZ Own Server","Self-hosted streaming server • no cloud subscription",this::addJapzGateway);
        addTile(list,dialog,"☁","Cloudflare Private Cloud","Connect your NVR using an authorized Cloudflare One private route",()->recorderRemoteSetup(""));
        addTile(list,dialog,"☁","Cloud / serial number","EZVIZ cloud developer connection or Hik-Connect setup",()->cloudProviders(""));
        addTile(list,dialog,"#","Serial number","Enter the serial printed on your device",this::manualSerial);
        addTile(list,dialog,"▤","QR image","Choose a saved QR code from gallery",this::pickQrImage);
        list.addView(txt("MORE OPTIONS",11,GOLD));gap(list,7);
        addTile(list,dialog,"⚙","Advanced connection","ONVIF, manual RTSP, network test and VPN",this::advancedAdd);
        addTile(list,dialog,"▤","Create new space","Organize your cameras into groups",this::createSpace);
        addTile(list,dialog,"◎","Share devices","Family & Guests",this::showSharing);
        dialog.setContentView(panel);dialog.show();if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setStatusBarColor(BG);dialog.getWindow().setNavigationBarColor(BG);}
    }
    private AlertDialog cloudDialog;
    private android.app.Dialog cloudLiveDialog;
    private EzvizCloud cloudClient;
    private void closeCloud(){
        closeCloudLive();
        AlertDialog old=cloudDialog;cloudDialog=null;
        if(old!=null&&old.isShowing())old.dismiss();
        EzvizCloud client=cloudClient;cloudClient=null;
        if(client!=null)client.close();
    }
    void cloudProviders(String serial){
        if(!masterOnly()||!signedIn())return;
        new AlertDialog.Builder(this).setTitle("Cloud connection").setItems(new String[]{"EZVIZ — authorized developer connection","Hik-Connect — Teams integration setup"},(a,b)->{
            if(b==0)ezvizCloud(serial);
            else hikTeamChannels(serial);
        }).setNegativeButton("Back",(a,b)->addDeviceOptions()).show();
    }
    // Read-only discovery using an existing authorized Hik-Connect Team API session.
    private void hikTeamChannels(String initial){
        if(!masterOnly()||!signedIn())return;
        LinearLayout form=vertical();form.setPadding(dp(16),dp(12),dp(16),dp(12));
        form.addView(txt("Hik-Connect Team authorization is separate from your NVR setup. This screen reads authorized cameras; encrypted playback still needs the official HPNetSDK Android package.",14,WHITE));gap(form,8);
        EditText domain=field(form,"Team API region (areaDomain)","https://…-team.hikcentralconnect.com","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText serial=field(form,"NVR serial number","Device serial",initial,InputType.TYPE_CLASS_TEXT);
        EditText token=field(form,"Authorized Team API access token","Issued by Hikvision","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);token.setSaveEnabled(false);
        TextView result=txt("No authorized cameras loaded.",13,GOLD);form.addView(result);gap(form,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Hik-Connect • authorized NVR").setView(scroll).setNegativeButton("Close",null).setNeutralButton("Developer portal",(a,b)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://tpp.hikvision.com/products/HC-Integration")));}catch(Exception e){toast("Open the official Hikvision developer portal.");}}).setPositiveButton("Load cameras",null).create();
        dialog.setOnDismissListener(v->token.setText(""));dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Button load=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        load.setOnClickListener(v->{
            if(!dialog.isShowing()||!signedIn()||!master())return;
            final String host=domain.getText().toString().trim(),sn=serial.getText().toString().trim(),access=token.getText().toString().trim();
            if(!sn.matches("[A-Za-z0-9_-]{1,32}")||access.isEmpty()||access.length()>4096||access.contains("\r")||access.contains("\n")){result.setText("Enter a valid NVR serial and authorized API token.");return;}
            try{hikTeamApiOrigin(host);}catch(Exception e){result.setText("Enter the HTTPS areaDomain issued by Hikvision (supported Team / Hik-Partner Pro domains).");return;}
            token.setText("");load.setEnabled(false);domain.setEnabled(false);serial.setEnabled(false);token.setEnabled(false);result.setText("Checking authorized recorder cameras…");
            new Thread(()->{
                String message;try{message=hikTeamReadChannels(host,sn,access);}catch(Exception e){message="Camera lookup failed. Check the Team token, region, serial and device permissions.";}
                final String answer=message;runOnUiThread(()->{if(!dialog.isShowing()||!foreground||!signedIn()||!master()||isFinishing()||isDestroyed())return;result.setText(answer);load.setEnabled(true);domain.setEnabled(true);serial.setEnabled(true);token.setEnabled(true);});
            }).start();
        });
    }
    private static java.net.URI hikTeamApiOrigin(String value)throws Exception{
        java.net.URI u=new java.net.URI(value);String host=u.getHost();
        if(!"https".equals(u.getScheme())||host==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||(u.getPort()!=-1&&u.getPort()!=443)||!(u.getPath().isEmpty()||u.getPath().equals("/")))throw new java.io.IOException("Invalid API origin");
        String h=host.toLowerCase(Locale.ROOT);
        if(!h.matches("[a-z0-9-]+-team\\.hikcentralconnect\\.com")&&!h.matches("[a-z0-9-]+api\\.hik-proconnect\\.com"))throw new java.io.IOException("Unapproved API origin");
        return new java.net.URI("https",null,h,-1,null,null,null);
    }
    private static String hikTeamReadChannels(String region,String serial,String token)throws Exception{
        java.net.URI base=hikTeamApiOrigin(region);
        java.net.HttpURLConnection conn=(java.net.HttpURLConnection)base.resolve("/api/hccgw/resource/v1/areas/cameras/get").toURL().openConnection();
        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(10000);conn.setReadTimeout(15000);
        conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/json");conn.setRequestProperty("Token",token);
        JSONObject filter=new JSONObject().put("deviceSerialNo",serial).put("includeSubArea","0");
        byte[] body=new JSONObject().put("pageIndex",1).put("pageSize",64).put("filter",filter).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try{
            try(java.io.OutputStream out=conn.getOutputStream()){out.write(body);}
            if(conn.getResponseCode()!=200)throw new java.io.IOException("API request rejected");
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            try(java.io.InputStream in=conn.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(bytes.size()+n>1048576)throw new java.io.IOException("Response too large");bytes.write(buffer,0,n);}}
            JSONObject response=new JSONObject(bytes.toString("UTF-8"));if(!"0".equals(response.optString("errorCode")))throw new java.io.IOException("API rejected lookup");
            JSONArray rows=response.getJSONObject("data").getJSONArray("camera");StringBuilder names=new StringBuilder();int found=0;
            for(int i=0;i<rows.length()&&found<64;i++){
                JSONObject row=rows.getJSONObject(i),device=row.optJSONObject("device");if(device==null)continue;
                JSONObject info=device.optJSONObject("devInfo"),channel=device.optJSONObject("channelInfo");if(info==null||channel==null||!serial.equalsIgnoreCase(info.optString("serialNo")))continue;
                int number=channel.optInt("no",-1);if(number<1)continue;
                String name=row.optString("name","Camera").replaceAll("[\\p{Cntrl}]"," ").trim();if(name.length()>100)name=name.substring(0,100);
                names.append("\n").append(number).append(" • ").append(name).append(" • ").append("1".equals(row.optString("online"))?"Online":"Offline / unknown");found++;
            }
            return found==0?"No authorized cameras matched this NVR. Check the serial and Team resource permissions.":found+" authorized cameras found. Video not tested; HPNetSDK is still required."+names;
        }finally{conn.disconnect();}
    }
    void ezvizCloud(String initial){ezvizCloud(initial,1,false);}
    void ezvizCloud(String initial,int initialChannel,boolean encryptedOnly){
        if(!masterOnly()||!signedIn())return;
        if(!EzvizCloud.configured()){
            new AlertDialog.Builder(this).setTitle("EZVIZ developer setup required").setMessage("The cloud workflow is installed, but this APK has no approved EZVIZ AppKey and regional service configuration. Configure the developer integration and obtain an authorized device-scoped access token. No cloud device has been added.").setPositiveButton("Developer portal",(a,b)->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://isaopen.ezviz.com/")))).setNegativeButton("Close",null).show();return;
        }
        closeCloud();final EzvizCloud client;
        try{client=new EzvizCloud(getApplication());}catch(Exception|LinkageError ex){toast("EZVIZ SDK initialization failed. Check approved developer configuration.");return;}
        cloudClient=client;
        LinearLayout f=vertical();f.setPadding(dp(16),dp(8),dp(16),dp(12));
        f.addView(bold("Cloud recorder",21,GOLD));gap(f,8);
        EditText sn=field(f,"Device serial number","Serial number",initial,InputType.TYPE_CLASS_TEXT);
        EditText token=field(f,"Authorized device-scoped access token","From your approved EZVIZ integration","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText code=field(f,"Video encryption / verification code","Current device code","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);code.setSaveEnabled(false);token.setSaveEnabled(false);
        CheckBox encrypted=new CheckBox(this);encrypted.setText("Encrypted video");encrypted.setTextColor(WHITE);encrypted.setChecked(encryptedOnly);f.addView(encrypted);
        CheckBox reveal=new CheckBox(this);reveal.setText("Show verification code");reveal.setTextColor(WHITE);reveal.setOnCheckedChangeListener((v,on)->{code.setInputType(InputType.TYPE_CLASS_TEXT|(on?InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:InputType.TYPE_TEXT_VARIATION_PASSWORD));code.setSelection(code.length());});f.addView(reveal);
        TextView status=txt("Enter your authorized token. For an existing cloud recorder, use Load cameras. No AppSecret or cloud token is saved by JAPZ.",13,MUTED);f.addView(status);gap(f,8);
        TextView selection=bold("No camera selected",15,GOLD);f.addView(selection);
        Button probe=button("Check device",()->{}),add=button("Add recorder",()->{}),load=button("Load all cameras",()->{}),choose=button("Choose camera",()->{}),play=button("Open live view",()->{});
        LinearLayout actions=horizontal();actions.addView(probe,new LinearLayout.LayoutParams(0,dp(48),1));actions.addView(add,new LinearLayout.LayoutParams(0,dp(48),1));f.addView(actions);f.addView(load,lp(-1,dp(48)));gap(f,6);f.addView(choose,lp(-1,dp(48)));gap(f,6);f.addView(play,lp(-1,dp(48)));
        choose.setEnabled(false);play.setEnabled(false);
        LinearLayout cameraList=vertical();f.addView(cameraList);gap(f,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(f);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("EZVIZ Cloud").setView(scroll).setNegativeButton("Close",null).create();cloudDialog=dialog;
        final ArrayList<EzvizChannels.Channel> channels=new ArrayList<>();final String[] loadedSerial={""},loadedToken={""};final int[] selectedChannel={-1},generation={0};final boolean[] busy={false};
        final android.app.Dialog[] picker={null};
        Runnable refreshButtons=()->{boolean ready=!busy[0]&&!channels.isEmpty()&&loadedSerial[0].equals(QrDevice.parse(sn.getText().toString()).serial)&&loadedToken[0].equals(token.getText().toString().trim());probe.setEnabled(!busy[0]);add.setEnabled(!busy[0]);load.setEnabled(!busy[0]);choose.setEnabled(ready);play.setEnabled(ready&&selectedChannel[0]>=1);};
        java.util.function.Consumer<EzvizChannels.Channel> select=row->{if(cloudDialog!=dialog||!master()||!signedIn()||busy[0])return;selectedChannel[0]=row.number;selection.setText(row.label());refreshButtons.run();};
        Runnable clearList=()->{channels.clear();loadedSerial[0]="";loadedToken[0]="";selectedChannel[0]=-1;cameraList.removeAllViews();selection.setText("No camera selected");refreshButtons.run();};
        android.text.TextWatcher identityWatcher=new android.text.TextWatcher(){public void beforeTextChanged(CharSequence x,int a,int c,int z){}public void onTextChanged(CharSequence x,int a,int b,int c){if(cloudDialog==dialog){generation[0]++;client.stopPlayback();clearList.run();}}public void afterTextChanged(android.text.Editable x){}};
        sn.addTextChangedListener(identityWatcher);token.addTextChangedListener(identityWatcher);
        choose.setOnClickListener(v->{if(cloudDialog!=dialog||!signedIn()||!master()||busy[0]||channels.isEmpty())return;String[] names=new String[channels.size()];for(int k=0;k<names.length;k++)names[k]=channels.get(k).label();AlertDialog p=new AlertDialog.Builder(this).setTitle("Connected cameras ("+names.length+")").setItems(names,(a,b)->{if(b<channels.size()){select.accept(channels.get(b));play.performClick();}}).setNegativeButton("Close",null).create();picker[0]=p;p.show();});
        java.util.function.IntConsumer action=mode->{
            if(cloudDialog!=dialog||!signedIn()||!masterOnly()||busy[0])return;
            String serial=QrDevice.parse(sn.getText().toString()).serial,access=token.getText().toString().trim(),verify=code.getText().toString().trim();
            int ch=selectedChannel[0];
            if(serial.isEmpty()||access.isEmpty()||access.length()>4096||verify.length()>128){toast("Enter the device serial and authorized token.");return;}
            if(mode==1&&verify.isEmpty()){code.requestFocus();code.setError("Enter the current device verification code");return;}
            if(mode==2){
                if(ch<1||!loadedSerial[0].equals(serial)||!loadedToken[0].equals(access)){toast("Load and select an authorized camera first.");return;}
                EzvizChannels.Channel selected=null;for(EzvizChannels.Channel row:channels)if(row.number==ch){selected=row;break;}
                if(selected!=null){showCloudLive(dialog,client,serial,access,new ArrayList<>(channels),selected,verify,encrypted.isChecked());code.setText("");reveal.setChecked(false);}return;
            }
            Runnable run=()->{
                if(cloudDialog!=dialog||!signedIn()||!masterOnly()||busy[0]||!serial.equals(QrDevice.parse(sn.getText().toString()).serial)||!access.equals(token.getText().toString().trim()))return;
                busy[0]=true;sn.setEnabled(false);token.setEnabled(false);code.setEnabled(false);refreshButtons.run();int gen=++generation[0];status.setText("Contacting EZVIZ cloud…");
                new Thread(()->{ArrayList<EzvizChannels.Channel> result=null;String message;
                    try{client.authorize(access);client.stopPlayback();
                        if(mode==0)message=client.probe(serial);
                        else{if(mode==1&&!client.add(serial,verify)){message="EZVIZ did not confirm addition. Use Load all cameras if already authorized.";}else{
                            try{result=EzvizChannels.load(serial,access);message=result.isEmpty()?"No authorized channels returned. Check the device and token permissions.":result.size()+" authorized cameras returned by EZVIZ.";}
                            catch(Exception err){message=(mode==1?"Recorder added, but ":"")+(err instanceof EzvizChannels.Rejected?"channel lookup rejected (code "+((EzvizChannels.Rejected)err).code+").":"channel lookup failed. Check the regional service and token.");}
                        }}
                    }catch(Exception|LinkageError ex){message=EzvizCloud.safeError(ex);}
                    final ArrayList<EzvizChannels.Channel> rows=result;final String resultMessage=message;
                    runOnUiThread(()->{if(cloudDialog!=dialog||!signedIn()||gen!=generation[0])return;busy[0]=false;sn.setEnabled(true);token.setEnabled(true);code.setEnabled(true);status.setText(resultMessage);
                        if(rows!=null){clearList.run();channels.addAll(rows);loadedSerial[0]=serial;loadedToken[0]=access;
                            if(!rows.isEmpty()){cameraList.addView(bold(rows.get(0).recorderName+" • "+rows.size()+" cameras",17,GOLD));gap(cameraList,6);
                                for(EzvizChannels.Channel row:rows){Button tile=button(row.label()+"  ›",()->{select.accept(row);play.performClick();});tile.setBackground(premium(false));cameraList.addView(tile,lp(-1,dp(48)));gap(cameraList,4);}
                                EzvizChannels.Channel first=rows.get(0);for(EzvizChannels.Channel row:rows)if(row.number==initialChannel){first=row;break;}select.accept(first);scroll.post(()->{if(cloudDialog==dialog)scroll.smoothScrollTo(0,cameraList.getTop());});
                            }}
                        refreshButtons.run();});
                }).start();
            };
            if(mode==1)new AlertDialog.Builder(this).setTitle("Add authorized recorder").setMessage("Add this recorder to the account authorized by your token? Existing cloud ownership will not be unbound or changed without manufacturer permission.").setPositiveButton("Add",(a,b)->run.run()).setNegativeButton("Cancel",null).show();else run.run();
        };
        probe.setOnClickListener(v->action.accept(0));add.setOnClickListener(v->action.accept(1));load.setOnClickListener(v->action.accept(3));play.setOnClickListener(v->action.accept(2));
        dialog.setOnDismissListener(v->{generation[0]++;if(cloudDialog==dialog)closeCloudLive();if(picker[0]!=null)picker[0].dismiss();sn.removeTextChangedListener(identityWatcher);token.removeTextChangedListener(identityWatcher);token.setText("");code.setText("");loadedToken[0]="";channels.clear();if(cloudDialog==dialog){cloudDialog=null;cloudClient=null;}client.close();});
        dialog.show();if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private void closeCloudLive(){
        android.app.Dialog old=cloudLiveDialog;cloudLiveDialog=null;
        if(old!=null&&old.isShowing())old.dismiss();
    }
    // Prompt only for authorized cloud video, never infer encryption from a failed RTSP stream.
    private AlertDialog streamPasswordPrompt(android.app.Dialog viewer,EditText target,Runnable reconnect,boolean incorrect){
        LinearLayout form=vertical();form.setPadding(dp(20),dp(12),dp(20),dp(8));
        form.addView(txt(incorrect?"The recorder rejected the previous stream password. Enter its current verification code.":"Enter the current stream encryption password / device verification code from your authorized recorder.",14,WHITE));
        EditText password=field(form,"Stream password","Verification code","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setSaveEnabled(false);
        AlertDialog prompt=new AlertDialog.Builder(this).setTitle("Stream encryption password").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Unlock video",null).create();
        prompt.setOnDismissListener(v->password.setText(""));
        prompt.show();if(prompt.getWindow()!=null)prompt.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(cloudLiveDialog!=viewer||!signedIn()||!master()){prompt.dismiss();return;}
            String value=password.getText().toString().trim();if(value.isEmpty()||value.length()>128){password.setError("Enter a valid stream password");return;}
            target.setText(value);prompt.dismiss();if(reconnect!=null)reconnect.run();
        });return prompt;
    }
    private void showCloudLive(AlertDialog owner,EzvizCloud client,String serial,String access,ArrayList<EzvizChannels.Channel> channels,EzvizChannels.Channel selected,String initialCode,boolean encrypted){
        if(cloudDialog!=owner||cloudClient!=client||!signedIn()||!master())return;
        closeCloudLive();
        android.app.Dialog viewer=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
        cloudLiveDialog=viewer;
        LinearLayout panel=vertical();panel.setBackgroundColor(BG);panel.setPadding(dp(12),dp(16),dp(12),dp(16));
        LinearLayout header=horizontal();header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(button("‹",viewer::dismiss),lp(dp(44),dp(44)));
        TextView title=bold(selected.name,19,WHITE);title.setGravity(Gravity.CENTER);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));header.addView(brandIcon(40));panel.addView(header);gap(panel,10);
        TextView channelLabel=txt(selected.recorderName+" • Channel "+selected.number+" • Cloud",13,GOLD);panel.addView(channelLabel);gap(panel,8);
        SurfaceView surface=new SurfaceView(this);surface.setSecure(true);surface.setKeepScreenOn(true);panel.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
        TextView status=txt("Preparing video surface…",14,GOLD);panel.addView(status);gap(panel,8);
        LinearLayout keyPanel=vertical();
        EditText key=field(keyPanel,"Video encryption code","Current device verification code",initialCode,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);key.setSaveEnabled(false);
        CheckBox reveal=new CheckBox(this);reveal.setText("Show code");reveal.setTextColor(WHITE);reveal.setOnCheckedChangeListener((v,on)->{key.setInputType(InputType.TYPE_CLASS_TEXT|(on?InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:InputType.TYPE_TEXT_VARIATION_PASSWORD));key.setSelection(key.length());});keyPanel.addView(reveal);panel.addView(keyPanel);
        final boolean[] requireCode={encrypted};final int[] generation={0};final EzvizChannels.Channel[] current={selected};final AlertDialog[] channelPicker={null},passwordPrompt={null};final Runnable[] reconnect={null};
        final Runnable timeout=()->{if(cloudLiveDialog==viewer&&signedIn())status.setText("No playback confirmation. Check cloud permission, network and encryption code, then reconnect.");};
        Runnable start=()->{
            if(cloudLiveDialog!=viewer||cloudDialog!=owner||!signedIn()||!master())return;
            if(!surface.getHolder().getSurface().isValid()){status.setText("Waiting for video surface…");return;}
            String verify=key.getText().toString().trim();
            if(verify.length()>128){key.setError("Verification code is too long");return;}
            if(requireCode[0]&&verify.isEmpty()){keyPanel.setVisibility(View.VISIBLE);status.setText("Encrypted video — stream password required");if(passwordPrompt[0]==null||!passwordPrompt[0].isShowing())passwordPrompt[0]=streamPasswordPrompt(viewer,key,reconnect[0],false);return;}
            handler.removeCallbacks(timeout);int gen=++generation[0];status.setText("Connecting to authorized cloud camera…");
            try{
                client.authorize(access);
                client.play(serial,current[0].number,verify,surface.getHolder(),new Handler(Looper.getMainLooper(),msg->{
                    if(cloudLiveDialog!=viewer||cloudDialog!=owner||!signedIn()||gen!=generation[0])return true;
                    if(msg.what==102){handler.removeCallbacks(timeout);status.setText("Playback started • confirm picture");}
                    else if(msg.what==103){handler.removeCallbacks(timeout);int error=EzvizCloud.playErrorCode(msg.obj);
                        if(error==400035||error==400036){requireCode[0]=true;key.setText("");reveal.setChecked(false);keyPanel.setVisibility(View.VISIBLE);status.setText("Enter current encryption code and reconnect.");if(passwordPrompt[0]==null||!passwordPrompt[0].isShowing())passwordPrompt[0]=streamPasswordPrompt(viewer,key,reconnect[0],error==400036);}
                        else status.setText("Cloud video unavailable. Check permission, network and device."+(error>0?" (Code "+error+")":""));
                    }return true;
                }));handler.postDelayed(timeout,20000);
            }catch(Exception|LinkageError ex){status.setText("Cloud player failed. Check authorized SDK configuration.");}
        };
        reconnect[0]=start;
        keyPanel.setVisibility(encrypted||!initialCode.isEmpty()?View.VISIBLE:View.GONE);
        LinearLayout controls=horizontal();rowButton(controls,"Reconnect",start);rowButton(controls,"Encryption",()->{keyPanel.setVisibility(keyPanel.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);});panel.addView(controls);
        LinearLayout navigation=horizontal();rowButton(navigation,"Camera list",()->{
            if(cloudLiveDialog!=viewer||!signedIn()||!master())return;
            String[] labels=new String[channels.size()];for(int k=0;k<labels.length;k++)labels[k]=channels.get(k).label();
            AlertDialog pick=new AlertDialog.Builder(this).setTitle("Connected cameras ("+labels.length+")").setItems(labels,(a,b)->{if(cloudLiveDialog!=viewer||!signedIn()||!master())return;current[0]=channels.get(b);title.setText(current[0].name);channelLabel.setText(current[0].recorderName+" • Channel "+current[0].number+" • Cloud");start.run();}).setNegativeButton("Close",null).create();channelPicker[0]=pick;pick.show();
        });rowButton(navigation,"Back to NVR",viewer::dismiss);panel.addView(navigation);
        surface.getHolder().addCallback(new android.view.SurfaceHolder.Callback(){
            public void surfaceCreated(android.view.SurfaceHolder holder){surface.post(start);}
            public void surfaceChanged(android.view.SurfaceHolder holder,int format,int width,int height){}
            public void surfaceDestroyed(android.view.SurfaceHolder holder){generation[0]++;handler.removeCallbacks(timeout);if(cloudLiveDialog==viewer)client.stopPlayback();}
        });
        viewer.setOnDismissListener(v->{generation[0]++;handler.removeCallbacks(timeout);if(channelPicker[0]!=null)channelPicker[0].dismiss();if(passwordPrompt[0]!=null)passwordPrompt[0].dismiss();key.setText("");if(cloudLiveDialog==viewer)cloudLiveDialog=null;client.stopPlayback();});
        viewer.setContentView(panel);viewer.show();if(viewer.getWindow()!=null){viewer.getWindow().setLayout(-1,-1);viewer.getWindow().setStatusBarColor(BG);viewer.getWindow().setNavigationBarColor(BG);viewer.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    }
    private android.app.Dialog connectionPanel(LinearLayout content,boolean bottom){
        android.app.Dialog d=new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        ScrollView sc=new ScrollView(this);sc.setFillViewport(false);sc.addView(content);
        d.setContentView(sc);
        if(d.getWindow()!=null){d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND|WindowManager.LayoutParams.FLAG_SECURE);d.getWindow().setDimAmount(.65f);}
        d.setOnShowListener(v->{if(d.getWindow()!=null){int w=Math.min(getResources().getDisplayMetrics().widthPixels-dp(32),dp(500));int h=Math.min(content.getMeasuredHeight()>0?content.getMeasuredHeight():dp(650),getResources().getDisplayMetrics().heightPixels-dp(100));d.getWindow().setLayout(w,-2);d.getWindow().setGravity(bottom?Gravity.BOTTOM:Gravity.CENTER);sc.post(()->{if(d.isShowing()&&d.getWindow()!=null&&sc.getHeight()>getResources().getDisplayMetrics().heightPixels-dp(100))d.getWindow().setLayout(w,getResources().getDisplayMetrics().heightPixels-dp(100));});}});
        return d;
    }
    void advancedAdd(){
        if(!masterOnly()||!signedIn())return;
        LinearLayout content=vertical();content.setPadding(dp(16),dp(12),dp(16),dp(16));content.setBackground(premium(false));
        android.app.Dialog d=connectionPanel(content,true);
        View handle=new View(this);handle.setBackground(bg(GOLD,0));LinearLayout.LayoutParams hp=lp(dp(44),dp(4));hp.gravity=Gravity.CENTER;content.addView(handle,hp);gap(content,16);
        LinearLayout header=horizontal();header.setGravity(Gravity.CENTER_VERTICAL);header.addView(brandIcon(42));TextView title=bold("Advanced Connection",20,WHITE);title.setPadding(dp(10),0,0,0);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));content.addView(header);gap(content,16);
        addTile(content,d,"◎","Test Device IP & Ports","Check reachability and service ports",this::checkNvrIp);
        addTile(content,d,"▣","ONVIF Login","Optional discovery and channel import",()->onvifLogin("http://"));
        addTile(content,d,"▷","Manual RTSP URL","Enter a camera stream address",()->editDevice(-1));
        addTile(content,d,"◇","VPN / Remote Access","Secure off-site connection guidance",this::remoteAccessHelp);
        addTile(content,d,"☁","Cloud & QR Help","Manufacturer cloud connection and setup",()->cloudProviders(""));
        Button back=button("‹   Back",()->{d.dismiss();addDeviceOptions();});back.setTextColor(0xff101010);back.setBackground(premium(true));content.addView(back,lp(-1,dp(48)));d.show();
    }
    void qrConnectionError(QrDevice q,String reason){
        if(!masterOnly()||!signedIn())return;
        LinearLayout content=vertical();content.setPadding(dp(18),dp(16),dp(18),dp(18));content.setBackground(premium(false));
        android.app.Dialog d=connectionPanel(content,false);
        LinearLayout top=horizontal();top.setGravity(Gravity.RIGHT);Button close=button("×",d::dismiss);close.setContentDescription("Close");top.addView(close,lp(dp(44),dp(44)));content.addView(top);
        TextView emblem=bold("▣  !",40,GOLD);emblem.setGravity(Gravity.CENTER);content.addView(emblem);gap(content,12);
        TextView title=bold("Device Not Connected",23,WHITE);title.setGravity(Gravity.CENTER);content.addView(title);gap(content,8);
        TextView msg=txt(reason,14,MUTED);msg.setGravity(Gravity.CENTER);content.addView(msg);gap(content,18);
        Button retry=button("⟳   Try Again",()->{d.dismiss();if(q==null||q.serial.isEmpty())startQrCamera();else findScannedRecorder(q);});retry.setTextColor(0xff101010);retry.setBackground(premium(true));content.addView(retry,lp(-1,dp(48)));gap(content,9);
        Button manual=button("Manual Setup",()->{d.dismiss();directRecorder("",q==null?"":q.model,64);});manual.setBackground(premium(false));content.addView(manual,lp(-1,dp(48)));gap(content,9);
        Button discover=button("Discover Devices",()->{d.dismiss();discoverOnvif();});discover.setBackground(premium(false));content.addView(discover,lp(-1,dp(48)));gap(content,9);
        Button cloud=button("Cloud Connection",()->{d.dismiss();cloudProviders(q==null?"":q.serial);});cloud.setBackground(premium(false));content.addView(cloud,lp(-1,dp(48)));d.show();
    }
    void showEvents(){if(!signedIn()){showLogin();return;}page="Events";replayUrl=null;live=false;full=false;reset();dashboardBackground();heading("Events","LOCAL ACTIVITY  /  THIS SESSION");LinearLayout bar=horizontal();rowButton(bar,"Refresh",this::showEvents);if(master())rowButton(bar,"Clear log",()->new AlertDialog.Builder(this).setTitle("Clear local activity?").setNegativeButton("Cancel",null).setPositiveButton("Clear",(a,b)->{events.clear();showEvents();}).show());root.addView(bar);gap(root,8);ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));list.addView(txt("Stream and connection activity • not motion detection alerts",12,MUTED));gap(list,8);if(events.isEmpty())menuLine(list,"No activity yet","Watch a camera or run a connection test",()->{});else for(String e:events){TextView t=txt(e,14,WHITE);t.setPadding(dp(12),dp(14),dp(12),dp(14));t.setBackground(bg(PANEL,0));list.addView(t);gap(list,7);}navigation("Events");}
    void menuLine(LinearLayout list,String name,String detail,Runnable action){LinearLayout row=horizontal();row.setPadding(dp(14),dp(13),dp(14),dp(13));row.setBackground(bg(PANEL,0xff38383c));LinearLayout words=vertical();words.addView(bold(name,16,WHITE));if(!detail.isEmpty())words.addView(txt(detail,12,MUTED));row.addView(words,new LinearLayout.LayoutParams(0,-2,1));row.addView(txt("›",25,GOLD));list.addView(row);gap(list,8);row.setOnClickListener(v->action.run());}
    void showAccount(){if(!signedIn()){showLogin();return;}page="Account";replayUrl=null;live=false;full=false;reset();dashboardBackground();heading(profileName(),(master()?"CUSTOMER ACCOUNT":"GUEST ACCOUNT")+"  •  JAPZ VISION PRO");ScrollView scroll=new ScrollView(this);LinearLayout list=vertical();scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout plan=vertical();plan.setPadding(dp(16),dp(16),dp(16),dp(16));plan.setBackground(bg(0xff373022,GOLD));plan.addView(bold(central.local()?"JAPZ LOCAL ACCOUNT":"JAPZ ONLINE ACCOUNT",18,GOLD));gap(plan,5);plan.addView(txt(accounts.current.optString("email"),14,WHITE));gap(plan,4);plan.addView(txt(central.local()?"Local customer • Offline testing":"Verified customer • Private camera workspace",13,WHITE));list.addView(plan);gap(list,12);

        if(!onlineMode)menuLine(list,"Family & Guests","Shared cameras • invitations • accepted access",this::showSharing);
        menuLine(list,"My profile","Email • name • password • account switching",this::showProfile);
        menuLine(list,"Change password","Reset your online password by email",this::changePassword);
        menuLine(list,"Sign out","Close workspace and return to authentication",this::signOut);menuLine(list,"Sign out completely","Revoke session and remove saved biometric access",()->centralExit(""));menuLine(list,"Membership & account status","View your online subscription and account details",this::showOnlineMembership);
        if(!onlineMode&&master()&&CentralActivity.serviceAvailable())menuLine(list,"Online account","Connect your JAPZ account when service is available",this::openOnlineLogin);menuLine(list,"Settings","Connection and update preferences",this::settingsMenu);if(allowed("snapshot"))menuLine(list,"My album","Open a saved snapshot",this::openAlbum);menuLine(list,"Security center","Account protection • device privacy",this::showSecurity);
        menuLine(list,"Check for updates","Official JAPZ releases",()->UpdateChecker.check(this,true));menuLine(list,"Help center","Searchable support topics",this::showHelp);
        menuLine(list,"About JAPZ Vision Pro","V11.9 • Android online and local testing edition",()->new AlertDialog.Builder(this).setTitle("JAPZ Vision Pro").setMessage("Version 12.3 — online account CCTV client. Camera compatibility depends on the recorder, firmware and codec.").setPositiveButton("OK",null).show());navigation("Account");}
    void openAlbum(){if(!allowed("snapshot"))return;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");try{startActivityForResult(intent,72);}catch(Exception e){toast("No image picker available.");}}
    String recorderKey(Device d){
        if(!d.recorder.isEmpty())return d.recorder;
        if(!d.onvif.isEmpty())return d.onvif;
        // Migrate previously imported direct NVR channel groups without changing saved URLs.
        Uri u=Uri.parse(d.url);String host=u.getHost();
        if(host!=null&&d.group.endsWith(" ("+host+")"))return "rtsp://"+host+":"+(u.getPort()<0?554:u.getPort());
        return "";
    }
    ArrayList<Integer> recorderIndices(String key){
        ArrayList<Integer> list=new ArrayList<>();
        for(int i:visibleIndices())if(!key.isEmpty()&&key.equals(recorderKey(devices.get(i))))list.add(i);
        return list;
    }
    void renderRecorders(){
        java.util.LinkedHashMap<String,ArrayList<Device>> groups=new java.util.LinkedHashMap<>();
        for(Device d:devices)if(canView(d)&&!recorderKey(d).isEmpty())groups.computeIfAbsent(recorderKey(d),k->new ArrayList<>()).add(d);
        int shown=0;for(java.util.Map.Entry<String,ArrayList<Device>> entry:groups.entrySet()){
            String key=entry.getKey();ArrayList<Device> channels=entry.getValue();Device first=channels.get(0);
            String label=first.group.isEmpty()?"Recorder":first.group;
            if(!search.isEmpty()&&!(label+" "+first.name).toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)))continue;
            shown++;menuLine(deviceList,"▤  "+label,channels.size()+" saved camera channels",()->showRecorder(key));
        }
        deviceCount.setText("STORAGE DEVICES  •  "+shown);
        if(shown==0){if(master())menuLine(deviceList,"No imported recorders","Add an NVR by IP, QR or discovery",this::addMenu);else deviceList.addView(txt("No shared recorder channels.",14,MUTED));}
    }
    void showRecorder(String key){
        if(!signedIn()){showLogin();return;}
        ArrayList<Integer> indices=recorderIndices(key);if(indices.isEmpty()){recorderFilter="";showHome();return;}
        recorderFilter=key;page="Recorder";live=false;full=false;replayUrl=null;reset();dashboardBackground();
        Device first=devices.get(indices.get(0));
        LinearLayout header=horizontal();header.setGravity(Gravity.CENTER_VERTICAL);Button back=button("‹",()->{recorderFilter="";homeTab="Storage devices";showHome();});header.addView(back,lp(dp(42),dp(44)));
        TextView title=bold(first.group.isEmpty()?"Recorder":first.group,18,WHITE);title.setGravity(Gravity.CENTER);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(master())header.addView(button("⚙",()->recorderSettings(key)),lp(dp(42),dp(44)));root.addView(header);gap(root,12);
        ScrollView scroll=new ScrollView(this);LinearLayout body=vertical();scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout status=vertical();status.setGravity(Gravity.CENTER);status.setPadding(dp(12),dp(18),dp(12),dp(18));status.setBackground(premium(false));status.addView(brandIcon(76));gap(status,10);
        TextView headline=bold("Live Cameras",21,WHITE);headline.setGravity(Gravity.CENTER);status.addView(headline);
        TextView current=txt("Connecting to camera streams…",13,MUTED);current.setGravity(Gravity.CENTER);status.addView(current);gap(status,6);
        TextView tally=txt(indices.size()+" saved channels",13,GOLD);status.addView(tally);body.addView(status);gap(body,8);if(master()){Button remote=button("Remote viewing / mobile data",()->recorderRemoteSetup(key));remote.setBackground(premium(false));body.addView(remote,lp(-1,dp(46)));Button encryption=button("Stream encryption password / EZVIZ",()->videoEncryptionSettings(first));encryption.setBackground(premium(false));body.addView(encryption,lp(-1,dp(48)));Button web=button("Hikvision Web Live View",()->webRecorderSetup(Uri.parse(first.url).getHost()));web.setBackground(premium(false));body.addView(web,lp(-1,dp(48)));}gap(body,16);
        body.addView(bold("Live Cameras • tap to expand",17,GOLD));gap(body,10);
        boolean hide=localProfile().getBoolean("recorder_favorites_only",false);
        for(int index:indices){Device d=devices.get(index);if(hide&&!d.favorite)continue;
            body.addView(previewCard(d),lp(-1,-2));gap(body,10);
        }
        if(hide)body.addView(txt("Showing favorite cameras only. Use Show all to restore the full list.",12,MUTED));
        if(master()){Button remove=button("Delete NVR",()->confirmDeleteRecorder(key));remove.setTextColor(0xffff9999);body.addView(remove,lp(-1,dp(48)));}
        LinearLayout footer=horizontal();rowButton(footer,hide?"Show all":"Favorites only",()->{localProfile().edit().putBoolean("recorder_favorites_only",!hide).apply();showRecorder(key);});rowButton(footer,"View All",()->{selected=indices.get(0);count=indices.size()==1?1:4;lowBandwidth=true;showLive();});root.addView(footer);schedulePreviews();
        // A reachable service is not proof of successful authentication or live video.
        final Uri uri=Uri.parse(first.url);final int port=uri.getPort()<0?554:uri.getPort();
        new Thread(()->{boolean reachable=false;try(java.net.Socket sock=new java.net.Socket()){sock.connect(new java.net.InetSocketAddress(uri.getHost(),port),3000);reachable=true;}catch(Exception ignored){}final boolean ok=reachable;
            runOnUiThread(()->{if(!signedIn()||isFinishing()||!page.equals("Recorder")||!recorderFilter.equals(key)||!current.isAttachedToWindow())return;current.setText(ok?"Video service reachable • live previews loading":"Video service unreachable • check LAN or VPN");current.setTextColor(ok?0xff72d99b:GOLD);});}).start();
    }
    void recorderSettings(String key){
        if(!masterOnly())return;
        new AlertDialog.Builder(this).setTitle("Recorder settings").setItems(new String[]{"Add more channels","Test connection","Remote viewing setup","Video encryption / verification code","Delete NVR"},(a,b)->{ArrayList<Integer> list=recorderIndices(key);if(list.isEmpty())return;Device d=devices.get(list.get(0));if(b==0){if(!d.onvif.isEmpty())onvifLogin(d.onvif);else {Uri u=Uri.parse(d.url);int video=u.getPort()<0?554:u.getPort();String path=u.getPath();int brand=path!=null&&path.toLowerCase(Locale.ROOT).startsWith("/streaming/channels/")?0:path!=null&&path.equals("/cam/realmonitor")?1:2;directRecorder(u.getHost(),d.group,64,brand==0?8000:brand==1?37777:video,video,brand);}}else if(b==1)testRecorderRemote(key);else if(b==2)recorderRemoteSetup(key);else if(b==3)videoEncryptionSettings(d);else confirmDeleteRecorder(key);}).setNegativeButton("Close",null).show();
    }
    private void confirmDeleteRecorder(String key){
        if(!masterOnly()||!signedIn()||key.isEmpty())return;
        ArrayList<Integer> matches=recorderIndices(key);if(matches.isEmpty())return;
        String label=devices.get(matches.get(0)).group;int total=matches.size();
        new AlertDialog.Builder(this).setTitle("Delete NVR from JAPZ?").setMessage((label.isEmpty()?"Selected recorder":label)+"\n\nRemove all "+total+" saved channels from this workspace? Physical NVR, recordings and cloud binding will not be changed.").setNegativeButton("Cancel",null).setPositiveButton("Delete NVR",(dialog,which)->{
            if(!masterOnly()||!signedIn())return;
            ArrayList<Device> original=new ArrayList<>(devices),removed=new ArrayList<>();
            for(Device d:original)if(key.equals(recorderKey(d))&&canView(d))removed.add(d);
            if(removed.isEmpty())return;
            releasePlayers();devices.removeAll(removed);
            if(!save()){devices.clear();devices.addAll(original);showRecorder(key);return;}
            android.content.SharedPreferences.Editor prefs=localProfile().edit();
            for(Device d:removed){lastState.remove(d.url);lastTime.remove(d.url);prefs.remove(liveQualityKey(d));}
            prefs.apply();recorderFilter="";groupFilter="";search="";favoritesOnly=false;selected=0;count=1;full=false;live=false;replayUrl=null;homeTab="Storage devices";event("Removed recorder and "+removed.size()+" saved channels");showHome();toast("NVR removed from JAPZ ("+removed.size()+" channels).");
        }).show();
    }
    void groupPicker(){java.util.TreeSet<String> groups=new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);for(Device d:devices)if(canView(d)&&!d.group.isEmpty())groups.add(d.group);if(master())groups.addAll(spaces());java.util.ArrayList<String> names=new java.util.ArrayList<>();names.add("All groups");names.addAll(groups);new AlertDialog.Builder(this).setTitle("Camera groups").setItems(names.toArray(new String[0]),(a,b)->{groupFilter=b==0?"":names.get(b);recorderFilter="";homeTab="Cameras";showHome();}).setNegativeButton("Close",null).show();}
    void settingsMenu(){showSettings();}
    void playbackMenu(){if(!masterOnly())return;new AlertDialog.Builder(this).setTitle("Recording center").setItems(new String[]{"Browse ONVIF recordings","Open recorder playback URL"},(a,b)->{if(b==0)onvifLogin("http://192.168.1.10/onvif/device_service");else manualReplay();}).setNegativeButton("Close",null).show();}
    void renderDevices(){if(deviceList==null||!page.equals("Devices"))return;stopPreviewPlayback();previewCards.clear();deviceList.removeAllViews();if(homeTab.equals("Storage devices")){renderRecorders();return;}int shown=0;String q=search.trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<devices.size();i++){final int pos=i;Device d=devices.get(i);if(!canView(d))continue;if(!recorderFilter.isEmpty()&&!recorderFilter.equals(recorderKey(d)))continue;if(favoritesOnly&&!d.favorite)continue;if(!groupFilter.isEmpty()&&!groupFilter.equalsIgnoreCase(d.group))continue;if(!q.isEmpty()&&!(d.name+" "+d.group).toLowerCase(Locale.ROOT).contains(q))continue;shown++;
            deviceList.addView(previewCard(d),lp(-1,-2));gap(deviceList,10);
        }
        deviceCount.setText("Cameras  •  "+shown+" / "+visibleCount());schedulePreviews();
        if(shown==0){LinearLayout empty=vertical();empty.setGravity(Gravity.CENTER);empty.setPadding(dp(14),dp(14),dp(14),dp(14));empty.setBackground(premium(false));ImageView emblem=brandIcon(108);empty.addView(emblem);gap(empty,10);TextView label=bold(visibleCount()==0?"No cameras yet":"No matching cameras",17,WHITE);label.setGravity(Gravity.CENTER);empty.addView(label);gap(empty,6);TextView desc=txt(visibleCount()==0?(master()?"Add an RTSP device or discover cameras on your network.":"Accept a camera share in Account > Family & Guests."):"Change your search or filters to show devices.",13,MUTED);desc.setGravity(Gravity.CENTER);empty.addView(desc);if(master()&&visibleCount()==0){gap(empty,12);Button addEmpty=button("＋ Add device",this::addMenu);addEmpty.setBackground(premium(true));addEmpty.setTextColor(BG);empty.addView(addEmpty,lp(-1,dp(46)));}deviceList.addView(empty,lp(-1,-2));}
    }
    void testDevice(Device d){if(!masterOnly())return;work("Checking RTSP port reachability…",()->{Uri uri=Uri.parse(d.url);int port=uri.getPort()<0?554:uri.getPort();try(java.net.Socket sock=new java.net.Socket()){sock.connect(new java.net.InetSocketAddress(uri.getHost(),port),3500);return true;}catch(Exception e){return false;}},ok->{state(d,ok?"RTSP port reachable":"RTSP port unreachable");renderDevices();toast(ok?"Port reachable; use Watch to verify video and credentials.":"Port unreachable. Check network, IP and RTSP port.");});}
    EditText field(LinearLayout l,String label,String hint,String value,int type){l.addView(txt(label,13,GOLD));EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);e.setInputType(type);e.setTextColor(WHITE);e.setHintTextColor(MUTED);l.addView(e);return e;}
    void editDevice(int index){editDevice(index,"");}
    void editDevice(int index,String scanned){if(!masterOnly())return;
        if(!storageOK){toast("Secure storage unavailable.");return;}
        Device old=index<0?new Device("",""):devices.get(index);Uri existing=Uri.parse(old.url);
        LinearLayout form=vertical();form.setPadding(dp(20),dp(10),dp(20),dp(10));
        EditText name=field(form,"Camera / NVR channel name","Entrance / NVR CH 1",old.name,InputType.TYPE_CLASS_TEXT);
        EditText group=field(form,"Camera space","Home / Office / Warehouse",old.group,InputType.TYPE_CLASS_TEXT);if(!spaces().isEmpty())form.addView(button("Choose saved space",()->{String[] names=spaces().toArray(new String[0]);new AlertDialog.Builder(this).setTitle("Select space").setItems(names,(x,y)->group.setText(names[y])).show();}));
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
            Device d=new Device(n,u.toString());d.group=group.getText().toString().trim();d.favorite=old.favorite;d.sub=subRaw;if(index>=0&&old.url.equals(d.url)){d.id=old.id;d.onvif=old.onvif;d.profile=old.profile;d.recorder=old.recorder;if(old.sub.equals(d.sub))d.verifiedStream=old.verifiedStream;}if(index<0)devices.add(d);else devices.set(index,d);if(save()){dialog.dismiss();if(index<0){openSavedLive(d);}else showHome();}else{if(index<0)devices.remove(devices.size()-1);else devices.set(index,old);}
        });
    }
    void showLive(){if(!signedIn()){showLogin();return;}ArrayList<Integer> accessible=recorderFilter.isEmpty()?visibleIndices():recorderIndices(recorderFilter);if(accessible.isEmpty()){showHome();toast("No accessible cameras.");return;}if(!accessible.contains(selected))selected=accessible.get(0);int start=accessible.indexOf(selected);if(count==1&&!localProfile().getBoolean("standard_live_player",false)){showSoftwareCamera(selected);return;}if(count==1&&!full){showCameraDetail(selected);return;}live=true;reset();
        if(!full){heading("LIVE MONITOR",count==4?"JAPZ VISION PRO  /  COMPATIBILITY GRID":"JAPZ VISION PRO  /  RTSP");}
        LinearLayout nav=horizontal();rowButton(nav,full?"Exit full":"Devices",()->{if(full){full=false;showLive();}else if(!recorderFilter.isEmpty())showRecorder(recorderFilter);else showHome();});rowButton(nav,count+"-view",this::gridPicker);rowButton(nav,mute?"Sound on":"Mute",()->{mute=!mute;for(int i=0;i<players.size();i++)players.get(i).setVolume(!mute&&i==0?1f:0f);for(GridStream stream:gridStreams)stream.volume();((Button)nav.getChildAt(2)).setText(mute?"Sound on":"Mute");});if(!full)rowButton(nav,"Full screen",()->{full=true;showLive();});root.addView(nav);gap(root,5);
        int rows=(int)Math.sqrt(count),cols=rows;LinearLayout grid=vertical();root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        for(int r=0;r<rows;r++){LinearLayout line=horizontal();grid.addView(line,new LinearLayout.LayoutParams(-1,0,1));for(int c=0;c<cols;c++){int pos=start+r*cols+c;int i=pos<accessible.size()?accessible.get(pos):-1;LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);p.setMargins(dp(2),dp(2),dp(2),dp(2));line.addView(i>=0?(count==4?softwareGridTile(i,r*cols+c):tile(i)):emptyTile(),p);}}
        if(!full){LinearLayout quality=horizontal();rowButton(quality,lowBandwidth?"Quality: Substream":"Quality: Main",()->{lowBandwidth=!lowBandwidth;showLive();});if(count==4)rowButton(quality,localProfile().getBoolean("grid_hw_v1",false)?"Hardware":"Software",()->{localProfile().edit().putBoolean("grid_hw_v1",!localProfile().getBoolean("grid_hw_v1",false)).apply();showLive();});if(count==1&&allowed("ptz"))rowButton(quality,"PTZ",()->ptzDialog(devices.get(selected)));root.addView(quality);LinearLayout bottom=horizontal();rowButton(bottom,"Previous",()->{selected=accessible.get(Math.max(0,start-count));showLive();});rowButton(bottom,"Channels",()->jumpChannels(accessible));rowButton(bottom,"Reconnect",this::showLive);rowButton(bottom,"Next",()->{if(start+count<accessible.size()){selected=accessible.get(start+count);showLive();}});root.addView(bottom);root.addView(txt("Channels "+(start+1)+"–"+Math.min(start+count,accessible.size())+" of "+accessible.size()+"  •  Audio: first channel only",11,MUTED));}
    }
    private void openSavedLive(Device requested){
        if(!signedIn())return;
        for(int i=0;i<devices.size();i++){
            Device actual=devices.get(i);if(actual.url.equals(requested.url)&&canView(actual)){
                recorderFilter=recorderKey(actual);selected=i;count=1;full=false;replayUrl=null;
                localProfile().edit().putBoolean("standard_live_player",true).apply();showLive();return;
            }
        }
        showHome();toast("No authorized saved camera available.");
    }
    // Single-camera playback defaults to the independent native RTSP decoder.
    // Do not infer a correct picture from a successful RTP connection or video-output event.
    private InlineLive inlineLive;
    private void closeInlineLive(){InlineLive old=inlineLive;inlineLive=null;if(old!=null)old.close();}
    private String liveQualityKey(Device d){return "live_quality_v2_"+d.id;}
    private void showSoftwareCamera(int index){
        if(index<0||index>=devices.size()||!canView(devices.get(index))){showHome();return;}
        Device d=devices.get(index);selected=index;count=1;live=true;page="Camera";replayUrl=null;reset();dashboardBackground();
        LinearLayout top=horizontal();top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(button("‹",()->{if(full){full=false;showLive();}else returnFromCamera();}),lp(dp(42),dp(44)));
        TextView title=bold(d.name,18,WHITE);title.setSingleLine(true);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(master())top.addView(button("⚙",()->cameraVideoSettings(index)),lp(dp(42),dp(44)));root.addView(top);gap(root,5);
        org.videolan.libvlc.util.VLCVideoLayout view=new org.videolan.libvlc.util.VLCVideoLayout(this);view.setBackgroundColor(Color.BLACK);view.setKeepScreenOn(true);
        if(full)root.addView(view,new LinearLayout.LayoutParams(-1,0,1));else{
            int h=Math.min((getResources().getDisplayMetrics().widthPixels-dp(32))*9/16,Math.max(dp(120),getResources().getDisplayMetrics().heightPixels*42/100));root.addView(view,lp(-1,h));
        }
        TextView status=txt("Preparing video…",13,GOLD);status.setPadding(dp(5),dp(6),dp(5),dp(6));root.addView(status);
        LinearLayout controls=horizontal();rowButton(controls,"Pause / play",()->{if(inlineLive!=null)inlineLive.togglePause();});
        Button audio=button(mute?"Sound on":"Mute",()->{});audio.setOnClickListener(v->{if(inlineLive==null)return;mute=!mute;inlineLive.volume();audio.setText(mute?"Sound on":"Mute");});controls.addView(audio,new LinearLayout.LayoutParams(0,dp(46),1));
        rowButton(controls,full?"Exit full":"Full screen",()->{full=!full;showLive();});root.addView(controls);
        if(full){view.post(()->{if(!foreground||!signedIn()||!canView(d)||!view.isAttachedToWindow())return;inlineLive=new InlineLive(d,view,status,null,null);inlineLive.start();});return;}
        ScrollView scroll=new ScrollView(this);LinearLayout body=vertical();scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout qualityRow=horizontal();Button quality=button("Quality",()->{});qualityRow.addView(quality,new LinearLayout.LayoutParams(0,dp(46),1));quality.setEnabled(!substreamFor(d).equals(d.url));
        Button decoder=button("Software",()->{});qualityRow.addView(decoder,new LinearLayout.LayoutParams(0,dp(46),1));rowButton(qualityRow,"Reconnect",()->{if(inlineLive!=null)inlineLive.start();});body.addView(qualityRow);gap(body,6);
        quality.setOnClickListener(v->{if(inlineLive!=null)inlineLive.switchStream();});
        decoder.setOnClickListener(v->{if(inlineLive!=null)inlineLive.switchDecoder();});
        LinearLayout navigation=horizontal();rowButton(navigation,"Previous",()->moveCamera(-1));rowButton(navigation,"Channels",()->jumpChannels(recorderFilter.isEmpty()?visibleIndices():recorderIndices(recorderFilter)));rowButton(navigation,"Next",()->moveCamera(1));body.addView(navigation);
        LinearLayout views=horizontal();rowButton(views,"Camera list",this::returnFromCamera);rowButton(views,"4-camera view",()->{count=4;lowBandwidth=true;full=false;showLive();});body.addView(views);
        LinearLayout tools=horizontal();rowButton(tools,"Picture OK",()->{if(inlineLive!=null)inlineLive.confirmPicture();});rowButton(tools,"Picture distorted",()->{if(inlineLive!=null)inlineLive.pictureProblem();});body.addView(tools);gap(body,5);
        if(allowed("snapshot"))body.addView(button("Snapshot",()->{if(inlineLive==null||!inlineLive.active()||!inlineLive.output){toast("Wait for a camera picture.");return;}SurfaceView sf=findVideoSurface(view);if(sf==null){toast("Snapshot unavailable on this video surface.");return;}captureSurface(sf);}),lp(-1,dp(46)));
        if(allowed("ptz")&&!d.onvif.isEmpty()&&!d.profile.isEmpty())body.addView(button("PTZ controls",()->ptzDialog(d)),lp(-1,dp(46)));
        body.addView(button("Switch to standard player",()->{localProfile().edit().putBoolean("standard_live_player",true).apply();showLive();}),lp(-1,dp(46)));
        if(master())body.addView(button("Video encryption / verification code",()->videoEncryptionSettings(d)),lp(-1,dp(46)));
        body.addView(txt("Low-bandwidth substream is tried first for unconfirmed cameras. The alternate stream is tried once if video fails. Software decoding cannot decrypt proprietary encrypted streams. Only confirm the picture if you can actually see the camera.",12,MUTED));
        LinearLayout tabs=horizontal();rowButton(tabs,"Live Video",()->{});if(master())rowButton(tabs,"Playback",()->{if(!d.onvif.isEmpty())onvifLogin(d.onvif);else manualReplay();});rowButton(tabs,"Events",this::showEvents);root.addView(tabs);
        view.post(()->{if(!foreground||!signedIn()||!canView(d)||!view.isAttachedToWindow())return;inlineLive=new InlineLive(d,view,status,quality,decoder);inlineLive.start();});
    }
    private SurfaceView findVideoSurface(View v){
        if(v instanceof SurfaceView&&v.getWidth()>0&&v.getHeight()>0)return (SurfaceView)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){SurfaceView found=findVideoSurface(g.getChildAt(i));if(found!=null)return found;}}return null;
    }
    private void moveCamera(int delta){
        ArrayList<Integer> list=recorderFilter.isEmpty()?visibleIndices():recorderIndices(recorderFilter);int at=list.indexOf(selected),next=at+delta;if(at<0||next<0||next>=list.size()){toast("No more channels in this direction.");return;}selected=list.get(next);count=1;showLive();
    }
    private final class InlineLive {
        final Device device;final org.videolan.libvlc.util.VLCVideoLayout view;final TextView status;final Button quality,decoder;
        org.videolan.libvlc.LibVLC lib;org.videolan.libvlc.MediaPlayer player;String stream;boolean software=true,output=false,fallbackUsed=false,confirmed=false;
        final Runnable timeout;
        InlineLive(Device d,org.videolan.libvlc.util.VLCVideoLayout v,TextView st,Button q,Button de){device=d;view=v;status=st;quality=q;decoder=de;stream="sub".equals(localProfile().getString(liveQualityKey(d),"main".equals(d.verifiedStream)?"main":"sub"))?substreamFor(d):d.url;timeout=()->{if(active()&&!output)retryOther("No video output");};}
        boolean active(){return inlineLive==this&&foreground&&canView(device)&&view.isAttachedToWindow()&&!isFinishing()&&!isDestroyed();}
        void stop(){handler.removeCallbacks(timeout);output=false;confirmed=false;org.videolan.libvlc.MediaPlayer p=player;player=null;if(p!=null){try{p.setEventListener(null);p.stop();}catch(Exception ignored){}try{p.detachViews();}catch(Exception ignored){}try{p.release();}catch(Exception ignored){}}org.videolan.libvlc.LibVLC l=lib;lib=null;if(l!=null)try{l.release();}catch(Exception ignored){}}
        void close(){stop();}
        // One alternate per explicit connection; no unbounded authentication retries.
        void retryOther(String reason){
            if(!active())return;
            String other=stream.equals(device.url)?substreamFor(device):device.url;
            if(!fallbackUsed&&!other.equals(stream)){fallbackUsed=true;stream=other;startAttempt();return;}
            stop();status.setText(reason+" • check recorder login, channel, H.264/H.265 and LAN/VPN. Try standard player or manufacturer encrypted video.");state(device,"Last stream: no video");
        }
        void start(){fallbackUsed=false;startAttempt();}
        void startAttempt(){
            if(!active())return;stop();String mode=stream.equals(device.url)?"Main stream":"Substream";if(quality!=null)quality.setText(mode);if(decoder!=null)decoder.setText(software?"Software":"Hardware");status.setText("Connecting • "+mode+" • "+(software?"Software":"Hardware"));status.setTextColor(GOLD);
            try{ArrayList<String> opts=new ArrayList<>();opts.add("--rtsp-tcp");opts.add("--network-caching=1500");opts.add("--live-caching=1500");opts.add("--no-video-title-show");lib=new org.videolan.libvlc.LibVLC(MainActivity.this,opts);
                final org.videolan.libvlc.MediaPlayer p=new org.videolan.libvlc.MediaPlayer(lib);player=p;p.attachViews(view,null,false,false);
                p.setEventListener(event->{if(!active()||player!=p)return;
                    if(event.type==org.videolan.libvlc.MediaPlayer.Event.Vout){if(event.getVoutCount()>0){output=true;handler.removeCallbacks(timeout);if(!confirmed){status.setText("Video output active • check picture");state(device,"Video output — picture not verified");}}else{output=false;confirmed=false;status.setText("Waiting for video output…");handler.removeCallbacks(timeout);handler.postDelayed(timeout,22000);}}
                    else if(event.type==org.videolan.libvlc.MediaPlayer.Event.EncounteredError){boolean hadOutput=output;output=false;handler.removeCallbacks(timeout);handler.post(()->{if(!active()||player!=p)return;if(hadOutput){stop();status.setText("Stream interrupted • tap Reconnect");state(device,"Last stream: interrupted");}else retryOther("Video failed");});}
                    else if(event.type==org.videolan.libvlc.MediaPlayer.Event.EndReached){boolean hadOutput=output;output=false;handler.removeCallbacks(timeout);handler.post(()->{if(!active()||player!=p)return;if(hadOutput){stop();status.setText("Stream ended — reconnect");}else retryOther("Stream ended before video");});}
                });
                org.videolan.libvlc.Media media=new org.videolan.libvlc.Media(lib,Uri.parse(stream));try{media.setHWDecoderEnabled(!software,false);p.setMedia(media);}finally{media.release();}
                p.setVolume(mute?0:100);p.play();handler.postDelayed(timeout,22000);
            }catch(Exception|LinkageError ex){stop();status.setText("Compatibility decoder unavailable • use standard player");}
        }
        void switchStream(){if(!active())return;String other=stream.equals(device.url)?substreamFor(device):device.url;if(!other.equals(stream)){stream=other;start();}}
        void switchDecoder(){if(active()){software=!software;start();}}
        void volume(){if(active()&&player!=null)player.setVolume(mute?0:100);}
        void togglePause(){if(active()&&player!=null){if(player.isPlaying())player.pause();else player.play();}}
        void confirmPicture(){if(!active()||!output){toast("Wait for the picture first.");return;}confirmed=true;localProfile().edit().putString(liveQualityKey(device),stream.equals(device.url)?"main":"sub").apply();status.setText("● LIVE • picture confirmed");status.setTextColor(0xff72d99b);state(device,"Last stream: live");}
        void pictureProblem(){if(!active())return;state(device,"Picture reported distorted");status.setText("Picture not verified");status.setTextColor(GOLD);new AlertDialog.Builder(MainActivity.this).setTitle("Black or flashing picture").setMessage("Try the other stream or decoder. If both streams are distorted, compare this same channel using the recorder's authorized client. Proprietary stream encryption needs the manufacturer SDK and verification code; changing decoder cannot decrypt it. Do not disable office security settings.").setPositiveButton("Try other stream",(a,b)->switchStream()).setNeutralButton("Switch decoder",(a,b)->switchDecoder()).setNegativeButton("Close",null).show();}
    }
    void showCameraDetail(int index){
        if(index<0||index>=devices.size()||!canView(devices.get(index))){showHome();return;}
        Device d=devices.get(index);selected=index;count=1;live=true;page="Camera";replayUrl=null;reset();dashboardBackground();
        LinearLayout top=horizontal();top.setGravity(Gravity.CENTER_VERTICAL);top.addView(button("‹",this::returnFromCamera),lp(dp(42),dp(44)));TextView title=bold(d.name,18,WHITE);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(master())top.addView(button("⚙",()->cameraVideoSettings(index)),lp(dp(42),dp(44)));root.addView(top);gap(root,5);
        android.widget.FrameLayout video=new android.widget.FrameLayout(this);video.setBackgroundColor(Color.BLACK);int videoHeight=Math.min((getResources().getDisplayMetrics().widthPixels-dp(32))*9/16,Math.max(dp(120),getResources().getDisplayMetrics().heightPixels*42/100));
        PlayerView pv=new PlayerView(this);pv.setUseController(false);pv.setKeepScreenOn(true);video.addView(pv,new android.widget.FrameLayout.LayoutParams(-1,-1));root.addView(video,lp(-1,videoHeight));
        TextView status=txt("Connecting…",12,GOLD);status.setPadding(dp(8),dp(6),dp(8),dp(6));status.setBackgroundColor(0x99000000);android.widget.FrameLayout.LayoutParams st=new android.widget.FrameLayout.LayoutParams(-1,-2,Gravity.TOP);video.addView(status,st);
        ScrollView scroll=new ScrollView(this);LinearLayout content=vertical();scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        ExoPlayer player=new ExoPlayer.Builder(this).build();players.add(player);pv.setPlayer(player);player.setVolume(mute?0f:1f);
        LinearLayout transport=horizontal();rowButton(transport,"Pause / play",()->{if(players.contains(player)){if(player.isPlaying())player.pause();else player.play();}});rowButton(transport,mute?"Sound on":"Mute",()->{if(players.contains(player)){mute=!mute;player.setVolume(mute?0f:1f);((Button)transport.getChildAt(1)).setText(mute?"Sound on":"Mute");}});rowButton(transport,"Full screen",()->{full=true;showLive();});content.addView(transport);gap(content,8);
        LinearLayout tools=horizontal();final LiveAttempt attempt=new LiveAttempt(d,player,status);Button quality=button("Quality",()->attempt.switchQuality());quality.setEnabled(!substreamFor(d).equals(d.url));tools.addView(quality,new LinearLayout.LayoutParams(0,dp(46),1));attempt.quality=quality;if(allowed("snapshot"))rowButton(tools,"Snapshot",()->{if(players.contains(player))snapshot(pv,player);});rowButton(tools,"Nearby devices",this::returnFromCamera);content.addView(tools);gap(content,12);
        LinearLayout ptz=vertical();ptz.setPadding(dp(12),dp(14),dp(12),dp(14));ptz.setGravity(Gravity.CENTER);ptz.setBackground(premium(false));ptz.addView(bold("Camera controls",17,WHITE));gap(ptz,8);
        boolean supported=!d.onvif.isEmpty()&&!d.profile.isEmpty()&&allowed("ptz");
        Button control=button("↑   ←   PTZ   →   ↓",()->ptzDialog(d));control.setEnabled(supported);ptz.addView(control,lp(-1,dp(58)));TextView note=txt(supported?"Open pan, tilt and zoom controls":"PTZ requires a supported camera and permission",12,MUTED);note.setGravity(Gravity.CENTER);ptz.addView(note);content.addView(ptz);gap(content,10);
        LinearLayout quick=horizontal();rowButton(quick,"Reconnect",()->attempt.begin(attempt.current,true));rowButton(quick,"Channels",()->jumpChannels(recorderFilter.isEmpty()?visibleIndices():recorderIndices(recorderFilter)));content.addView(quick);
        Button repair=button("Black / distorted video? Compatibility player",()->openCompatibility(d,attempt));repair.setBackground(premium(false));content.addView(repair,lp(-1,dp(50)));gap(content,5);
        if(master()){Button encryption=button("Video encryption / verification code",()->videoEncryptionSettings(d));encryption.setBackground(premium(false));content.addView(encryption,lp(-1,dp(48)));}
        LinearLayout tabs=horizontal();rowButton(tabs,"Live Video",()->{});if(master())rowButton(tabs,"Playback",()->{if(!d.onvif.isEmpty())onvifLogin(d.onvif);else manualReplay();});rowButton(tabs,"Events",this::showEvents);root.addView(tabs);
        content.addView(button("Use software live player",()->{localProfile().edit().putBoolean("standard_live_player",false).apply();showLive();}),lp(-1,dp(46)));
        attempt.autoCompatibility=true;attempt.begin(preferredLiveStream(d),true);
    }
    // One bounded fallback per explicit play/reconnect. Never retry rejected credentials.
    private final class LiveAttempt implements Player.Listener {
        final Device device;final ExoPlayer player;final TextView status;Button quality;
        String current="";boolean fallbackUsed=false,seenFrame=false,failed=false,autoCompatibility=false;
        final Runnable timeout=()->{if(active()&&!seenFrame&&!failed){if(!fallback("No video frame received"))finishFailure("No video frame received. Check camera channel, H.264 encoding and LAN/VPN route.");}};
        LiveAttempt(Device d,ExoPlayer p,TextView t){device=d;player=p;status=t;p.addListener(this);}
        boolean active(){return players.contains(player)&&canView(device)&&!isFinishing()&&!isDestroyed();}
        String alternate(){String sub=substreamFor(device);return current.equals(device.url)?sub:device.url;}
        void label(String text,int color){status.setText(text);status.setTextColor(color);}
        boolean fallback(String why){
            String other=alternate();if(!active()||fallbackUsed||other.equals(current)||seenFrame||count>4)return false;
            fallbackUsed=true;begin(other,false);return true;
        }
        void begin(String url,boolean resetFallback){
            if(!active())return;handler.removeCallbacks(timeout);
            if(resetFallback)fallbackUsed=false;
            current=url;seenFrame=false;failed=false;
            boolean main=current.equals(device.url);
            if(quality!=null)quality.setText(main?"Main stream":"Substream");
            label("Connecting · "+(main?"main stream":"substream"),GOLD);
            try{
                player.stop();player.clearMediaItems();
                player.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(url)));
                player.prepare();player.play();handler.postDelayed(timeout,18000);
            }catch(Exception ex){finishFailure("Unable to start video. Check the saved stream address.");}
        }
        void switchQuality(){if(!active())return;String other=alternate();if(!other.equals(current))begin(other,false);}
        void fail(String message){handler.removeCallbacks(timeout);failed=true;label(message,GOLD);state(device,"Last stream: error");}
        void finishFailure(String message){
            if(!active()||failed)return;boolean tryNative=autoCompatibility&&!seenFrame&&count==1&&!full&&page.equals("Camera");fail(message);
            if(tryNative){autoCompatibility=false;label("Trying compatibility decoder…",GOLD);handler.post(()->{if(active()&&count==1&&page.equals("Camera")&&selected>=0&&selected<devices.size()&&devices.get(selected)==device){localProfile().edit().putBoolean("standard_live_player",false).apply();showLive();}});}
        }
        public void onPlaybackStateChanged(int v){
            if(!active()||failed)return;if(v==Player.STATE_BUFFERING)label("Buffering · "+(current.equals(device.url)?"main":"substream"),GOLD);else if(v==Player.STATE_ENDED){if(!seenFrame&&!fallback("Stream ended"))finishFailure("Stream ended before video");else if(seenFrame)fail("Stream ended — tap Reconnect");}
        }
        public void onRenderedFirstFrame(){
            if(!active()||failed)return;seenFrame=true;handler.removeCallbacks(timeout);label("Video frames received · "+(current.equals(device.url)?"Main":"Substream"),GOLD);state(device,"Video frames received — picture not verified");
        }
        public void onPlayerError(PlaybackException e){
            if(!active())return;handler.removeCallbacks(timeout);
            if(authRejected(e)){fail(rtspDiagnostic(e));return;}
            if(!fallback(rtspDiagnostic(e)))finishFailure(rtspDiagnostic(e));
        }
    }
    void cameraVideoSettings(int index){
        if(!masterOnly()||index<0||index>=devices.size()||!canView(devices.get(index)))return;
        Device d=devices.get(index);
        new AlertDialog.Builder(this).setTitle("Camera settings").setItems(new String[]{"Edit camera connection","Video encryption / verification code"},(a,b)->{if(!canView(d))return;if(b==0)editDevice(index);else videoEncryptionSettings(d);}).setNegativeButton("Close",null).show();
    }
    int cloudChannel(Device d){
        try{Uri u=Uri.parse(d.url);String path=u.getPath();if(path!=null&&path.toLowerCase(Locale.ROOT).startsWith("/streaming/channels/")){int n=Integer.parseInt(u.getLastPathSegment())/100;if(n>=1&&n<=256)return n;}
            if(path!=null&&path.equals("/cam/realmonitor")){int n=Integer.parseInt(u.getQueryParameter("channel"));if(n>=1&&n<=256)return n;}
        }catch(Exception ignored){}return 1;
    }
    void videoEncryptionSettings(Device d){
        if(!masterOnly()||!signedIn()||!canView(d))return;
        LinearLayout f=vertical();f.setPadding(dp(18),dp(16),dp(18),dp(16));f.setBackground(premium(false));
        android.app.Dialog dialog=connectionPanel(f,false);
        f.addView(bold("Video Encryption",22,WHITE));gap(f,8);
        f.addView(txt(d.name,15,GOLD));gap(f,8);
        f.addView(txt("If your NVR uses manufacturer stream encryption, use its current device verification code to unlock video through an authorized manufacturer SDK.",14,WHITE));gap(f,12);
        f.addView(txt("Direct RTSP / compatibility player: proprietary encrypted streams cannot be unlocked by entering a code here. Video can be black or distorted for several reasons; encryption is one possibility.",13,MUTED));gap(f,12);
        addTile(f,dialog,"◇","Encrypted EZVIZ live view",EzvizCloud.configured()?"Enter your authorized token, serial and encryption code":"Developer SDK configuration required",()->ezvizCloud("",cloudChannel(d),true));
        addTile(f,dialog,"☁","Hik-Connect encrypted video","Check authorized recorder channels • SDK required for playback",()->hikTeamChannels(""));
        f.addView(txt("Keep encryption enabled. Never share your verification code in chat. VPN encryption protects network traffic but does not decrypt proprietary video.",12,MUTED));gap(f,6);f.addView(button("Close",dialog::dismiss),lp(-1,dp(46)));dialog.show();
    }
    private android.app.Dialog compatibilityDialog;
    private org.videolan.libvlc.LibVLC compatibilityLib;
    private org.videolan.libvlc.MediaPlayer compatibilityPlayer;
    private void closeCompatibility(){
        android.app.Dialog old=compatibilityDialog;compatibilityDialog=null;
        if(old!=null&&old.isShowing())old.dismiss();
        releaseCompatibilityEngine();
    }
    private void releaseCompatibilityEngine(){
        org.videolan.libvlc.MediaPlayer p=compatibilityPlayer;compatibilityPlayer=null;
        if(p!=null){try{p.setEventListener(null);p.stop();}catch(Exception ignored){}try{p.detachViews();}catch(Exception ignored){}try{p.release();}catch(Exception ignored){}}
        org.videolan.libvlc.LibVLC lib=compatibilityLib;compatibilityLib=null;if(lib!=null)try{lib.release();}catch(Exception ignored){}
    }
    void openCompatibility(Device d,LiveAttempt original){
        if(!canView(d)||!original.active())return;
        closeCompatibility();
        handler.removeCallbacks(original.timeout);original.failed=true;original.player.stop();
        android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
        compatibilityDialog=dialog;
        LinearLayout panel=vertical();panel.setBackgroundColor(BG);panel.setPadding(dp(12),dp(14),dp(12),dp(14));
        LinearLayout header=horizontal();header.setGravity(Gravity.CENTER_VERTICAL);header.addView(button("‹",dialog::dismiss),lp(dp(44),dp(44)));TextView title=bold(d.name+" • Compatibility",18,WHITE);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));panel.addView(header);gap(panel,8);
        org.videolan.libvlc.util.VLCVideoLayout view=new org.videolan.libvlc.util.VLCVideoLayout(this);view.setBackgroundColor(Color.BLACK);view.setKeepScreenOn(true);panel.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        TextView status=txt("Starting software decoder…",13,GOLD);panel.addView(status);gap(panel,8);
        final String[] stream={original.current.isEmpty()?d.url:original.current};final boolean[] software={true};
        final Runnable timeout=()->{if(compatibilityDialog==dialog&&canView(d))status.setText("No confirmed video output. Try the other stream or check NVR encoding and permissions.");};
        LinearLayout quality=horizontal();Button swap=button("Try other stream",()->{});quality.addView(swap,new LinearLayout.LayoutParams(0,dp(46),1));swap.setEnabled(!substreamFor(d).equals(d.url));
        Button decoder=button("Software decoder",()->{});quality.addView(decoder,new LinearLayout.LayoutParams(0,dp(46),1));panel.addView(quality);
        LinearLayout control=horizontal();Button pause=button("Pause / play",()->{if(compatibilityPlayer!=null&&canView(d)){if(compatibilityPlayer.isPlaying())compatibilityPlayer.pause();else compatibilityPlayer.play();}});control.addView(pause,new LinearLayout.LayoutParams(0,dp(46),1));Button audio=button(mute?"Sound on":"Mute",()->{if(compatibilityPlayer!=null&&canView(d)){mute=!mute;compatibilityPlayer.setVolume(mute?0:100);}});audio.setOnClickListener(v->{if(compatibilityPlayer!=null&&canView(d)){mute=!mute;compatibilityPlayer.setVolume(mute?0:100);audio.setText(mute?"Sound on":"Mute");}});control.addView(audio,new LinearLayout.LayoutParams(0,dp(46),1));panel.addView(control);
        Runnable start=()->{
            if(compatibilityDialog!=dialog||!canView(d))return;handler.removeCallbacks(timeout);releaseCompatibilityEngine();
            status.setText("Connecting • "+(stream[0].equals(d.url)?"Main":"Substream")+" • "+(software[0]?"Software":"Hardware"));
            try{
                ArrayList<String> options=new ArrayList<>();options.add("--rtsp-tcp");options.add("--network-caching=900");options.add("--no-video-title-show");
                compatibilityLib=new org.videolan.libvlc.LibVLC(this,options);
                final org.videolan.libvlc.MediaPlayer engine=new org.videolan.libvlc.MediaPlayer(compatibilityLib);compatibilityPlayer=engine;
                engine.attachViews(view,null,false,false);
                engine.setEventListener(event->{if(compatibilityDialog!=dialog||compatibilityPlayer!=engine||!canView(d))return;
                    if(event.type==org.videolan.libvlc.MediaPlayer.Event.Vout&&event.getVoutCount()>0){handler.removeCallbacks(timeout);status.setText("Video output active • check the picture");}
                    else if(event.type==org.videolan.libvlc.MediaPlayer.Event.EncounteredError){handler.removeCallbacks(timeout);status.setText("Compatibility playback failed. Check login, video format and network.");}
                    else if(event.type==org.videolan.libvlc.MediaPlayer.Event.EndReached){handler.removeCallbacks(timeout);status.setText("Stream ended. Tap Reconnect.");}
                });
                org.videolan.libvlc.Media media=new org.videolan.libvlc.Media(compatibilityLib,Uri.parse(stream[0]));
                try{media.setHWDecoderEnabled(!software[0],false);engine.setMedia(media);}finally{media.release();}
                engine.setVolume(mute?0:100);engine.play();handler.postDelayed(timeout,18000);
            }catch(Exception|LinkageError ex){releaseCompatibilityEngine();status.setText("Compatibility decoder could not start on this device.");}
        };
        swap.setOnClickListener(v->{stream[0]=stream[0].equals(d.url)?substreamFor(d):d.url;start.run();});
        decoder.setOnClickListener(v->{software[0]=!software[0];decoder.setText(software[0]?"Software decoder":"Hardware decoder");start.run();});
        panel.addView(button("Reconnect",start),lp(-1,dp(46)));gap(panel,5);
        panel.addView(txt("Alternative built-in decoder for distorted or black RTSP video. Snapshot and multi-camera view remain in the standard player.",12,MUTED));
        dialog.setOnDismissListener(v->{handler.removeCallbacks(timeout);if(compatibilityDialog==dialog){compatibilityDialog=null;releaseCompatibilityEngine();if(foreground&&original.active())original.begin(original.current,true);}});
        dialog.setContentView(panel);dialog.show();if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setStatusBarColor(BG);dialog.getWindow().setNavigationBarColor(BG);dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
        view.post(start);
    }
    void jumpChannels(ArrayList<Integer> accessible){
        if(!signedIn()||accessible.isEmpty())return;String[] labels=new String[accessible.size()];for(int i=0;i<labels.length;i++)labels[i]=String.format(Locale.ROOT,"%02d  %s",i+1,devices.get(accessible.get(i)).name);
        new AlertDialog.Builder(this).setTitle("Jump to camera").setItems(labels,(a,b)->{selected=accessible.get(b);showLive();}).setNegativeButton("Close",null).show();
    }
    void returnFromCamera(){full=false;live=false;if(!recorderFilter.isEmpty())showRecorder(recorderFilter);else showHome();}
    LinearLayout emptyTile(){LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER);tile.setBackground(bg(PANEL,0));tile.addView(txt("No channel",13,MUTED));return tile;}
    private final ArrayList<PreviewCard> previewCards=new ArrayList<>();
    private final Runnable previewTick=new Runnable(){public void run(){
        if(!foreground||!signedIn()||isFinishing()||isDestroyed()||!(page.equals("Devices")||page.equals("Recorder"))||previewCards.isEmpty())return;
        if(!localProfile().getBoolean("camera_previews_v1",true)){for(PreviewCard c:previewCards)c.stop();return;}
        if(checking){handler.postDelayed(this,500);return;}
        ArrayList<PreviewCard> wanted=new ArrayList<>();
        for(PreviewCard c:previewCards){
            android.graphics.Rect visible=new android.graphics.Rect();
            if(canView(c.device)&&c.frame.isShown()&&c.frame.getGlobalVisibleRect(visible)&&visible.height()>=Math.max(dp(60),c.frame.getHeight()/3)&&wanted.size()<1)wanted.add(c);
        }
        for(PreviewCard c:previewCards)if(!wanted.contains(c))c.stop();
        for(int k=0;k<wanted.size();k++)wanted.get(k).activate(k);
        handler.postDelayed(this,500);
    }};
    private void schedulePreviews(){handler.removeCallbacks(previewTick);if(!previewCards.isEmpty())handler.postDelayed(previewTick,250);}
    private void stopPreviewPlayback(){handler.removeCallbacks(previewTick);for(PreviewCard c:previewCards)c.stop();}
    private void watchPreview(Device d){
        if(!canView(d))return;int index=devices.indexOf(d);if(index<0)return;
        recorderFilter=recorderKey(d);selected=index;count=1;full=false;localProfile().edit().putBoolean("standard_live_player",true).apply();showLive();
    }
    private View previewCard(Device d){
        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
        frame.setBackground(bg(0xff101114,0xff45403a));frame.setClipToOutline(true);
        int width=getResources().getDisplayMetrics().widthPixels-dp(32);int height=Math.max(dp(130),Math.min(dp(290),width*9/16));
        LinearLayout.LayoutParams fp=lp(-1,height);frame.setLayoutParams(fp);
        TextView placeholder=txt("▷",36,GOLD);placeholder.setGravity(Gravity.CENTER);
        frame.addView(placeholder,new android.widget.FrameLayout.LayoutParams(-1,-1));placeholder.setOnClickListener(v->watchPreview(d));
        LinearLayout caption=horizontal();caption.setGravity(Gravity.CENTER_VERTICAL);caption.setPadding(dp(12),dp(16),dp(8),dp(10));
        caption.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0xd9000000,0xf0000000}));
        LinearLayout words=vertical();
        TextView state=txt(localProfile().getBoolean("camera_previews_v1",true)?"Tap to view • preview when visible":"Tap to view",12,0xffeeeeee);state.setMaxLines(1);state.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(state);
        TextView name=bold(d.name,17,WHITE);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(name);
        caption.addView(words,new LinearLayout.LayoutParams(0,-2,1));words.setOnClickListener(v->watchPreview(d));caption.setOnClickListener(v->watchPreview(d));
        if(master()){Button menu=button("⋮",()->cameraPreviewMenu(d));menu.setContentDescription("Camera options");menu.setBackground(bg(0x66000000,0));caption.addView(menu,lp(dp(40),dp(44)));}
        android.widget.FrameLayout.LayoutParams cp=new android.widget.FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);frame.addView(caption,cp);
        frame.setContentDescription(d.name+" camera preview");frame.setOnClickListener(v->watchPreview(d));
        PreviewCard card=new PreviewCard(d,frame,placeholder,state);previewCards.add(card);
        LinearLayout outer=vertical();outer.addView(frame,fp);return outer;
    }
    private void cameraPreviewMenu(Device d){
        if(!masterOnly()||!canView(d))return;int pos=devices.indexOf(d);if(pos<0)return;
        String key=recorderKey(d);String[] choices=key.isEmpty()?new String[]{"Live view","Edit camera","Toggle favorite","Test connection","Remove camera"}:new String[]{"Live view","Edit camera","Toggle favorite","Test connection","Remove camera","Recorder settings","Delete NVR"};
        new AlertDialog.Builder(this).setTitle(d.name).setItems(choices,(dialog,choice)->{
            if(!masterOnly()||!canView(d))return;int index=devices.indexOf(d);if(index<0)return;
            if(choice==0)watchPreview(d);else if(choice==1)editDevice(index);else if(choice==2){boolean old=d.favorite;d.favorite=!old;if(!save())d.favorite=old;if(page.equals("Recorder"))showRecorder(key);else renderDevices();}
            else if(choice==3)testDevice(d);
            else if(choice==4)new AlertDialog.Builder(this).setTitle("Remove camera?").setMessage(d.name+" — remove from JAPZ only.").setNegativeButton("Cancel",null).setPositiveButton("Remove",(x,y)->{if(!masterOnly())return;int at=devices.indexOf(d);if(at<0)return;stopPreviewPlayback();devices.remove(at);if(!save())devices.add(at,d);if(page.equals("Recorder"))showRecorder(key);else showHome();}).show();
            else if(choice==5)recorderSettings(key);else if(choice==6)confirmDeleteRecorder(key);
        }).setNegativeButton("Close",null).show();
    }
    private final class PreviewCard {
        final Device device;final android.widget.FrameLayout frame;final TextView placeholder,status;
        GridStream session;ExoPlayer standard;PlayerView standardView;boolean unavailable,received;
        final Runnable deadline=()->{if(standard!=null&&!received&&active())nativeFallback();};
        PreviewCard(Device d,android.widget.FrameLayout f,TextView ph,TextView st){device=d;frame=f;placeholder=ph;status=st;}
        boolean active(){return foreground&&signedIn()&&canView(device)&&frame.isAttachedToWindow()&&previewCards.contains(this)&&!isFinishing()&&!isDestroyed();}
        void activate(int order){
            if(session!=null||standard!=null||unavailable||!active())return;
            try{
                PlayerView view=new PlayerView(MainActivity.this);standardView=view;view.setUseController(false);view.setKeepScreenOn(true);
                frame.addView(view,0,new android.widget.FrameLayout.LayoutParams(-1,-1));placeholder.setVisibility(View.GONE);view.setOnClickListener(v->watchPreview(device));
                final ExoPlayer p=new ExoPlayer.Builder(MainActivity.this).build();standard=p;players.add(p);view.setPlayer(p);p.setVolume(0);received=false;
                p.addListener(new Player.Listener(){
                    public void onRenderedFirstFrame(){if(standard==p&&active()){received=true;handler.removeCallbacks(deadline);status.setText("Live preview • frames received");}}
                    public void onPlayerError(PlaybackException e){if(standard!=p||!active())return;boolean rejected=authRejected(e);handler.post(()->{if(standard!=p||!active())return;if(rejected){stopStandard();unavailable=true;placeholder.setVisibility(View.VISIBLE);status.setText("NVR login rejected • check credentials");}else nativeFallback();});}
                    public void onPlaybackStateChanged(int state){if(state==Player.STATE_ENDED&&standard==p&&active())handler.post(()->{if(standard==p&&active())nativeFallback();});}
                });
                status.setText("Connecting • preview");
                p.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(substreamFor(device))));p.prepare();p.play();handler.postDelayed(deadline,15000);
            }catch(Exception|LinkageError ex){nativeFallback();}
        }
        void stopStandard(){
            handler.removeCallbacks(deadline);ExoPlayer old=standard;standard=null;received=false;
            PlayerView v=standardView;standardView=null;if(v!=null){v.setPlayer(null);frame.removeView(v);}
            if(old!=null){players.remove(old);try{old.release();}catch(Exception ignored){}}
        }
        void nativeFallback(){
            stopStandard();if(!active()||session!=null)return;
            try{
                org.videolan.libvlc.util.VLCVideoLayout view=new org.videolan.libvlc.util.VLCVideoLayout(MainActivity.this);view.setBackgroundColor(Color.BLACK);
                frame.addView(view,0,new android.widget.FrameLayout.LayoutParams(-1,-1));placeholder.setVisibility(View.GONE);view.setOnClickListener(v->watchPreview(device));
                session=new GridStream(device,view,status,0,true);gridStreams.add(session);handler.postDelayed(session.launch,300);
            }catch(Exception|LinkageError ex){stop();unavailable=true;status.setText("Preview unavailable • tap to open");}
        }
        void stop(){
            boolean had=standard!=null||session!=null||unavailable;stopStandard();unavailable=false;GridStream old=session;session=null;
            if(old!=null){gridStreams.remove(old);old.close();frame.removeView(old.view);}
            if(had){placeholder.setVisibility(View.VISIBLE);status.setText("Tap to view • preview paused");}
        }
    }
    private final ArrayList<GridStream> gridStreams=new ArrayList<>();
    private org.videolan.libvlc.LibVLC gridLib;
    private void closeGridStreams(){
        ArrayList<GridStream> old=new ArrayList<>(gridStreams);gridStreams.clear();for(GridStream stream:old)stream.close();
        org.videolan.libvlc.LibVLC lib=gridLib;gridLib=null;if(lib!=null)try{lib.release();}catch(Exception ignored){}
    }
    private org.videolan.libvlc.LibVLC gridLibrary(){
        if(gridLib==null){ArrayList<String> options=new ArrayList<>();options.add("--rtsp-tcp");options.add("--network-caching=1500");options.add("--live-caching=1500");options.add("--no-video-title-show");gridLib=new org.videolan.libvlc.LibVLC(this,options);}return gridLib;
    }
    private LinearLayout softwareGridTile(int index,int slot){
        Device d=devices.get(index);if(!canView(d))return emptyTile();
        LinearLayout card=vertical();card.setBackground(bg(PANEL,0));TextView name=bold(d.name,14,WHITE);name.setSingleLine(true);name.setPadding(dp(6),dp(5),dp(5),dp(2));card.addView(name);
        TextView status=txt("Waiting to connect…",11,GOLD);status.setMaxLines(2);status.setEllipsize(android.text.TextUtils.TruncateAt.END);status.setPadding(dp(6),dp(2),dp(6),dp(4));card.addView(status,lp(-1,dp(40)));
        org.videolan.libvlc.util.VLCVideoLayout view=new org.videolan.libvlc.util.VLCVideoLayout(this);view.setBackgroundColor(Color.BLACK);view.setKeepScreenOn(true);card.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        GridStream stream=new GridStream(d,view,status,slot);gridStreams.add(stream);handler.postDelayed(stream.launch,350L+slot*900L);
        Runnable expand=()->{if(!canView(d))return;int pos=devices.indexOf(d);if(pos<0)return;selected=pos;count=1;full=false;localProfile().edit().putBoolean("standard_live_player",false).apply();showLive();};
        name.setOnClickListener(v->expand.run());view.setOnClickListener(v->expand.run());
        LinearLayout tools=horizontal();if(allowed("snapshot"))rowButton(tools,"Snapshot",()->{if(!stream.active()||!stream.output){toast("Wait for video output.");return;}SurfaceView sf=findVideoSurface(view);if(sf!=null)captureSurface(sf);else toast("Snapshot unavailable.");});rowButton(tools,"Expand",expand);card.addView(tools);return card;
    }
    private final class GridStream {
        final Device device;final org.videolan.libvlc.util.VLCVideoLayout view;final TextView status;final int slot;final boolean preview;final Runnable launch,timeout;
        org.videolan.libvlc.MediaPlayer player;String stream;boolean output=false,alternateTried=false;
        GridStream(Device d,org.videolan.libvlc.util.VLCVideoLayout v,TextView st,int n){this(d,v,st,n,false);}
        GridStream(Device d,org.videolan.libvlc.util.VLCVideoLayout v,TextView st,int n,boolean previewOnly){
            device=d;view=v;status=st;slot=n;preview=previewOnly;stream=preview?substreamFor(d):streamFor(d);
            launch=()->{if(active())start();};
            timeout=()->{if(!active()||output)return;String alternative=stream.equals(device.url)?substreamFor(device):device.url;
                if(!alternateTried&&!alternative.equals(stream)){alternateTried=true;stream=alternative;start();}
                else{stop();status.setText(preview?"Preview unavailable • tap to open":"No video output • Expand to test");if(!preview)state(device,"Grid: no video output");}};
        }
        boolean active(){return foreground&&gridStreams.contains(this)&&canView(device)&&view.isAttachedToWindow()&&!isFinishing()&&!isDestroyed();}
        void volume(){if(player!=null&&active())player.setVolume(!preview&&!mute&&slot==0?100:0);}
        void stop(){handler.removeCallbacks(timeout);output=false;org.videolan.libvlc.MediaPlayer p=player;player=null;if(p!=null){try{p.setEventListener(null);p.stop();}catch(Exception ignored){}try{p.detachViews();}catch(Exception ignored){}try{p.release();}catch(Exception ignored){}}}
        void close(){handler.removeCallbacks(launch);stop();}
        void start(){
            if(!active())return;stop();status.setText("Connecting • "+(stream.equals(device.url)?"Main":"Substream"));
            try{
                final org.videolan.libvlc.MediaPlayer p=new org.videolan.libvlc.MediaPlayer(gridLibrary());player=p;p.attachViews(view,null,false,false);
                p.setEventListener(event->{if(!active()||player!=p)return;
                    if(event.type==org.videolan.libvlc.MediaPlayer.Event.Vout){output=event.getVoutCount()>0;if(output){handler.removeCallbacks(timeout);status.setText(preview?"Decoder output • check picture":"Video output • check picture");if(!preview)state(device,"Grid: video output");}else{status.setText("Waiting for video…");handler.removeCallbacks(timeout);handler.postDelayed(timeout,22000);}}
                    else if(event.type==org.videolan.libvlc.MediaPlayer.Event.EncounteredError){boolean hadOutput=output;output=false;handler.removeCallbacks(timeout);handler.post(()->{if(!active()||player!=p)return;if(hadOutput){stop();status.setText("Stream interrupted • reopen");}else timeout.run();});}
                    else if(event.type==org.videolan.libvlc.MediaPlayer.Event.EndReached){boolean hadOutput=output;output=false;handler.removeCallbacks(timeout);handler.post(()->{if(!active()||player!=p)return;if(hadOutput){stop();status.setText("Stream ended • reconnect");}else timeout.run();});}
                });
                org.videolan.libvlc.Media media=new org.videolan.libvlc.Media(gridLibrary(),Uri.parse(stream));
                try{media.setHWDecoderEnabled(!preview&&localProfile().getBoolean("grid_hw_v1",false),false);p.setMedia(media);}finally{media.release();}
                volume();p.play();handler.postDelayed(timeout,22000);
            }catch(Exception|LinkageError ex){stop();status.setText("Decoder unavailable • Expand");}
        }
    }
    LinearLayout tile(int index){Device d=devices.get(index);if(!canView(d))return emptyTile();LinearLayout card=vertical();card.setBackground(bg(PANEL,0));TextView name=bold(d.name,14,WHITE);name.setSingleLine(true);name.setPadding(dp(4),dp(2),dp(4),dp(2));if(count>=9)name.setTextSize(10);card.addView(name);TextView status=txt("Connecting…",11,GOLD);status.setPadding(dp(7),0,dp(7),dp(4));if(count<=4)card.addView(status);
        PlayerView pv=new PlayerView(this);pv.setUseController(false);pv.setKeepScreenOn(true);card.addView(pv,new LinearLayout.LayoutParams(-1,0,1));
        ExoPlayer player=new ExoPlayer.Builder(this).build();players.add(player);pv.setPlayer(player);player.setVolume(!mute&&index==selected?1f:0f);
        LiveAttempt attempt=new LiveAttempt(d,player,status);attempt.begin(preferredLiveStream(d),true);
        if(count<=4){LinearLayout controls=horizontal();if(allowed("snapshot"))rowButton(controls,"Snapshot",()->snapshot(pv,player));if(count>1)rowButton(controls,"Expand",()->{selected=index;count=1;showLive();});card.addView(controls);}else{pv.setOnClickListener(v->{selected=index;count=1;showLive();});name.setOnClickListener(v->{selected=index;count=1;showLive();});}return card;
    }
    void snapshot(PlayerView view,ExoPlayer player){if(!allowed("snapshot")){toast("Snapshot permission required.");return;}if(player.getPlaybackState()!=Player.STATE_READY||!(view.getVideoSurfaceView() instanceof SurfaceView)){toast("Wait for a live camera image.");return;}SurfaceView surface=(SurfaceView)view.getVideoSurfaceView();if(surface.getWidth()<=0||surface.getHeight()<=0){toast("No camera frame available.");return;}
        captureSurface(surface);}
    void captureSurface(SurfaceView surface){if(!allowed("snapshot")||surface.getWidth()<=0||surface.getHeight()<=0){toast("Snapshot unavailable.");return;}
        Bitmap bitmap=Bitmap.createBitmap(surface.getWidth(),surface.getHeight(),Bitmap.Config.ARGB_8888);try{PixelCopy.request(surface,bitmap,result->{if(!allowed("snapshot")){bitmap.recycle();return;}if(result!=PixelCopy.SUCCESS){bitmap.recycle();toast("Snapshot failed. Camera may restrict capture.");return;}if(pendingSnapshot!=null)pendingSnapshot.recycle();pendingSnapshot=bitmap;Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png").putExtra(Intent.EXTRA_TITLE,"JAPZ_"+System.currentTimeMillis()+".png");try{startActivityForResult(intent,SAVE_IMAGE);}catch(Exception e){pendingSnapshot.recycle();pendingSnapshot=null;toast("No file picker available.");}},handler);}catch(Exception e){bitmap.recycle();toast("Snapshot not available.");}}
    @Override public void startActivityForResult(Intent intent,int requestCode){externalResultPending=requestCode>=0;try{super.startActivityForResult(intent,requestCode);}catch(RuntimeException e){externalResultPending=false;throw e;}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);externalResultPending=false;if(!signedIn()){if(pendingSnapshot!=null){pendingSnapshot.recycle();pendingSnapshot=null;}return;}if(request==QR_IMAGE){if(result==RESULT_OK&&data!=null&&data.getData()!=null&&master()){final Uri qrUri=data.getData();work("Reading QR image…",()->decodeQrImage(qrUri),this::handleQr);}return;}if(request==72){if(result==RESULT_OK&&data!=null&&data.getData()!=null){try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(data.getData(),"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){toast("No image viewer available.");}}return;}com.google.zxing.integration.android.IntentResult scan=com.google.zxing.integration.android.IntentIntegrator.parseActivityResult(request,result,data);if(scan!=null){if(scan.getContents()!=null)handleQr(scan.getContents());return;}if(request==SAVE_IMAGE&&pendingSnapshot!=null){if(!allowed("snapshot")){pendingSnapshot.recycle();pendingSnapshot=null;return;}try{if(result==RESULT_OK&&data!=null&&data.getData()!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null||!pendingSnapshot.compress(Bitmap.CompressFormat.PNG,100,out))throw new Exception();}toast("Snapshot saved.");}}catch(Exception e){toast("Could not save snapshot.");}finally{pendingSnapshot.recycle();pendingSnapshot=null;}}}

    interface Job<T>{T run() throws Exception;}
    interface Done<T>{void accept(T result);}
    <T> void work(String label,Job<T> job,Done<T> done){
        android.app.ProgressDialog p=new android.app.ProgressDialog(this);p.setMessage(label);p.setCancelable(false);p.show();
        new Thread(()->{try{T result=job.run();runOnUiThread(()->{if(isFinishing()||isDestroyed()||(onlineMode&&CentralSession.current!=central))return;p.dismiss();done.accept(result);});}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;p.dismiss();String m=e instanceof java.io.IOException?e.getMessage():"Unable to complete "+label.replace("…","")+". Check network access and the selected connection method.";new AlertDialog.Builder(this).setTitle("Connection unsuccessful").setMessage(m==null?"Check network and camera permissions.":m.replaceAll("(?i)rtsp://[^\\s]+","[stream address]")).setPositiveButton("OK",null).show();});}}).start();
    }
    void remoteAccessHelp(){recorderRemoteSetup("");}
    void recorderRemoteSetup(String key){
        if(!masterOnly()||!signedIn())return;
        ArrayList<Integer> channels=recorderIndices(key);
        String host=channels.isEmpty()?"your recorder IP":Uri.parse(devices.get(channels.get(0)).url).getHost();
        LinearLayout f=vertical();f.setPadding(dp(16),dp(16),dp(16),dp(16));f.setBackground(premium(false));
        android.app.Dialog d=connectionPanel(f,false);
        f.addView(bold("Remote viewing",22,WHITE));gap(f,8);
        f.addView(txt("View the same saved cameras on mobile data or another Wi-Fi network using a private VPN route. No public NVR ports are required.",14,MUTED));gap(f,12);
        f.addView(txt("1. Install cloudflared on an always-on Windows or Ubuntu PC on the NVR network. In Cloudflare Zero Trust create a private IP route for the NVR (its IPv4 address /32).\n\n2. Enroll the phone in your Cloudflare One organization in Traffic and DNS mode. Include that NVR IP in Split Tunnels and authorize only the required RTSP TCP port.\n\n3. Connect Cloudflare One on the phone, switch to mobile data, and test "+host+". Use the same NVR IP and device login; no public video hostname or Hikvision developer account is required.",14,WHITE));gap(f,12);
        addTile(f,d,"◎","Test remote connection","Check the saved NVR video service",()->{if(key.isEmpty())checkNvrIp();else testRecorderRemote(key);});
        addTile(f,d,"▣","JAPZ Own Server","Connect to your self-hosted WireGuard video server",this::addJapzGateway);
        addTile(f,d,"◇","Open phone VPN settings","Connect the approved VPN app",()->{try{startActivity(new Intent(android.provider.Settings.ACTION_VPN_SETTINGS));}catch(Exception ex){toast("Open Android Settings > Network & internet > VPN.");}});
        addTile(f,d,"▤","Cloudflare setup guide","Official private IP route and client setup",()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/private-net/cloudflared/connect-cidr/"))));
        addTile(f,d,"＋","Add NVR via Cloudflare","Use the NVR private IP after connecting Cloudflare One",()->directRecorder(""));
        addTile(f,d,"☁","Manufacturer cloud","Separate developer authorization required",()->cloudProviders(""));
        f.addView(txt("Cloudflare Workers login is separate from private network access. JAPZ does not provision the tunnel or enroll the phone automatically. Compatible RTSP video is required; Cloudflare cannot decrypt proprietary video. Keep the connector online.",12,MUTED));
        Button close=button("Close",d::dismiss);f.addView(close,lp(-1,dp(46)));d.show();
    }
    void testRecorderRemote(String key){
        if(!masterOnly()||!signedIn())return;
        ArrayList<Integer> channels=recorderIndices(key);if(channels.isEmpty()){toast("No saved recorder channels.");return;}
        Device camera=devices.get(channels.get(0));Uri u=Uri.parse(camera.url);String host=u.getHost();int port=u.getPort()<0?554:u.getPort();
        android.net.ConnectivityManager cm=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        android.net.NetworkCapabilities caps=cm==null?null:cm.getNetworkCapabilities(cm.getActiveNetwork());
        String network=caps==null?"No active network":caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)?"VPN active":caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)?"Mobile data":caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":"Other network";
        work("Testing saved recorder from current network…",()->{
            if(host==null||port<1||port>65535)return false;
            try(java.net.Socket sock=new java.net.Socket()){sock.connect(new java.net.InetSocketAddress(host,port),4000);return true;}catch(java.io.IOException ex){return false;}
        },ok->{if(!master()||!signedIn())return;AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(ok?"Video port reachable":"Recorder unreachable").setMessage("Network: "+network+"\nRecorder: "+host+":"+port+"\n\n"+(ok?"TCP route works. Open a camera to verify actual video and login.":"Connect the authorized VPN and check the site gateway, approved routes and firewall. Do not expose the recorder port to the public internet.")).setNegativeButton("Close",null);
            if(ok)b.setPositiveButton("View camera",(x,y)->{ArrayList<Integer> current=recorderIndices(key);if(!current.isEmpty()){recorderFilter=key;selected=current.get(0);count=1;showLive();}});else b.setPositiveButton("Remote setup",(x,y)->recorderRemoteSetup(key));b.show();});
    }
    private static boolean japzGatewayIp(String value){
        if(value==null||!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return false;
        String[] parts=value.split("\\.");int[] n=new int[4];
        for(int i=0;i<4;i++){n[i]=Integer.parseInt(parts[i]);if(n[i]>255||!parts[i].equals(String.valueOf(n[i])))return false;}
        return value.equals("10.66.0.1")||(n[0]==100&&n[1]>=64&&n[1]<=127);
    }
    void addJapzGateway(){
        if(!signedIn()||!masterOnly())return;
        LinearLayout form=vertical();form.setPadding(dp(20),dp(12),dp(20),dp(12));
        form.addView(txt("Connect your self-hosted WireGuard VPN first (or existing legacy Tailscale). Enter the viewing credentials from your JAPZ server. No manufacturer developer account or paid cloud is required.",14,WHITE));gap(form,8);
        EditText name=field(form,"Recorder name","Office NVR","",InputType.TYPE_CLASS_TEXT);
        EditText ip=field(form,"JAPZ server VPN IPv4","10.66.0.1","10.66.0.1",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText channels=field(form,"Configured channels (1–64)","4","4",InputType.TYPE_CLASS_NUMBER);
        EditText user=field(form,"Gateway username","japzviewer","japzviewer",InputType.TYPE_CLASS_TEXT);
        EditText pw=field(form,"Gateway password","From the gateway setup","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);pw.setSaveEnabled(false);
        form.addView(txt("Port 8554 • encrypted VPN transport • one recorder per gateway. Video requires working authorized RTSP streams from the recorder.",12,MUTED));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("JAPZ Own Server").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Connect",null).create();
        dialog.setOnDismissListener(v->pw.setText(""));dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!signedIn()||!masterOnly())return;
            String host=ip.getText().toString().trim(),un=user.getText().toString().trim(),pass=pw.getText().toString(),label=name.getText().toString().trim();int n;
            try{n=Integer.parseInt(channels.getText().toString().trim());if(n<1||n>64)throw new NumberFormatException();}catch(NumberFormatException ex){toast("Choose 1–64 channels.");return;}
            if(!japzGatewayIp(host)||!un.matches("[A-Za-z0-9_-]{1,32}")||!pass.matches("[A-Za-z0-9_-]{16,128}")){toast("Check gateway IP and credentials.");return;}
            String base="rtsp://"+host+":8554",auth="rtsp://"+Uri.encode(un)+":"+Uri.encode(pass)+"@"+host+":8554";
            String group=(label.isEmpty()?"JAPZ Gateway":label)+" ("+host+")";
            ArrayList<Device> rows=new ArrayList<>();
            for(int i=1;i<=n;i++){
                Device row=new Device("Channel "+i,auth+"/ch"+i+"/main");row.sub=auth+"/ch"+i+"/sub";row.group=group;row.recorder=base;rows.add(row);
            }
            dialog.dismiss();
            work("Connecting to private JAPZ gateway…",()->{
                try(java.net.Socket socket=new java.net.Socket()){socket.connect(new java.net.InetSocketAddress(host,8554),4000);return true;}catch(java.io.IOException e){return false;}
            },reachable->{
                if(!signedIn()||!masterOnly())return;
                if(reachable)saveDirectAndOpen(rows);
                else new AlertDialog.Builder(this).setTitle("Gateway not reachable").setMessage("Connect the phone to your authorized WireGuard VPN. Check that the JAPZ server is running and its VPN firewall permits TCP 8554. No video has been verified.").setPositiveButton("Try again",(a,b)->addJapzGateway()).setNegativeButton("Close",null).show();
            });
        });
    }
    private android.app.Dialog recorderWebDialog;
    private void closeRecorderWeb(){
        android.app.Dialog old=recorderWebDialog;recorderWebDialog=null;
        if(old!=null)old.dismiss();
    }
    private void webRecorderSetup(String initial){
        if(!signedIn()||!masterOnly())return;
        LinearLayout form=vertical();form.setPadding(dp(20),dp(12),dp(20),dp(12));
        form.addView(txt("Use the same NVR web address that works in Chrome. Sign in on the recorder page, then choose Live View. No additional cloud account is needed.",14,WHITE));gap(form,8);
        String preset=initial!=null&&Onvif.privateIp(initial)?"http://"+initial:"";
        EditText address=field(form,"NVR web address","https://192.168.1.100 or http://192.168.1.100:80",preset,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        form.addView(txt("HTTPS is preferred. Some recorder firmware requires a browser plugin or video decoder that Android WebView does not support.",12,MUTED));
        AlertDialog setup=new AlertDialog.Builder(this).setTitle("Hikvision Web Live View").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Open Live View",null).create();
        setup.show();setup.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!signedIn()||!masterOnly())return;
            String raw=address.getText().toString().trim();
            if(!raw.contains("://"))raw="https://"+raw;
            final java.net.URI target;
            try{
                java.net.URI u=new java.net.URI(raw);
                if(!("http".equals(u.getScheme())||"https".equals(u.getScheme()))||!Onvif.privateIp(u.getHost())||u.getUserInfo()!=null||u.getPort()==0||u.getPort()>65535||u.getRawQuery()!=null||u.getRawFragment()!=null)throw new IllegalArgumentException();
                target=u;
            }catch(Exception e){address.setError("Enter a private NVR HTTP/HTTPS address without a username or password.");return;}
            Runnable open=()->{if(!signedIn()||!masterOnly())return;setup.dismiss();openRecorderWeb(target);};
            if("http".equals(target.getScheme()))new AlertDialog.Builder(this).setTitle("Unencrypted local web connection").setMessage("HTTP does not protect your recorder login or video against interception on the local network. Prefer HTTPS with a trusted certificate. Continue only on your trusted NVR network.").setNegativeButton("Cancel",null).setPositiveButton("Continue on trusted LAN",(a,b)->open.run()).show();else open.run();
        });
    }
    private static int webPort(java.net.URI u){return u.getPort()!=-1?u.getPort():"https".equals(u.getScheme())?443:80;}
    private static boolean sameRecorderWeb(java.net.URI base,String raw){
        try{java.net.URI u=new java.net.URI(raw);return base.getScheme().equalsIgnoreCase(u.getScheme())&&base.getHost().equalsIgnoreCase(u.getHost())&&webPort(base)==webPort(u)&&u.getUserInfo()==null;}catch(Exception e){return false;}
    }
    private void openRecorderWeb(java.net.URI target){
        if(!signedIn()||!masterOnly()||!foreground)return;
        releasePlayers();
        final android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
        final android.webkit.WebView web;
        try{web=new android.webkit.WebView(this);}catch(Exception|LinkageError e){toast("Android WebView unavailable. Update Android System WebView.");schedulePreviews();return;}
        recorderWebDialog=dialog;
        LinearLayout panel=vertical();panel.setBackgroundColor(BG);panel.setPadding(dp(8),dp(8),dp(8),dp(8));
        LinearLayout header=horizontal();rowButton(header,"Back",dialog::dismiss);rowButton(header,"Reload",web::reload);
        rowButton(header,"Browser",()->{if(!signedIn()||!masterOnly())return;dialog.dismiss();try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(target.toASCIIString())));}catch(Exception e){toast("No browser available.");}});panel.addView(header);
        TextView status=txt("Loading recorder login • "+target.getHost(),13,GOLD);panel.addView(status);gap(panel,4);
        panel.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        android.webkit.WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setJavaScriptCanOpenWindowsAutomatically(false);settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(true);settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);
        settings.setSaveFormData(false);settings.setCacheMode(android.webkit.WebSettings.LOAD_NO_CACHE);
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new android.webkit.WebChromeClient(){
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request){request.deny();}
        });
        web.setWebViewClient(new android.webkit.WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(android.webkit.WebView v,android.webkit.WebResourceRequest req){
                boolean blocked=!sameRecorderWeb(target,req.getUrl().toString());
                if(blocked&&req.isForMainFrame())status.setText("External page blocked. Reopen using the exact recorder web address, or use Browser.");
                return blocked;
            }
            @Override public void onReceivedSslError(android.webkit.WebView v,android.webkit.SslErrorHandler h,android.net.http.SslError e){
                h.cancel();status.setText("HTTPS certificate not trusted. Install a trusted recorder certificate; no security bypass.");
            }
            @Override public void onPageFinished(android.webkit.WebView v,String url){
                if(sameRecorderWeb(target,url))status.setText("Recorder page loaded • sign in and select Live View (video not yet verified)");
            }
            @Override public void onReceivedError(android.webkit.WebView v,android.webkit.WebResourceRequest req,android.webkit.WebResourceError error){
                if(req.isForMainFrame())status.setText("Recorder page unavailable • check web port, network or try Browser.");
            }
        });
        web.setDownloadListener((url,agent,disposition,mime,length)->status.setText("Downloads and native browser plugins are not supported here."));
        dialog.setOnDismissListener(d->{
            boolean normal=recorderWebDialog==dialog;if(normal)recorderWebDialog=null;
            try{web.stopLoading();web.onPause();web.clearHistory();web.clearCache(false);panel.removeView(web);web.destroy();}catch(Exception ignored){}
            try{android.webkit.CookieManager.getInstance().removeSessionCookies(null);}catch(Exception ignored){}
            if(normal&&foreground&&signedIn())schedulePreviews();
        });
        dialog.setContentView(panel);dialog.show();if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);dialog.getWindow().setStatusBarColor(BG);}
        web.loadUrl(target.toASCIIString());
    }
    void directRecorder(String initial){directRecorder(initial,"",64);}
    void directRecorder(String initial,String model,int channels){directRecorder(initial,model,channels,8000,554,0);}
    void directRecorder(String initial,String model,int channels,int servicePort,int videoPort,int brandIndex){
        if(!masterOnly()||!signedIn())return;
        LinearLayout f=vertical();f.setPadding(dp(20),dp(8),dp(20),dp(10));
        Spinner brand=new Spinner(this);ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Hikvision / HiLook","Dahua / compatible CP Plus","Other recorder — custom RTSP"});brand.setAdapter(choices);brand.setSelection(brandIndex);f.addView(brand);
        EditText name=field(f,"Recorder name","Office NVR",model,InputType.TYPE_CLASS_TEXT);
        EditText ip=field(f,"Private NVR IP (LAN / VPN)","10.x.x.x",initial,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText service=field(f,"Device server / SDK port","8000",String.valueOf(servicePort),InputType.TYPE_CLASS_NUMBER);
        LinearLayout advanced=vertical();
        EditText port=field(advanced,"Video port (RTSP)","554",String.valueOf(videoPort),InputType.TYPE_CLASS_NUMBER);
        Button findPort=button("Find RTSP video port",()->{String host=ip.getText().toString().trim();if(!Onvif.privateIp(host)){toast("Enter the recorder private IP first.");return;}int preferred;try{preferred=Integer.parseInt(port.getText().toString());if(preferred<1||preferred>65535)throw new NumberFormatException();}catch(NumberFormatException ex){toast("Enter a valid video port.");return;}work("Checking RTSP protocol on the selected recorder…",()->Onvif.rtspPorts(host,preferred),ports->{if(ports.isEmpty()){new AlertDialog.Builder(this).setTitle("No confirmed RTSP service").setMessage("No standard RTSP response on the entered port, 554, 10554 or 8554. Check the recorder settings. Some recorders may still work with their exact stream URL.").setPositiveButton("OK",null).show();return;}String[] labels=new String[ports.size()];for(int i=0;i<ports.size();i++)labels[i]=String.valueOf(ports.get(i));new AlertDialog.Builder(this).setTitle("Select detected RTSP port").setItems(labels,(a,b)->port.setText(labels[b])).setNegativeButton("Close",null).show();});});advanced.addView(findPort,lp(-1,dp(48)));
        EditText customMain=field(advanced,"Custom main path (other brands)","/live/{channel}","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText customSub=field(advanced,"Custom sub path (optional)","/sub/{channel}","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText count=field(f,"Number of channels (1–64)","64",String.valueOf(Math.max(1,Math.min(64,channels))),InputType.TYPE_CLASS_NUMBER);
        LinearLayout presets=horizontal();for(int capacity:new int[]{4,8,16,32,64})rowButton(presets,String.valueOf(capacity),()->count.setText(String.valueOf(capacity)));f.addView(presets);
        f.addView(txt("Select the recorder capacity. All configured channels can be saved together; individual video availability is verified when opened.",12,MUTED));
        EditText user=field(f,"Device username","admin","admin",InputType.TYPE_CLASS_TEXT);
        EditText pw=field(f,"Device password","Password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox eye=new CheckBox(this);eye.setText("Show password");eye.setTextColor(WHITE);eye.setOnCheckedChangeListener((v,on)->{pw.setInputType(InputType.TYPE_CLASS_TEXT|(on?InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:InputType.TYPE_TEXT_VARIATION_PASSWORD));pw.setSelection(pw.length());});f.addView(eye);
        CheckBox more=new CheckBox(this);more.setText("Advanced video settings");more.setTextColor(GOLD);f.addView(more);f.addView(advanced);advanced.setVisibility(brandIndex==2||videoPort!=554?View.VISIBLE:View.GONE);more.setChecked(advanced.getVisibility()==View.VISIBLE);more.setOnCheckedChangeListener((v,on)->advanced.setVisibility(on?View.VISIBLE:View.GONE));
        brand.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){int last=brandIndex;public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){if(position!=last){service.setText(position==0?"8000":position==1?"37777":"554");last=position;}if(position==2)more.setChecked(true);}public void onNothingSelected(android.widget.AdapterView<?> parent){}});
        f.addView(txt("Enter your NVR device login, not your JAPZ account. Connect saves the configured channels and opens live cameras automatically. Ordinary LAN/VPN RTSP needs no developer account.",12,MUTED));
        ScrollView sc=new ScrollView(this);sc.addView(f);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Add by IP / Port").setView(sc).setNegativeButton("Cancel",null).setPositiveButton("Connect",null).create();d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String host=ip.getText().toString().trim(),un=user.getText().toString(),pass=pw.getText().toString(),label=name.getText().toString().trim();
            int p,n,sdk;
            try{p=Integer.parseInt(port.getText().toString());sdk=Integer.parseInt(service.getText().toString());n=Integer.parseInt(count.getText().toString());if(p<1||p>65535||sdk<1||sdk>65535||n<1||n>64)throw new NumberFormatException();}
            catch(NumberFormatException e){toast("Enter valid server/video ports and channel count.");return;}
            if(!Onvif.privateIp(host)||un.isEmpty()||un.contains(":")||pass.isEmpty()){toast("Enter the private NVR IP and device credentials.");return;}
            int selectedBrand=brand.getSelectedItemPosition();boolean hik=selectedBrand==0,custom=selectedBrand==2;String mainTemplate=customMain.getText().toString().trim(),subTemplate=customSub.getText().toString().trim();
            if(custom&&(!validChannelPath(mainTemplate)||(!subTemplate.isEmpty()&&!validChannelPath(subTemplate))||(n>1&&!(mainTemplate.contains("{channel}")||mainTemplate.contains("{id}"))))){toast("Enter a valid recorder RTSP path starting with /; use {channel} or {id} for multiple channels.");return;}
            String suffix=" ("+host+")";String group=(label.isEmpty()?(hik?"Hikvision":custom?"Recorder":"Dahua"):label);if(!group.endsWith(suffix))group+=suffix;
            ArrayList<Device> rows=new ArrayList<>();
            String base="rtsp://"+host+":"+p,auth=Uri.encode(un)+":"+Uri.encode(pass)+"@"+host+":"+p;
            for(int i=1;i<=n;i++){
                String main=custom?channelPath(mainTemplate,i,false):hik?"/Streaming/channels/"+(i*100+1):"/cam/realmonitor?channel="+i+"&subtype=0";
                String sub=custom?channelPath(subTemplate,i,true):hik?"/Streaming/channels/"+(i*100+2):"/cam/realmonitor?channel="+i+"&subtype=1";
                Device row=new Device("Channel "+i,"rtsp://"+auth+main);row.sub=sub.isEmpty()?"":base+sub;row.group=group;row.recorder="rtsp://"+host+":"+p;rows.add(row);
            }
            pw.setText("");d.dismiss();
            work("Testing device server and RTSP video ports…",()->new boolean[]{Onvif.portReachable(host,sdk),Onvif.portReachable(host,p)},reachable->{
                String status="Device server "+sdk+": "+(reachable[0]?"reachable":"not reachable")+"\nRTSP video "+p+": "+(reachable[1]?"reachable":"not reachable");
                if(reachable[1]){
                    saveDirectAndOpen(rows);
                }else{
                    new AlertDialog.Builder(this).setTitle("Video port not reachable").setMessage(status+"\n\n"+(reachable[0]?"The server port responds, but Android does not have the manufacturer SDK to play through that port. Check the actual RTSP port on the recorder.":"Check recorder address, firewall and LAN/VPN route.")).setPositiveButton("Edit connection",(x,y)->directRecorder(host,label,n,sdk,p,selectedBrand)).setNegativeButton("Close",null).show();
                }
            });
        });
    }
    boolean validChannelPath(String path){
        if(path==null||!path.startsWith("/")||path.startsWith("//")||path.length()>512||path.matches(".*[\\s#\\\\].*"))return false;
        String clean=path.replace("{channel}","1").replace("{id}","101");
        if(clean.contains("{")||clean.contains("}"))return false;
        try{Uri u=Uri.parse("rtsp://10.0.0.1:554"+clean);return validRtsp(u)&&"10.0.0.1".equals(u.getHost())&&u.getUserInfo()==null;}catch(Exception ex){return false;}
    }
    String channelPath(String path,int ch,boolean sub){return path.replace("{channel}",String.valueOf(ch)).replace("{id}",String.valueOf(ch*100+(sub?2:1)));}
    void chooseDirectPreview(ArrayList<Device> rows){
        if(!masterOnly()||!signedIn())return;
        String[] names=new String[rows.size()];for(int i=0;i<rows.size();i++)names[i]=rows.get(i).name;
        new AlertDialog.Builder(this).setTitle("Preview configured channels").setItems(names,(a,b)->directPreview(rows,b)).setNegativeButton("Close",null).show();
    }
    void directPreview(ArrayList<Device> rows,int index){directPreview(rows,index,!rows.get(index).sub.isEmpty());}
    void directPreview(ArrayList<Device> rows,int index,boolean substream){
        if(!masterOnly()||!signedIn())return;
        Device chosen=rows.get(index);
        LinearLayout f=vertical();f.setPadding(dp(16),dp(8),dp(16),dp(12));
        TextView state=txt("Connecting to "+(substream?"substream (H.264 recommended)":"main stream")+"…",13,GOLD);f.addView(state);
        f.addView(button(substream?"Try main stream":"Try substream",()->{}));
        Button switchStream=(Button)f.getChildAt(f.getChildCount()-1);if(chosen.sub.isEmpty())switchStream.setVisibility(View.GONE);
        PlayerView view=new PlayerView(this);view.setUseController(false);f.addView(view,lp(-1,dp(210)));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(chosen.name+" — live preview").setView(f).setNegativeButton("Close",null).setNeutralButton("Another channel",(a,b)->chooseDirectPreview(rows)).setPositiveButton("Import channels",(a,b)->importDirect(rows,index)).create();
        ExoPlayer player=new ExoPlayer.Builder(this).build();players.add(player);view.setPlayer(player);
        switchStream.setOnClickListener(v->{dialog.dismiss();directPreview(rows,index,!substream);});
        Runnable timeout=()->{if(dialog.isShowing()&&players.contains(player)&&!dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled()){state.setText("No video received after 15 seconds. Try the other stream or another active channel; check NVR permissions and H.264 settings.");}};
        dialog.setOnDismissListener(d->{handler.removeCallbacks(timeout);view.setPlayer(null);if(players.remove(player))player.release();});
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);handler.postDelayed(timeout,15000);
        player.addListener(new Player.Listener(){
            public void onRenderedFirstFrame(){if(dialog.isShowing()&&signedIn()&&players.contains(player)){handler.removeCallbacks(timeout);chosen.verifiedStream=substream&&!substreamFor(chosen).equals(chosen.url)?"sub":"main";state.setText((chosen.verifiedStream.equals("sub")?"Substream":"Main stream")+" frames received — confirm the picture before importing");dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);}}
            public void onPlayerError(PlaybackException e){if(dialog.isShowing()){handler.removeCallbacks(timeout);state.setText(rtspDiagnostic(e));dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);}}
        });
        try{player.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(substream?substreamFor(chosen):chosen.url)));player.prepare();player.play();}
        catch(Exception e){state.setText("Unable to start preview.");}
    }
    // Normal Connect flow: save configured channels once, preserve existing camera IDs,
    // then open the recorder's live list. Never mark the port test as proof of video.
    private void saveDirectAndOpen(ArrayList<Device> rows){
        if(!masterOnly()||!signedIn()||rows.isEmpty())return;
        ArrayList<Device> original=new ArrayList<>(devices);int added=0;Device first=null;
        for(Device row:rows){
            Device match=null;
            for(Device old:devices)if(old.url.equals(row.url)){match=old;break;}
            if(match==null){devices.add(row);match=row;added++;}
            if(first==null&&canView(match))first=match;
        }
        if(added>0&&!save()){devices.clear();devices.addAll(original);return;}
        if(first==null){showHome();toast("No authorized saved channels.");return;}
        String key=recorderKey(first);selected=devices.indexOf(first);lowBandwidth=true;full=false;replayUrl=null;
        if(key.isEmpty()){openSavedLive(first);return;}
        localProfile().edit().putBoolean("camera_previews_v1",true).putBoolean("recorder_favorites_only",false).apply();
        showRecorder(key);toast(added+" new channels saved • opening live video");
    }
    void importDirect(ArrayList<Device> rows,int verified){
        if(!masterOnly()||!signedIn()||rows.isEmpty()||verified>=rows.size()||verified< -1)return;
        String[] names=new String[rows.size()];boolean[] checked=new boolean[rows.size()];java.util.Arrays.fill(checked,true);
        for(int i=0;i<rows.size();i++)names[i]=rows.get(i).name+(i==verified?" — preview frames received":" — not checked");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Add "+rows.size()+" NVR channels").setMultiChoiceItems(names,checked,(a,b,on)->checked[b]=on).setNegativeButton("Cancel",null).setNeutralButton("Clear all",null).setPositiveButton("Add & watch",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            boolean select=false;for(boolean on:checked)if(!on){select=true;break;}
            java.util.Arrays.fill(checked,select);
            for(int k=0;k<checked.length;k++)dialog.getListView().setItemChecked(k,select);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setText(select?"Clear all":"Select all");
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!masterOnly()||!signedIn())return;
            int selectedCount=0;for(boolean on:checked)if(on)selectedCount++;
            if(selectedCount==0){toast("Select at least one channel.");return;}
            ArrayList<Device> original=new ArrayList<>(devices);int added=0;
            for(int k=0;k<checked.length;k++)if(checked[k]){
                Device row=rows.get(k);boolean exists=false;
                for(Device old:devices)if(old.url.equals(row.url)){exists=true;break;}
                if(!exists){devices.add(row);added++;}
            }
            if(added>0&&!save()){devices.clear();devices.addAll(original);return;}
            dialog.dismiss();
            if(verified>=0&&checked[verified])state(rows.get(verified),"Preview frames received — picture not verified");
            int first=verified>=0&&checked[verified]?verified:0;while(first<checked.length&&!checked[first])first++;
            if(first<rows.size())openSavedLive(rows.get(first));else showHome();
            toast(added+" new channels saved; "+(selectedCount-added)+" already saved. Other channels need live verification.");
        });
    }
    void checkNvrIp(){
        if(!masterOnly())return;
        LinearLayout f=vertical();f.setPadding(dp(20),dp(10),dp(20),dp(10));
        EditText ip=field(f,"NVR / camera IPv4 address","10.x.x.x or 192.168.x.x","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        f.addView(txt("Use the actual device IP on your authorized LAN or VPN. A reachable port does not prove device identity or video access.",12,MUTED));
        new AlertDialog.Builder(this).setTitle("Check NVR IP").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Check",(a,b)->{
            String host=ip.getText().toString().trim();if(!Onvif.privateIp(host)){toast("Enter a valid private IPv4 address.");return;}
            work("Checking reachable device services…",()->Onvif.reachablePorts(host),ports->{
                String status=ports.isEmpty()?"No tested ports reachable. Check routing, firewall and the actual NVR IP.":"Reachable services: "+ports+". Device type not verified.";
                new AlertDialog.Builder(this).setTitle(host).setMessage(status).setNegativeButton("Close",null).setNeutralButton("Direct NVR",(x,y)->directRecorder(host)).setPositiveButton("Connect ONVIF",(x,y)->onvifLogin((ports.contains(443)&&!ports.contains(80)?"https://":"http://")+host+"/onvif/device_service")).show();
            });
        }).show();
    }
    ArrayList<Onvif.LocalDevice> scanLocalRecorders() throws Exception {
            android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            android.net.wifi.WifiManager.MulticastLock lock=wifi==null?null:wifi.createMulticastLock("JAPZ-device-discovery");
            android.net.ConnectivityManager cm=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            android.net.Network selectedNetwork=null;
            if(cm!=null)for(android.net.Network n:cm.getAllNetworks()){
                android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(n);
                if(caps!=null&&caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)){selectedNetwork=n;break;}
            }
            if(selectedNetwork==null)throw new java.io.IOException("Connect to the authorized recorder Wi-Fi first. For routed VPN use Check NVR IP.");
            android.net.LinkProperties props=cm.getLinkProperties(selectedNetwork);String iface=props==null?null:props.getInterfaceName();
            java.util.Map<String,Onvif.LocalDevice> found=new java.util.LinkedHashMap<>();
            try{
                if(lock!=null)lock.acquire();
                try{for(String url:Onvif.discover(selectedNetwork)){String host=Uri.parse(url).getHost();if(Onvif.privateIp(host))found.put(host,new Onvif.LocalDevice(host,"ONVIF device","Discovered",url,1,false));}}catch(Exception ignored){}
                try{for(Onvif.LocalDevice row:Onvif.discoverSadp(selectedNetwork,iface)){Onvif.LocalDevice old=found.get(row.ip);found.put(row.ip,old==null?row:new Onvif.LocalDevice(row.ip,row.model,row.status,old.endpoint,row.count,true,row.serverPort,row.serial));}}catch(Exception ignored){}
                return new ArrayList<>(found.values());
            }finally{if(lock!=null&&lock.isHeld())lock.release();}
    }
    void discoverOnvif(){
        if(!masterOnly())return;
        work("Discovering online NVRs and cameras (ONVIF + SADP)…",this::scanLocalRecorders,results->{
            if(results.isEmpty()){new AlertDialog.Builder(this).setTitle("No online devices found").setMessage("Check Wi-Fi isolation and enable SADP or ONVIF on the NVR. Discovery may not cross subnets; use Check NVR IP for a routed network.").setPositiveButton("Check NVR IP",(a,b)->checkNvrIp()).setNeutralButton("Scan again",(a,b)->discoverOnvif()).setNegativeButton("Close",null).show();return;}
            LinearLayout list=vertical();list.setPadding(dp(12),dp(8),dp(12),dp(8));ScrollView scroll=new ScrollView(this);scroll.addView(list);
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Online Device ("+results.size()+")").setView(scroll).setNeutralButton("Scan again",(a,b)->discoverOnvif()).setPositiveButton("Check NVR IP",(a,b)->checkNvrIp()).setNegativeButton("Close",null).create();
            for(Onvif.LocalDevice row:results){
                LinearLayout line=horizontal();line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(dp(12),dp(14),dp(12),dp(14));line.setBackground(bg(PANEL,0));
                TextView icon=txt("▣",24,GOLD);line.addView(icon,lp(dp(42),-2));
                LinearLayout details=vertical();details.addView(txt(row.ip,18,WHITE));details.addView(txt("Device Type: "+row.model,12,MUTED));line.addView(details,new LinearLayout.LayoutParams(0,-2,1));
                line.addView(txt(row.status,12,"Active".equals(row.status)?0xff55d68b:GOLD));list.addView(line);gap(list,6);
                line.setOnClickListener(v->{dialog.dismiss();onlineDeviceDetails(row);});
            }
            dialog.show();
        });
    }
    void onlineDeviceDetails(Onvif.LocalDevice row){
        if(!masterOnly()||!signedIn())return;
        String info=row.model+"\n"+row.ip+"\nStatus: "+row.status+"\n\nLocal discovery does not verify Hik-Connect account ownership. Existing cloud bindings are not modified.";
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Device details").setMessage(info).setPositiveButton(row.sadp?"Connect directly":"Connect ONVIF",(a,v)->{if(row.sadp)directRecorder(row.ip,row.model,row.count,row.serverPort,554,0);else onvifLogin(row.endpoint);}).setNegativeButton("Close",null);
        if(row.sadp)b.setNeutralButton("Cloud sharing help",(a,v)->new AlertDialog.Builder(this).setTitle("Hik-Connect cloud sharing").setMessage("If the NVR belongs to an existing Hik-Connect account, ask its owner to share access in the official Hik-Connect app. JAPZ cannot query or change cloud bindings without an approved integration. Direct LAN/VPN access requires the authorized device login.").setPositiveButton("Official sharing help",(x,y)->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.hik-connect.com/views/terms/helpAndroid/Hik%20Sharing%20Device%20to%20Others.html")))).setNegativeButton("Close",null).show());
        b.show();
    }
    void onvifLogin(String address){if(!masterOnly())return;LinearLayout form=vertical();form.setPadding(dp(20),dp(10),dp(20),dp(10));EditText url=field(form,"ONVIF device service URL","http://IP/onvif/device_service",address,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);EditText user=field(form,"ONVIF username","admin","",InputType.TYPE_CLASS_TEXT);EditText pass=field(form,"ONVIF password","Device password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);CheckBox reveal=new CheckBox(this);reveal.setText("Show password");reveal.setTextColor(WHITE);reveal.setOnCheckedChangeListener((v,on)->{pass.setInputType(InputType.TYPE_CLASS_TEXT|(on?InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:InputType.TYPE_TEXT_VARIATION_PASSWORD));pass.setSelection(pass.length());});form.addView(reveal);form.addView(txt("Use an authorized device account. HTTPS or trusted LAN/VPN recommended. Enable ONVIF on the recorder first.",12,MUTED));ScrollView scroll=new ScrollView(this);scroll.addView(form);new AlertDialog.Builder(this).setTitle("Connect camera / NVR").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Connect",(a,b)->{String u=url.getText().toString().trim(),n=user.getText().toString(),pw=pass.getText().toString();work("Connecting to ONVIF services…",()->{Onvif c=new Onvif(u,n,pw);c.connect();return c;},this::onvifMenu);}).show();}
    void onvifMenu(Onvif c){if(!masterOnly())return;new AlertDialog.Builder(this).setTitle("ONVIF device • "+c.endpoint.getHost()).setItems(new String[]{"Preview live channels & add","Browse recordings (experimental)"},(a,b)->{if(b==0)work("Reading available profiles…",c::profiles,entries->previewProfiles(c,entries));else work("Reading recorder recordings…",c::recordings,entries->chooseRecording(c,entries));}).setNegativeButton("Close",null).show();}
    void previewProfiles(Onvif c,java.util.List<Onvif.Entry> entries){
        if(!masterOnly()||!signedIn())return;
        if(entries.isEmpty()){toast("No Media1 profiles returned.");return;}
        String[] names=new String[entries.size()];for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name;
        new AlertDialog.Builder(this).setTitle("Select a channel to preview").setItems(names,(a,b)->work("Requesting live stream…",()->c.stream(entries.get(b)),url->showImportPreview(c,entries,url,names[b]))).setNegativeButton("Cancel",null).show();
    }
    void showImportPreview(Onvif c,java.util.List<Onvif.Entry> entries,String url,String name){
        if(!masterOnly()||!signedIn())return;
        LinearLayout f=vertical();f.setPadding(dp(16),dp(8),dp(16),dp(12));TextView state=txt("Connecting to live stream…",13,GOLD);f.addView(state);
        PlayerView view=new PlayerView(this);view.setUseController(false);f.addView(view,lp(-1,dp(210)));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Live preview • "+name).setView(f).setNegativeButton("Close",null).setNeutralButton("Another channel",(a,b)->previewProfiles(c,entries)).setPositiveButton("Select channels",(a,b)->chooseProfiles(c,entries)).create();
        ExoPlayer player=new ExoPlayer.Builder(this).build();players.add(player);view.setPlayer(player);
        dialog.setOnDismissListener(d->{view.setPlayer(null);if(players.remove(player))player.release();});
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        player.addListener(new Player.Listener(){
            public void onRenderedFirstFrame(){if(dialog.isShowing()&&signedIn()){state.setText("Live video verified");dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);}}
            public void onPlayerError(PlaybackException e){state.setText("Preview failed. Check credentials, RTSP access and stream codec.");dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);}
        });
        try{player.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(url)));player.prepare();player.play();}
        catch(Exception e){state.setText("Unsupported stream address");}
    }
    void chooseProfiles(Onvif c,java.util.List<Onvif.Entry> entries){if(!masterOnly())return;if(entries.isEmpty()){toast("No Media1 profiles returned.");return;}String[] names=new String[entries.size()];boolean[] checked=new boolean[entries.size()];if(entries.size()<=64)java.util.Arrays.fill(checked,true);for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name+"  ("+entries.get(i).token+")";new AlertDialog.Builder(this).setTitle("Select channels / stream profiles").setMultiChoiceItems(names,checked,(a,b,value)->checked[b]=value).setNegativeButton("Cancel",null).setPositiveButton("Import",(a,b)->{java.util.ArrayList<Onvif.Entry> chosen=new java.util.ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(entries.get(i));if(chosen.isEmpty()){toast("Select at least one profile.");return;}if(chosen.size()>64){toast("Import up to 64 stream profiles at a time.");return;}work("Retrieving selected stream addresses…",()->{java.util.ArrayList<Device> found=new java.util.ArrayList<>();for(Onvif.Entry e:chosen){try{Device d=new Device(e.name,c.stream(e));d.onvif=c.endpoint.toString();d.profile=e.token;d.group="Recorder "+c.endpoint.getHost();found.add(d);}catch(Exception ignored){}}return found;},found->{int before=devices.size();java.util.ArrayList<Device> original=new java.util.ArrayList<>(devices);for(Device d:found){boolean exists=false;for(int k=0;k<devices.size();k++){Device old=devices.get(k);if(old.url.equals(d.url)){exists=true;d.name=old.name;d.sub=old.sub;d.group=old.group;d.favorite=old.favorite;d.id=old.id;d.verifiedStream=old.verifiedStream;devices.set(k,d);break;}}if(!exists)devices.add(d);}int added=devices.size()-before;if(!save()){devices.clear();devices.addAll(original);return;}if(found.isEmpty())showHome();else openSavedLive(found.get(0));toast(added+" channels added; "+(chosen.size()-found.size())+" failed; "+(found.size()-added)+" already saved.");});}).show();}
    void chooseRecording(Onvif c,java.util.List<Onvif.Entry> entries){if(!masterOnly())return;if(entries.isEmpty()){toast("No recordings returned by this recorder.");return;}String[] names=new String[entries.size()];for(int i=0;i<entries.size();i++)names[i]=entries.get(i).name+" ("+entries.get(i).token+")";new AlertDialog.Builder(this).setTitle("Recorder recordings").setItems(names,(a,b)->{Onvif.Entry e=entries.get(b);work("Requesting replay stream…",()->c.replay(e),url->{replayName=e.name;replayUrl=url;showReplay();});}).setNegativeButton("Close",null).show();}
    void manualReplay(){if(!masterOnly())return;LinearLayout f=vertical();f.setPadding(dp(20),dp(10),dp(20),dp(10));EditText u=field(f,"Recorder playback RTSP URL","rtsp://IP:554/recording","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);f.addView(txt("Enter a playback URL supplied by your recorder. It is not saved.",12,MUTED));new AlertDialog.Builder(this).setTitle("Open recorded stream").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Play",(a,b)->{String raw=u.getText().toString().trim();Uri parsed=Uri.parse(raw);if(!"rtsp".equalsIgnoreCase(parsed.getScheme())||parsed.getHost()==null){toast("Valid RTSP playback URL required.");return;}replayName="Recorder playback";replayUrl=raw;showReplay();}).show();}
    void showReplay(){if(!masterOnly())return;live=false;full=false;reset();heading("RECORDING PLAYBACK","Experimental • Compatible RTSP replay");root.addView(button("Back to devices",this::showHome));root.addView(bold(replayName,16,GOLD));TextView status=txt("Connecting…",13,MUTED);root.addView(status);PlayerView pv=new PlayerView(this);pv.setUseController(true);root.addView(pv,new LinearLayout.LayoutParams(-1,0,1));ExoPlayer p=new ExoPlayer.Builder(this).build();players.add(p);pv.setPlayer(p);p.addListener(new Player.Listener(){public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY)status.setText("Recording stream ready");else if(state==Player.STATE_ENDED)status.setText("Playback ended");}public void onPlayerError(PlaybackException e){status.setText("Replay not supported by this player/recorder. Try the vendor playback URL.");}});try{p.setMediaSource(new RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(replayUrl)));p.prepare();p.play();}catch(Exception e){status.setText("Invalid replay stream");}root.addView(txt("ONVIF clock-range playback and date/time search are not supported in this version. Some recorders require those extensions.",12,MUTED));}

    boolean validRtsp(Uri u){return "rtsp".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&!u.getHost().isEmpty()&&u.getFragment()==null&&u.getPort()!=0&&u.getPort()<=65535&&!u.toString().matches(".*\\s.*");}
    void gridPicker(){if(!signedIn())return;String[] labels={"1 camera","4 cameras (compatibility)","9 cameras (standard, experimental)","16 cameras (standard, experimental)"};int[] sizes={1,4,9,16};new AlertDialog.Builder(this).setTitle("Live grid layout").setItems(labels,(a,b)->{count=sizes[b];if(count>=9)lowBandwidth=true;showLive();}).setNegativeButton("Cancel",null).show();}
    String substreamFor(Device d){
        if(d.sub.isEmpty())return d.url;
        Uri main=Uri.parse(d.url),sub=Uri.parse(d.sub);
        if(!validRtsp(sub)||sub.getUserInfo()!=null||!main.getHost().equalsIgnoreCase(sub.getHost()))return d.url;
        String auth=main.getEncodedUserInfo();return auth==null?sub.toString():sub.buildUpon().encodedAuthority(auth+"@"+sub.getEncodedAuthority()).build().toString();
    }
    String streamFor(Device d){return lowBandwidth?substreamFor(d):d.url;}
    private String preferredLiveStream(Device d){if(count==1){if("main".equals(d.verifiedStream))return d.url;if("sub".equals(d.verifiedStream))return substreamFor(d);}return streamFor(d);}
    private boolean authRejected(PlaybackException error){StringBuilder detail=new StringBuilder();Throwable t=error;for(int i=0;t!=null&&i<8;i++,t=t.getCause())detail.append(" ").append(t.getMessage());String m=detail.toString().toLowerCase(Locale.ROOT);return m.contains("401")||m.contains("403")||m.contains("unauthorized")||m.contains("authentication")||m.contains("forbidden");}
    String rtspDiagnostic(PlaybackException error){
        StringBuilder detail=new StringBuilder();Throwable cause=error;
        for(int i=0;cause!=null&&i<6;i++,cause=cause.getCause()){detail.append(" ").append(cause.getMessage());}
        String m=detail.toString().toLowerCase(Locale.ROOT);
        if(m.contains("401")||m.contains("403")||m.contains("unauthorized")||m.contains("authentication"))return "Recorder rejected authentication or permissions. Check NVR device username/password and live-view permission. Avoid repeated incorrect attempts.";
        if(m.contains("404")||m.contains("not found"))return "Stream not found. Try another active channel or the other stream.";
        if(m.contains("h265")||m.contains("hevc")||m.contains("unsupported")||m.contains("decoder")||m.contains("format"))return "Unsupported video format. Try a channel configured for H.264 or H.264 substream.";
        if(m.contains("timeout")||m.contains("timed out")||m.contains("unreachable")||m.contains("refused"))return "Network/RTSP connection failed. Check service port, firewall and LAN/VPN route.";
        return "Video could not start ("+error.getErrorCodeName()+"). Try another active channel or H.264 stream; check recorder credentials.";
    }
    static final int QR_IMAGE=73;
    void scanQr(){startQrCamera();}
    void startQrCamera(){
        if(!masterOnly()||!signedIn())return;
        try{new com.google.zxing.integration.android.IntentIntegrator(this).setCaptureActivity(QrCaptureActivity.class).setDesiredBarcodeFormats(com.google.zxing.integration.android.IntentIntegrator.QR_CODE).setPrompt("Scan the QR code on your device").setBeepEnabled(false).setOrientationLocked(false).initiateScan();}
        catch(Exception e){toast("Camera scanner unavailable. Choose a QR image instead.");}
    }
    void pickQrImage(){
        if(!masterOnly()||!signedIn())return;
        try{Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(pick,QR_IMAGE);}catch(Exception e){toast("Image picker unavailable.");}
    }
    String decodeQrImage(Uri uri)throws Exception{
        android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        try(java.io.InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new Exception();android.graphics.BitmapFactory.decodeStream(in,null,bounds);}
        if(bounds.outWidth<=0||bounds.outHeight<=0)throw new Exception("Invalid image");
        android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();opt.inSampleSize=1;
        while(Math.max(bounds.outWidth,bounds.outHeight)/opt.inSampleSize>1800)opt.inSampleSize*=2;
        Bitmap bitmap;try(java.io.InputStream in=getContentResolver().openInputStream(uri)){bitmap=android.graphics.BitmapFactory.decodeStream(in,null,opt);}
        if(bitmap==null)throw new Exception("Invalid image");
        try{int w=bitmap.getWidth(),h=bitmap.getHeight();int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);com.google.zxing.LuminanceSource lum=new com.google.zxing.RGBLuminanceSource(w,h,pixels);java.util.Map<com.google.zxing.DecodeHintType,Object> hints=new java.util.EnumMap<>(com.google.zxing.DecodeHintType.class);hints.put(com.google.zxing.DecodeHintType.TRY_HARDER,Boolean.TRUE);hints.put(com.google.zxing.DecodeHintType.POSSIBLE_FORMATS,java.util.Collections.singletonList(com.google.zxing.BarcodeFormat.QR_CODE));for(com.google.zxing.LuminanceSource l:new com.google.zxing.LuminanceSource[]{lum,lum.invert()}){try{return new com.google.zxing.MultiFormatReader().decode(new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(l)),hints).getText();}catch(com.google.zxing.NotFoundException ignored){}}throw new Exception("No QR found. Use a clearer, closer image.");}finally{bitmap.recycle();}
    }
    void handleQr(String raw){
        if(!masterOnly()||!signedIn())return;
        if(raw==null||raw.trim().isEmpty()){toast("No QR code was read.");return;}
        // Scanning is identification only. No network or authentication before Add.
        QrDevice device=QrDevice.parse(raw);
        String address="",kind="";
        if(raw.length()<=4096)try{
            Uri u=Uri.parse(raw.trim());
            if(validRtsp(u)){
                if(u.getUserInfo()!=null){
                    String authority=u.getEncodedAuthority();
                    u=u.buildUpon().encodedAuthority(authority.substring(authority.lastIndexOf('@')+1)).build();
                }
                address=u.toString();kind="RTSP";
            }else if(("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme()))&&u.getHost()!=null&&u.getUserInfo()==null&&u.getFragment()==null&&u.getPath()!=null&&u.getPath().toLowerCase(Locale.ROOT).contains("/onvif/")){
                address=u.toString();kind="ONVIF";
            }
        }catch(RuntimeException ignored){}
        showQrAdd(device,address,kind);
    }
    void manualSerial(){
        if(!masterOnly()||!signedIn())return;
        LinearLayout f=vertical();f.setPadding(dp(18),dp(8),dp(18),dp(10));
        EditText sn=field(f,"Device serial number","9-character serial from device label","",InputType.TYPE_CLASS_TEXT);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Enter device serial number").setView(f).setNegativeButton("Close",null).setPositiveButton("Continue",null).create();d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{QrDevice q=QrDevice.parse(sn.getText().toString());if(q.serial.isEmpty()){toast("Enter the short serial number printed on the device label.");return;}d.dismiss();showPairingPreview(q);});
    }
    void showPairingPreview(QrDevice q){showQrAdd(q,"","");}
    void showQrAdd(QrDevice q,String address,String kind){
        if(!masterOnly()||!signedIn())return;
        // Full-screen native layout, no connection worker and no raw QR or secret displayed.
        android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel=vertical();panel.setBackgroundColor(BG);panel.setPadding(dp(16),dp(12),dp(16),dp(16));
        LinearLayout header=horizontal();header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=button("‹",dialog::dismiss);back.setContentDescription("Back");header.addView(back,lp(dp(44),dp(44)));
        TextView title=bold("Add Device",23,WHITE);title.setGravity(Gravity.CENTER);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));header.addView(brandIcon(44));panel.addView(header);gap(panel,18);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout body=vertical();scroll.addView(body);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout card=vertical();card.setGravity(Gravity.CENTER);card.setBackground(premium(false));card.setPadding(dp(12),dp(18),dp(12),dp(18));
        card.addView(brandIcon(112));gap(card,8);
        TextView manufacturer=bold(q.model.toUpperCase(Locale.ROOT).startsWith("DS-")||q.model.toUpperCase(Locale.ROOT).startsWith("IDS-")?"HIKVISION":"JAPZ VISION PRO",18,GOLD);manufacturer.setGravity(Gravity.CENTER);card.addView(manufacturer);
        body.addView(card,lp(-1,dp(210)));gap(body,20);
        TextView name=bold(q.model.isEmpty()?(kind.isEmpty()?"Scanned device":kind+" device"):q.model,21,WHITE);name.setGravity(Gravity.CENTER);body.addView(name);gap(body,6);
        TextView serial=txt(q.serial.isEmpty()?(kind.isEmpty()?"Device details not identified":"Connection address detected"):"Serial: "+q.serial,14,MUTED);serial.setGravity(Gravity.CENTER);body.addView(serial);gap(body,14);
        TextView read=bold("✓  QR read successfully",16,0xff72d99b);read.setGravity(Gravity.CENTER);body.addView(read);gap(body,8);
        TextView message=txt("Tap Add to choose or confirm your connection. The device is not connected yet.",13,MUTED);message.setGravity(Gravity.CENTER);body.addView(message);
        gap(body,12);
        Button add=button("Add",()->{dialog.dismiss();if(!masterOnly()||!signedIn())return;
            if("RTSP".equals(kind)){editDevice(-1,address);return;}
            if("ONVIF".equals(kind)){onvifLogin(address);return;}
            qrAddMethod(q);
        });
        add.setTextSize(19);add.setTextColor(0xff101010);add.setBackground(premium(true));panel.addView(add,lp(-1,dp(54)));
        dialog.setContentView(panel);dialog.show();if(dialog.getWindow()!=null){dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setStatusBarColor(BG);dialog.getWindow().setNavigationBarColor(BG);dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
    }
    void qrAddMethod(QrDevice q){
        if(!masterOnly()||!signedIn())return;
        LinearLayout content=vertical();content.setPadding(dp(16),dp(16),dp(16),dp(12));content.setBackground(premium(false));
        android.app.Dialog d=connectionPanel(content,true);
        content.addView(bold("Connect device",22,WHITE));gap(content,6);
        content.addView(txt("Select a connection method for your scanned device.",13,MUTED));gap(content,14);
        if(!q.serial.isEmpty())addTile(content,d,"◎","Find on Wi-Fi","Match the scanned serial to a local recorder",()->findScannedRecorder(q));
        else addTile(content,d,"#","Enter serial number","Complete the device identification",this::manualSerial);
        addTile(content,d,"＋","IP address / port","Use the recorder IP and device login",()->directRecorder("",q.model,64));
        addTile(content,d,"☁","Cloud connection","Use authorized manufacturer cloud integration",()->cloudProviders(q.serial));
        addTile(content,d,"▣","Online devices","Select a device from local discovery",this::discoverOnvif);
        Button back=button("Back",()->{d.dismiss();showPairingPreview(q);});content.addView(back,lp(-1,dp(46)));d.show();
    }
    void findScannedRecorder(QrDevice q){
        if(!masterOnly()||!signedIn())return;
        work("Searching Wi-Fi for the scanned serial number…",()->{
            ArrayList<Onvif.LocalDevice> matches=new ArrayList<>();
            try{
                android.net.ConnectivityManager cm=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
                boolean wifi=false;if(cm!=null)for(android.net.Network n:cm.getAllNetworks()){android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(n);if(caps!=null&&caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)){wifi=true;break;}}
                if(!wifi)return null;
                for(Onvif.LocalDevice row:scanLocalRecorders())if(q.matches(row.serial))matches.add(row);
                return matches;
            }catch(Exception ex){return null;}
        },matches->{
            if(!masterOnly()||!signedIn())return;
            if(matches==null){qrConnectionError(q,"Local discovery could not complete. Connect to the recorder Wi-Fi, check app network permissions or enter the device IP. Cloud pairing needs the manufacturer integration.");return;}
            if(matches.size()==1){Onvif.LocalDevice row=matches.get(0);new AlertDialog.Builder(this).setTitle("Matching local device found").setMessage(row.model+"\n"+row.ip+"\nEnter the authorized NVR device login to add video.").setPositiveButton("Continue",(a,b)->directRecorder(row.ip,row.model,row.count,row.serverPort,554,0)).setNegativeButton("Close",null).show();}
            else qrConnectionError(q,matches.isEmpty()?"QR read successfully, but no matching recorder was discovered on this Wi-Fi. Use its IP address or an authorized cloud connection.":"More than one recorder matched the serial. Select the correct device from Online Devices.");
        });
    }

    void ptzDialog(Device d){if(!canView(d)||!allowed("ptz")){toast("PTZ permission required.");return;}if(d.onvif.isEmpty()||d.profile.isEmpty()){toast("Import this camera via ONVIF to enable PTZ controls.");return;}Uri uri=Uri.parse(d.url);String info=uri.getUserInfo();String[] creds=info==null?new String[]{"",""}:info.split(":",2);work("Connecting to PTZ service…",()->{Onvif c=new Onvif(d.onvif,creds[0],creds.length>1?creds[1]:"");c.connect();c.service(Onvif.PTZ);return c;},c->{LinearLayout panel=vertical();panel.setPadding(dp(16),dp(8),dp(16),dp(8));panel.addView(txt("Short movement steps • supported ONVIF PTZ profiles only",13,MUTED));java.util.concurrent.ExecutorService queue=java.util.concurrent.Executors.newSingleThreadExecutor();java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean(false);class Move {void run(float x,float y,float z){if(!busy.compareAndSet(false,true)){toast("Wait for the current movement.");return;}queue.execute(()->{try{c.nudge(d.profile,x,y,z);runOnUiThread(()->toast("PTZ command accepted"));}catch(Exception e){runOnUiThread(()->toast("PTZ command rejected or unsupported."));}finally{busy.set(false);}});}}Move move=new Move();LinearLayout top=horizontal();rowButton(top,"↑",()->move.run(0,.15f,0));panel.addView(top);LinearLayout mid=horizontal();rowButton(mid,"←",()->move.run(-.15f,0,0));rowButton(mid,"↓",()->move.run(0,-.15f,0));rowButton(mid,"→",()->move.run(.15f,0,0));panel.addView(mid);LinearLayout zoom=horizontal();rowButton(zoom,"Zoom −",()->move.run(0,0,-.1f));rowButton(zoom,"Zoom +",()->move.run(0,0,.1f));panel.addView(zoom);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("PTZ • "+d.name).setView(panel).setPositiveButton("Close",null).create();dialog.setOnDismissListener(a->queue.shutdown());dialog.show();});}
    void releasePlayers(){closeRecorderWeb();closeCloud();closeInlineLive();stopPreviewPlayback();closeGridStreams();ArrayList<ExoPlayer> old=new ArrayList<>(players);players.clear();closeCompatibility();for(ExoPlayer p:old)p.release();}
    @Override protected void onStop(){super.onStop();foreground=false;handler.removeCallbacks(centralPoll);backgroundAt=android.os.SystemClock.elapsedRealtime();releasePlayers();}
    @Override protected void onPostResume(){super.onPostResume();if(!isFinishing()&&signedIn())UpdateChecker.resume(this);}
    @Override protected void onPause(){UpdateChecker.pause(this);super.onPause();}
    @Override protected void onStart(){super.onStart();if(onlineMode&&central==null)return;foreground=true;int timeout=localProfile().getInt("timeout",5);if(signedIn()&&backgroundAt>0&&!externalResultPending&&(BiometricAccess.enabled(this)||(timeout>0&&android.os.SystemClock.elapsedRealtime()-backgroundAt>=timeout*60000L))){lockWorkspace();return;}backgroundAt=0;if(onlineMode)verifyCentral(true);else if(replayUrl!=null&&players.isEmpty())showReplay();else if(live&&players.isEmpty()&&inlineLive==null&&gridStreams.isEmpty())showLive();else schedulePreviews();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(replayUrl!=null)showReplay();else if(live)showLive();else if(!signedIn())showLogin();else if(page.equals("Account"))showAccount();else if(page.equals("Events"))showEvents();else if(page.equals("Users"))showUsers();else if(page.equals("Settings"))showSettings();else if(page.equals("Profile"))showProfile();else if(page.equals("Sharing"))showSharing();else if(page.equals("Security"))showSecurity();else if(page.equals("Help"))showHelp();else if(page.equals("Audit"))showAudit();else if(page.equals("Recorder"))showRecorder(recorderFilter);else showHome();}
    @Override protected void onDestroy(){foreground=false;handler.removeCallbacks(centralPoll);releasePlayers();if(pendingSnapshot!=null)pendingSnapshot.recycle();super.onDestroy();}
    @Override public void onBackPressed(){if(full){full=false;showLive();}else if(!signedIn())super.onBackPressed();else if(page.equals("Settings")||page.equals("Profile")||page.equals("Sharing")||page.equals("Security")||page.equals("Help")||page.equals("Users")||page.equals("Audit"))showAccount();else if(live){returnFromCamera();}else if(page.equals("Recorder")){recorderFilter="";homeTab="Storage devices";showHome();}else if(replayUrl!=null||!page.equals("Devices")||!recorderFilter.isEmpty()){recorderFilter="";showHome();}else if(BiometricAccess.enabled(this)){moveTaskToBack(true);}else super.onBackPressed();}
}
