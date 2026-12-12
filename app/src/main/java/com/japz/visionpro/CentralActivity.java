package com.japz.visionpro;
import android.app.*;import android.os.*;import android.content.*;import android.graphics.Typeface;import android.graphics.drawable.GradientDrawable;import android.text.InputType;import android.view.*;import android.widget.*;import org.json.JSONObject;
public final class CentralActivity extends Activity {
 final int GOLD=0xffefc86c,BG=0xff101114,WHITE=0xfff7f4ed,MUTED=0xffb6b4b0;
 EditText email,password,name,confirm; Button submit; TextView status; boolean busy=false,local=false; String mode="login";
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
 GradientDrawable surface(boolean gold){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,gold?new int[]{0xffffe69e,0xffd6a13d}:new int[]{0xff302617,0xff16171b});d.setCornerRadius(dp(16));d.setStroke(dp(1),0xff99743e);return d;}
 void gap(LinearLayout l,int h){l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h)));}
 void heading(LinearLayout l,String s,int size,int color){TextView t=text(s,size,color);t.setTypeface(null,Typeface.BOLD);t.setGravity(Gravity.CENTER);l.addView(t);}
 EditText field(LinearLayout l,String label,String hint,int type){TextView title=text(label,13,GOLD);l.addView(title);gap(l,5);EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);e.setTextColor(WHITE);e.setHintTextColor(MUTED);e.setTextSize(15);e.setPadding(dp(14),0,dp(14),0);e.setBackground(surface(false));l.addView(e,new LinearLayout.LayoutParams(-1,dp(51)));gap(l,12);return e;}
 Button button(LinearLayout l,String label,Runnable action,boolean primary){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(primary?BG:GOLD);b.setBackground(surface(primary));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.topMargin=dp(8);l.addView(b,p);b.setOnClickListener(v->{if(!busy)action.run();});return b;}
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);CentralSession.init(this);CentralSession.current=null;local=getIntent().getBooleanExtra("local_signin",false);String requested=getIntent().getStringExtra("auth_mode");render(!local&&("register".equals(requested)||"forgot".equals(requested))?requested:"login",getIntent().getStringExtra("email")==null?"":getIntent().getStringExtra("email"));if(getIntent().getBooleanExtra("reset_notice",false))status.setText("Request a password reset email, then sign in using your new password.");UpdateChecker.check(this,false);}
 void switchMode(String next){String address=email==null?"":email.getText().toString();render(next,address);}
 void render(String next,String address){
  mode=next;name=null;password=null;confirm=null;
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff35250e,0xff0c0d10,0xff17181c}));
  LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setGravity(Gravity.CENTER_HORIZONTAL);l.setPadding(dp(20),dp(22),dp(20),dp(20));sc.addView(l);
  androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);setContentView(sc);
  androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(sc,(v,i)->{androidx.core.graphics.Insets b=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout()),im=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());v.setPadding(b.left,b.top,b.right,Math.max(b.bottom,im.bottom));return i;});androidx.core.view.ViewCompat.requestApplyInsets(sc);
  ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.japz_brand);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setContentDescription("JAPZ Vision Pro");l.addView(logo,new LinearLayout.LayoutParams(dp(112),dp(112)));
  heading(l,"J A P Z",24,GOLD);heading(l,local?"VISION PRO · LOCAL WORKSPACE":"VISION PRO",12,WHITE);gap(l,18);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(18),dp(20),dp(18),dp(18));card.setBackground(surface(false));l.addView(card,new LinearLayout.LayoutParams(-1,-2));
  boolean registration=mode.equals("register"),sign=mode.equals("login"),reset=mode.equals("forgot");
  heading(card,sign?(local?"Local sign in":"Welcome back"):registration?"Create account":reset?"Forgot password?":"Verify your email",24,WHITE);gap(card,8);
  TextView caption=text(sign?(local?"Use the local customer created in Master Console on this phone.":"Sign in to your secure camera workspace."):registration?"Create your online JAPZ account.":reset?"Request a secure password reset link.":"Request another verification email.",14,MUTED);caption.setGravity(Gravity.CENTER);card.addView(caption);gap(card,20);
  if(registration)name=field(card,"Full name","Your name",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
  email=field(card,"Email address","you@example.com",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);email.setText(address);
  if(sign||registration){password=field(card,"Password",registration?"At least 12 characters":"Your account password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);if(registration)confirm=field(card,"Confirm password","Repeat your password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
   CheckBox reveal=new CheckBox(this);reveal.setText("Show password");reveal.setTextColor(MUTED);card.addView(reveal);reveal.setOnCheckedChangeListener((v,on)->{for(EditText e:new EditText[]{password,confirm})if(e!=null){e.setTransformationMethod(on?android.text.method.HideReturnsTransformationMethod.getInstance():android.text.method.PasswordTransformationMethod.getInstance());e.setSelection(e.length());}});}
  status=text("",13,GOLD);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);card.addView(status);
  submit=button(card,sign?"Sign in":registration?"Create my account":"Send email",this::perform,true);
  if(sign){if(local){button(card,"Forgot password?",()->new AlertDialog.Builder(this).setTitle("Local password reset").setMessage("Ask the local Master to reset your password in Master Console.").setPositiveButton("OK",null).show(),false);}else{button(card,"Forgot password?",()->switchMode("forgot"),false);button(l,"Create a new account",()->switchMode("register"),false);button(l,"Resend verification email",()->switchMode("resend"),false);}button(l,local?"Online sign in":"Local sign in · Offline testing",()->{String address2=email.getText().toString();local=!local;render("login",address2);},false);}else button(l,"Back to sign in",()->switchMode("login"),false);
  if(sign&&!local&&Vault.legacyAccountPresent(this)){TextView legacy=text("Already registered on this phone? Sign in with your original email and password. If needed, activate that account online once.",12,GOLD);legacy.setGravity(Gravity.CENTER);gap(l,12);l.addView(legacy);}gap(l,12);TextView foot=text(local?"No internet required. Local and online accounts are separate. Cameras need a reachable network.":"Internet connection is required for online sign-in. Your camera credentials stay on this device.",12,MUTED);foot.setGravity(Gravity.CENTER);l.addView(foot);
  l.setFocusableInTouchMode(true);l.requestFocus();
 }
 static boolean serviceAvailable(){return !BuildConfig.JAPZ_SERVER_URL.isEmpty();}
 String endpoint()throws Exception{return local?CentralSession.LOCAL:CentralSession.base(BuildConfig.JAPZ_SERVER_URL);}
 JSONObject matchingLegacy(String em,String pw){
  try{org.json.JSONArray users=new org.json.JSONArray(Vault.readLegacyAccount(this));for(int k=0;k<users.length();k++){JSONObject u=users.getJSONObject(k);if(u.optBoolean("enabled")&&Accounts.email(u.optString("email")).equals(Accounts.email(em))&&Accounts.matches(u,pw))return u;}}catch(Exception ignored){}
  return null;
 }
 void offerActivation(String em,String pw,JSONObject old){
  if(isFinishing()||isDestroyed())return;
  busy=false;submit.setEnabled(true);status.setText("Original account found. Activate it online using the same login.");
  LinearLayout f=new LinearLayout(this);f.setOrientation(1);f.setPadding(dp(18),dp(8),dp(18),dp(8));
  f.addView(text("Activate your original email and password online. JAPZ will send a verification email before enabling sign-in. Existing online accounts are not overwritten. No camera files are copied.",14,WHITE));
  String secret=old.optString("totp","");EditText otp=secret.isEmpty()?null:field(f,"Previous authenticator code","6-digit code",InputType.TYPE_CLASS_NUMBER);
  AlertDialog d=new AlertDialog.Builder(this).setTitle("Activate existing account").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Activate online",null).create();d.show();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   if(busy)return;
   try{if(otp!=null&&Accounts.validStep(secret,otp.getText().toString(),old.optLong("totpLast",-1))<0){otp.setError("Enter a valid authenticator code");return;}}catch(Exception e){status.setText("Unable to verify the previous authenticator.");d.dismiss();return;}
   d.dismiss();busy=true;submit.setEnabled(false);status.setText("Activating online account…");
   new Thread(()->{try{JSONObject payload=new JSONObject();payload.put("email",Accounts.email(em));String nm=old.optString("name","Customer").trim();payload.put("name",nm.isEmpty()?"Customer":nm.substring(0,Math.min(100,nm.length())));payload.put("password",pw);CentralSession.call(endpoint(),"activate-existing",payload,null);
    runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;render("login",em);status.setText("Check your email and confirm using your original password. Then sign in normally. If the online account already exists, use Forgot password or Resend verification.");});
   }catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;submit.setEnabled(true);status.setText("Activation unavailable. Check internet and ask JAPZ support to enable online email service.");});}}).start();
  });
 }
 void perform(){
  final String action=mode,em=email.getText().toString().trim(),pw=password==null?"":password.getText().toString(),nm=name==null?"":name.getText().toString().trim();
  if(!android.util.Patterns.EMAIL_ADDRESS.matcher(em).matches()||em.length()>254){status.setText("Enter a valid email address.");return;}
  if(action.equals("login")&&pw.isEmpty()){status.setText("Enter your password.");return;}
  if(action.equals("register")&&(nm.isEmpty()||nm.length()>100||pw.length()<12||pw.length()>128||!pw.equals(confirm.getText().toString()))){status.setText("Enter your name and matching passwords of 12–128 characters.");return;}
  busy=true;submit.setEnabled(false);status.setText("Connecting securely…");
  new Thread(()->{try{String base=endpoint();if(action.equals("login")){CentralSession s;try{s=CentralSession.login(base,em,pw);}catch(Exception denied){if(!local&&denied.getMessage()!=null&&denied.getMessage().contains("(403)")&&Vault.legacyAccountPresent(this)){JSONObject old=matchingLegacy(em,pw);if(old!=null){runOnUiThread(()->offerActivation(em,pw,old));return;}}throw denied;}final CentralSession authorized=s;runOnUiThread(()->{if(isFinishing()||isDestroyed()){new Thread(authorized::logout).start();return;}CentralSession.current=authorized;getSharedPreferences("japz_service",0).edit().putBoolean("enabled",true).apply();password.setText("");startActivity(new Intent(this,MainActivity.class).putExtra("online",true));finish();});}else{
   JSONObject p=new JSONObject();p.put("email",em);if(action.equals("register")){p.put("name",nm);p.put("password",pw);}JSONObject result=CentralSession.call(base,action.equals("register")?"register":action.equals("forgot")?"reset-request":"verify-request",p,null);
   runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;render("login",em);status.setText(result.optString("message","Request accepted. Check your email."));});
  }}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;submit.setEnabled(true);String detail=e.getMessage();status.setText(local?(detail==null?"Local login failed.":detail):detail!=null&&detail.contains("(503)")?"Online account or email service is not enabled. Contact JAPZ support.":detail!=null&&detail.contains("(429)")?"Too many attempts. Try again later.":action.equals("login")?"Sign-in failed. Check credentials, verification and connection.":"Unable to submit. Check your details and connection.");});}}).start();
 }
}
