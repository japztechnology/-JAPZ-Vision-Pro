package com.japz.visionpro;
import android.app.*;import android.os.*;import android.content.*;import android.graphics.Typeface;import android.graphics.drawable.GradientDrawable;import android.text.InputType;import android.view.*;import android.widget.*;import org.json.JSONObject;
public final class CentralActivity extends Activity {
 final int GOLD=0xfff2c75c,BG=0xff090909,WHITE=0xfff7f4ed,MUTED=0xffb6b4b0;
 EditText email,password,name,confirm,otp; CheckBox enableFingerprint; Button submit; TextView status; String lastAddress=""; boolean busy=false,local=false,autoFingerprint=false,autoAttempted=false; String mode="login";
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
 GradientDrawable surface(boolean gold){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,gold?new int[]{0xffffe89b,0xfff4bf44,0xffb4771d}:new int[]{0xff202020,0xff111111});d.setCornerRadius(dp(gold?18:14));d.setStroke(dp(1),gold?0xfff9d16f:0xff71634d);return d;}
 GradientDrawable rounded(int color,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));d.setStroke(dp(1),stroke);return d;}
 void link(LinearLayout l,String label,Runnable action){TextView t=text(label,14,GOLD);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));t.setPadding(dp(8),dp(8),dp(8),dp(8));t.setClickable(true);t.setFocusable(true);t.setOnClickListener(v->{if(!busy)action.run();});l.addView(t,new LinearLayout.LayoutParams(-1,-2));}
 void fingerprintCard(LinearLayout l){boolean enabled=BiometricAccess.enabled(this),available=BiometricAccess.available(this);
  LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(12),dp(14),dp(12));row.setBackground(rounded(0xff171717,0xffa17a35,20));row.setClickable(true);row.setFocusable(true);
  ImageView fp=new ImageView(this);fp.setImageResource(R.drawable.ic_auth_fingerprint);fp.setPadding(dp(10),dp(10),dp(10),dp(10));fp.setBackground(rounded(0xff30291c,0xffa07a3d,32));fp.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(fp,new LinearLayout.LayoutParams(dp(58),dp(58)));
  LinearLayout labels=new LinearLayout(this);labels.setOrientation(1);labels.setPadding(dp(14),0,dp(8),0);row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));TextView title=text("Fingerprint unlock",16,WHITE);title.setTypeface(null,Typeface.BOLD);labels.addView(title);labels.addView(text(enabled&&available?"Authenticate automatically when reopened":available?"Set up after password sign-in":"Requires an enrolled strong biometric",12,MUTED));TextView arrow=text("›",26,GOLD);row.addView(arrow);
  row.setContentDescription("Fingerprint unlock. "+(enabled&&available?"Ready":available?"Setup required":"Device enrollment required"));
  row.setOnClickListener(v->{if(busy)return;if(enabled&&available){switchMode("fingerprint");unlockBiometric();return;}new AlertDialog.Builder(this).setTitle("Fingerprint unlock").setMessage(available?"Sign in with your username (email) and password, and optionally select Enable fingerprint unlock. Full logout requires password sign-in.":"Enroll a supported fingerprint or strong biometric in Android security settings. This feature requires Android 9 or newer.").setPositiveButton("OK",null).show();});
  l.addView(row,new LinearLayout.LayoutParams(-1,-2));gap(l,10);
 }
 void gap(LinearLayout l,int h){l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h)));}
 void heading(LinearLayout l,String s,int size,int color){TextView t=text(s,size,color);t.setTypeface(null,Typeface.BOLD);t.setGravity(Gravity.CENTER);l.addView(t);}
 EditText field(LinearLayout l,String label,String hint,int type){TextView title=text(label,13,GOLD);l.addView(title);gap(l,5);EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);e.setTextColor(WHITE);e.setHintTextColor(MUTED);e.setTextSize(15);e.setPadding(dp(14),0,dp(14),0);e.setBackground(surface(false));if((type&InputType.TYPE_MASK_VARIATION)==InputType.TYPE_TEXT_VARIATION_PASSWORD){LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setBackground(surface(false));e.setBackgroundColor(android.graphics.Color.TRANSPARENT);row.addView(e,new LinearLayout.LayoutParams(0,dp(54),1));ImageButton reveal=new ImageButton(this);reveal.setImageResource(R.drawable.ic_auth_eye);reveal.setContentDescription("Show password");reveal.setBackgroundColor(android.graphics.Color.TRANSPARENT);row.addView(reveal,new LinearLayout.LayoutParams(dp(48),dp(48)));reveal.setOnClickListener(v->{boolean show=e.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;e.setTransformationMethod(show?android.text.method.HideReturnsTransformationMethod.getInstance():android.text.method.PasswordTransformationMethod.getInstance());e.setSelection(e.length());reveal.setImageResource(show?R.drawable.ic_auth_eye_off:R.drawable.ic_auth_eye);reveal.setContentDescription(show?"Hide password":"Show password");});l.addView(row,new LinearLayout.LayoutParams(-1,-2));}else l.addView(e,new LinearLayout.LayoutParams(-1,dp(54)));gap(l,12);return e;}
 Button button(LinearLayout l,String label,Runnable action,boolean primary){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(primary?BG:GOLD);b.setBackground(surface(primary));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.topMargin=dp(8);l.addView(b,p);b.setOnClickListener(v->{if(!busy)action.run();});return b;}
 @Override public void onCreate(Bundle b){
  super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);CentralSession.init(this);CentralSession.current=null;local=false;
  String requested=getIntent().getStringExtra("auth_mode"),address=getIntent().getStringExtra("email");
  boolean signedOut=getIntent().getBooleanExtra("signed_out",false),resetNotice=getIntent().getBooleanExtra("reset_notice",false);
  boolean recovery="register".equals(requested)||"forgot".equals(requested);
  autoFingerprint=!recovery&&!signedOut&&!resetNotice&&BiometricAccess.enabled(this);
  render(recovery?requested:autoFingerprint?"fingerprint":"login",address==null?"":address);
  if(resetNotice)status.setText("Request a six-digit security code to reset your password.");else if(signedOut)status.setText("You signed out securely.");else if(getIntent().getBooleanExtra("signed_out_pages",false))status.setText("Workspace closed. Fingerprint unlock remains enabled.");else if(getIntent().getBooleanExtra("locked",false))status.setText("Workspace locked. Authenticate to continue.");
  if(autoFingerprint&&getIntent().getBooleanExtra("signed_out_pages",false)){autoFingerprint=false;}else if(getIntent().getBooleanExtra("retry_only",false)){autoFingerprint=false;status.setText("Connection unavailable. Tap fingerprint to try again.");}
 }
 @Override protected void onStop(){super.onStop();if("fingerprint".equals(mode)&&BiometricAccess.enabled(this)&&!busy){autoFingerprint=true;autoAttempted=false;}}
 @Override protected void onPostResume(){super.onPostResume();requestAutomaticFingerprint();if(!autoFingerprint&&!"fingerprint".equals(mode))UpdateChecker.resume(this);}
 @Override protected void onPause(){UpdateChecker.pause(this);super.onPause();}
 @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)requestAutomaticFingerprint();}
 private void requestAutomaticFingerprint(){
  if(!autoFingerprint||autoAttempted||busy||!"fingerprint".equals(mode)||isFinishing()||isDestroyed())return;
  getWindow().getDecorView().post(()->{if(!autoFingerprint||autoAttempted||busy||!"fingerprint".equals(mode)||isFinishing()||isDestroyed())return;autoAttempted=true;unlockBiometric();});
 }
 void switchMode(String next){autoFingerprint=false;String address=email==null?lastAddress:email.getText().toString();render(next,address);if(!"fingerprint".equals(next))UpdateChecker.resume(this);}
 void render(String next,String address){
  mode=next;lastAddress=address;email=null;name=null;password=null;confirm=null;otp=null;enableFingerprint=null;
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff090909,0xff17130d,0xff090909}));
  LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setGravity(Gravity.CENTER_HORIZONTAL);l.setPadding(dp(22),dp(14),dp(22),dp(24));sc.addView(l,new ScrollView.LayoutParams(-1,-2));
  androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);setContentView(sc);
  androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(sc,(v,i)->{androidx.core.graphics.Insets b=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout()),im=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());v.setPadding(b.left,b.top,b.right,Math.max(b.bottom,im.bottom));return i;});androidx.core.view.ViewCompat.requestApplyInsets(sc);
  boolean registration=mode.equals("register"),sign=mode.equals("login"),fingerprint=mode.equals("fingerprint"),reset=mode.equals("forgot"),verifyCode=mode.equals("reset");
  LinearLayout brand=new LinearLayout(this);brand.setOrientation(1);brand.setGravity(Gravity.CENTER);brand.setPadding(dp(8),dp(4),dp(8),dp(6));l.addView(brand,new LinearLayout.LayoutParams(-1,-2));
  ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.japz_brand);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setContentDescription("JAPZ Vision Pro");int brandSize=sign?Math.min(220,Math.max(144,getResources().getDisplayMetrics().heightPixels*26/100*160/getResources().getDisplayMetrics().densityDpi)):fingerprint?124:100;brand.addView(logo,new LinearLayout.LayoutParams(dp(brandSize),dp(brandSize)));gap(brand,4);
  TextView wordmark=text("JAPZ Vision Pro",26,GOLD);wordmark.setTypeface(null,Typeface.BOLD);wordmark.setLetterSpacing(.025f);wordmark.setGravity(Gravity.CENTER);brand.addView(wordmark);gap(brand,6);
  TextView eyebrow=text("SECURE VIDEO MONITORING",11,WHITE);eyebrow.setLetterSpacing(.08f);eyebrow.setGravity(Gravity.CENTER);brand.addView(eyebrow);gap(l,12);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(20),dp(22),dp(20),dp(18));card.setBackground(rounded(0xff151515,0xff957238,24));l.addView(card,new LinearLayout.LayoutParams(-1,-2));
  TextView step=text(fingerprint?"BIOMETRIC ACCESS":sign?"PASSWORD SIGN-IN":registration?"NEW ACCOUNT":reset?"RECOVERY  /  01":verifyCode?"RECOVERY  /  02":"EMAIL VERIFICATION",11,GOLD);step.setLetterSpacing(.13f);step.setTypeface(null,Typeface.BOLD);card.addView(step);gap(card,8);
  TextView headline=text(fingerprint?"Unlock workspace":sign?"Welcome back":registration?"Create your account":reset?"Reset password":verifyCode?"Verify your code":"Verify your email",29,WHITE);headline.setTypeface(null,Typeface.BOLD);card.addView(headline);gap(card,6);
  TextView caption=text(fingerprint?"Authenticate with your enrolled fingerprint.":sign?"Sign in with username and password.":registration?"Create your JAPZ account.":reset?"We will email a six-digit security code.":verifyCode?"Enter your code and create a new password.":"Request another verification email.",14,MUTED);card.addView(caption);gap(card,14);
  if(fingerprint){
   ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.ic_auth_fingerprint);mark.setPadding(dp(24),dp(24),dp(24),dp(24));mark.setBackground(rounded(0xff30291c,0xffa07a3d,60));mark.setContentDescription("Fingerprint authentication");
   LinearLayout.LayoutParams fpLayout=new LinearLayout.LayoutParams(dp(112),dp(112));fpLayout.gravity=Gravity.CENTER_HORIZONTAL;card.addView(mark,fpLayout);gap(card,20);
   status=text("",13,GOLD);status.setGravity(Gravity.CENTER);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);card.addView(status);
   submit=button(card,"Unlock with fingerprint",this::unlockBiometric,true);
   link(card,"Use username and password instead",()->switchMode("login"));
  }else{
   if(registration)name=field(card,"Full name","Your name",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
   email=field(card,sign?"Username (email address)":"Email address","you@example.com",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);email.setText(address);
   if(verifyCode){otp=field(card,"6-digit security code","000000",InputType.TYPE_CLASS_NUMBER);otp.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});}
   if(sign||registration||verifyCode){password=field(card,verifyCode?"New password":"Password",sign?"Your account password":"At least 12 characters",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);if(registration||verifyCode)confirm=field(card,"Confirm password","Repeat your password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);}
   if(sign&&BiometricAccess.available(this)){
    enableFingerprint=new CheckBox(this);enableFingerprint.setText("Enable fingerprint unlock (optional)");enableFingerprint.setTextColor(WHITE);enableFingerprint.setTextSize(13);enableFingerprint.setButtonTintList(android.content.res.ColorStateList.valueOf(GOLD));enableFingerprint.setChecked(BiometricAccess.enabled(this));card.addView(enableFingerprint,new LinearLayout.LayoutParams(-1,-2));gap(card,8);
   }
   status=text("",13,GOLD);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);card.addView(status);
   submit=button(card,sign?"Sign in":registration?"Create my account":verifyCode?"Verify & reset password":reset?"Send OTP":"Send email",this::perform,true);
   if(sign){
    link(card,"Forgot password?",()->switchMode("forgot"));
    if(BiometricAccess.available(this)){gap(l,12);fingerprintCard(l);}
    link(l,"Create a new account",()->switchMode("register"));link(l,"Resend verification email",()->switchMode("resend"));
   }else{if(verifyCode)link(card,"Request another code",()->switchMode("forgot"));link(l,"Back to sign in",()->switchMode("login"));}
  }
  if(sign&&Vault.legacyAccountPresent(this)){TextView legacy=text("Existing account? Use your original email and password to activate it online.",12,MUTED);legacy.setGravity(Gravity.CENTER);l.addView(legacy);}
  if(sign){gap(l,10);LinearLayout features=new LinearLayout(this);features.setOrientation(0);features.setGravity(Gravity.CENTER);for(String item:new String[]{"Live view","Playback","Devices","Monitoring"}){TextView t=text(item,11,GOLD);t.setGravity(Gravity.CENTER);t.setPadding(dp(3),dp(10),dp(3),dp(10));t.setBackground(rounded(0xff171717,0xff65502e,10));LinearLayout.LayoutParams f=new LinearLayout.LayoutParams(0,-2,1);f.setMargins(dp(2),0,dp(2),0);features.addView(t,f);}l.addView(features,new LinearLayout.LayoutParams(-1,-2));}
  gap(l,10);TextView foot=text("SECURE CONNECTION  ·  PRIVATE CAMERA WORKSPACE",10,MUTED);foot.setGravity(Gravity.CENTER);foot.setLetterSpacing(.06f);l.addView(foot);
  if(android.animation.ValueAnimator.areAnimatorsEnabled()){brand.setAlpha(0f);brand.animate().alpha(1f).setDuration(260).start();card.setAlpha(0f);card.setTranslationY(dp(20));card.animate().alpha(1f).translationY(0f).setStartDelay(70).setDuration(380).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}l.setFocusableInTouchMode(true);l.requestFocus();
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
 void unlockBiometric(){
  if(busy||local)return;autoAttempted=true;busy=true;submit.setEnabled(false);status.setText("Authenticate on this device…");
  BiometricAccess.unlock(this,(token,error)->{if(isFinishing()||isDestroyed())return;if(error!=null){busy=false;String message=error;if(!BiometricAccess.enabled(this)||error.equals("Use your password to sign in.")){switchMode("login");}submit.setEnabled(true);status.setText(message);return;}
   status.setText("Checking your secure session…");new Thread(()->{try{CentralSession session=CentralSession.resume(endpoint(),token);runOnUiThread(()->{if(isFinishing()||isDestroyed())return;openWorkspace(session);});}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;submit.setEnabled(true);if(e.getMessage()!=null&&(e.getMessage().contains("(401)")||e.getMessage().contains("(403)")||e.getMessage().equals("Account unavailable."))){BiometricAccess.clear(this);switchMode("login");}status.setText("Session unavailable. Sign in using your password or try again.");});}}).start();
  });
 }
 void openWorkspace(CentralSession authorized){CentralSession.current=authorized;getSharedPreferences("japz_service",0).edit().putBoolean("enabled",true).apply();if(password!=null)password.setText("");startActivity(new Intent(this,MainActivity.class).putExtra("online",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));finish();}
 void offerFingerprint(CentralSession authorized,boolean requested){
  if(!requested||!BiometricAccess.available(this)){openWorkspace(authorized);return;}
  CentralSession.current=authorized;
  status.setText("Confirm your fingerprint to enable optional unlock.");
  BiometricAccess.enable(this,authorized,(value,error)->{if(isFinishing()||isDestroyed())return;if(error!=null)Toast.makeText(this,"Fingerprint not enabled. Password sign-in remains available.",Toast.LENGTH_LONG).show();openWorkspace(authorized);});
 }
 void perform(){
  final boolean requestedFingerprint=enableFingerprint!=null&&enableFingerprint.isChecked();
  final String action=mode,em=email.getText().toString().trim(),pw=password==null?"":password.getText().toString(),nm=name==null?"":name.getText().toString().trim(),code=otp==null?"":otp.getText().toString(),confirmation=confirm==null?"":confirm.getText().toString();
  if(!android.util.Patterns.EMAIL_ADDRESS.matcher(em).matches()||em.length()>254){status.setText("Enter a valid email address.");return;}
  if(action.equals("login")&&pw.isEmpty()){status.setText("Enter your password.");return;}
  if(action.equals("register")&&(nm.isEmpty()||nm.length()>100||pw.length()<12||pw.length()>128||!pw.equals(confirm.getText().toString()))){status.setText("Enter your name and matching passwords of 12–128 characters.");return;}
  if(action.equals("reset")&&(!code.matches("[0-9]{6}")||pw.length()<12||pw.length()>128||!pw.equals(confirmation))){status.setText("Enter the six-digit code and matching passwords of 12–128 characters.");return;}
  busy=true;submit.setEnabled(false);status.setText("Connecting securely…");
  new Thread(()->{try{String base=endpoint();if(action.equals("login")){CentralSession s;try{s=CentralSession.login(base,em,pw);}catch(Exception denied){if(!local&&denied.getMessage()!=null&&denied.getMessage().contains("(403)")&&Vault.legacyAccountPresent(this)){JSONObject old=matchingLegacy(em,pw);if(old!=null){runOnUiThread(()->offerActivation(em,pw,old));return;}}throw denied;}final CentralSession authorized=s;runOnUiThread(()->{if(isFinishing()||isDestroyed()){new Thread(authorized::logout).start();return;}BiometricAccess.clear(this);offerFingerprint(authorized,requestedFingerprint);});}else{
   JSONObject p=new JSONObject();p.put("email",em);if(action.equals("register")){p.put("name",nm);p.put("password",pw);}if(action.equals("reset")){p.put("code",code);p.put("password",pw);p.put("password_confirm",confirmation);}JSONObject result=CentralSession.call(base,action.equals("register")?"register":action.equals("forgot")?"reset-otp-request":action.equals("reset")?"reset-otp-confirm":"verify-request",p,null);
   runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;if(action.equals("reset"))BiometricAccess.clear(this);render(action.equals("forgot")?"reset":"login",em);status.setText(result.optString("message","Request accepted. Check your email."));});
  }}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;submit.setEnabled(true);String detail=e.getMessage();status.setText(local?(detail==null?"Local login failed.":detail):detail!=null&&detail.contains("(503)")?"Online account or email service is not enabled. Contact JAPZ support.":detail!=null&&detail.contains("(429)")?"Too many attempts. Try again later.":action.equals("login")?"Sign-in failed. Check credentials, verification and connection.":action.equals("reset")?"Invalid or expired code. Check the code and try again.":"Unable to submit. Check your details and connection.");});}}).start();
 }
}
