package com.japz.visionpro;
import android.app.*;import android.os.*;import android.content.*;import android.graphics.Typeface;import android.graphics.drawable.GradientDrawable;import android.text.InputType;import android.view.*;import android.widget.*;import org.json.JSONObject;
public final class CentralActivity extends Activity {
 final int GOLD=0xffefc86c,BG=0xff101114,WHITE=0xfff7f4ed,MUTED=0xffb6b4b0;
 EditText email,password,name,confirm; Button submit; TextView status; boolean busy=false; String mode="login";
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
 GradientDrawable surface(boolean gold){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,gold?new int[]{0xffffe69e,0xffd6a13d}:new int[]{0xff302617,0xff16171b});d.setCornerRadius(dp(16));d.setStroke(dp(1),0xff99743e);return d;}
 void gap(LinearLayout l,int h){l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h)));}
 void heading(LinearLayout l,String s,int size,int color){TextView t=text(s,size,color);t.setTypeface(null,Typeface.BOLD);t.setGravity(Gravity.CENTER);l.addView(t);}
 EditText field(LinearLayout l,String label,String hint,int type){TextView title=text(label,13,GOLD);l.addView(title);gap(l,5);EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);e.setTextColor(WHITE);e.setHintTextColor(MUTED);e.setTextSize(15);e.setPadding(dp(14),0,dp(14),0);e.setBackground(surface(false));l.addView(e,new LinearLayout.LayoutParams(-1,dp(51)));gap(l,12);return e;}
 Button button(LinearLayout l,String label,Runnable action,boolean primary){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(primary?BG:GOLD);b.setBackground(surface(primary));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.topMargin=dp(8);l.addView(b,p);b.setOnClickListener(v->{if(!busy)action.run();});return b;}
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);CentralSession.current=null;String requested=getIntent().getStringExtra("auth_mode");render("register".equals(requested)||"forgot".equals(requested)?requested:"login",getIntent().getStringExtra("email")==null?"":getIntent().getStringExtra("email"));if(getIntent().getBooleanExtra("reset_notice",false))status.setText("Request a password reset email, then sign in using your new password.");UpdateChecker.check(this,false);}
 void switchMode(String next){String address=email==null?"":email.getText().toString();render(next,address);}
 void render(String next,String address){
  mode=next;name=null;password=null;confirm=null;
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff35250e,0xff0c0d10,0xff17181c}));
  LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setGravity(Gravity.CENTER_HORIZONTAL);l.setPadding(dp(20),dp(22),dp(20),dp(20));sc.addView(l);
  androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);setContentView(sc);
  androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(sc,(v,i)->{androidx.core.graphics.Insets b=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout()),im=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());v.setPadding(b.left,b.top,b.right,Math.max(b.bottom,im.bottom));return i;});androidx.core.view.ViewCompat.requestApplyInsets(sc);
  ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.japz_brand);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setContentDescription("JAPZ Vision Pro");l.addView(logo,new LinearLayout.LayoutParams(dp(112),dp(112)));
  heading(l,"J A P Z",24,GOLD);heading(l,"VISION PRO",12,WHITE);gap(l,18);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(18),dp(20),dp(18),dp(18));card.setBackground(surface(false));l.addView(card,new LinearLayout.LayoutParams(-1,-2));
  boolean registration=mode.equals("register"),sign=mode.equals("login"),reset=mode.equals("forgot");
  heading(card,sign?"Welcome back":registration?"Create account":reset?"Forgot password?":"Verify your email",24,WHITE);gap(card,8);
  TextView caption=text(sign?"Sign in to your secure camera workspace.":registration?"Create your online JAPZ account.":reset?"Request a secure password reset link.":"Request another verification email.",14,MUTED);caption.setGravity(Gravity.CENTER);card.addView(caption);gap(card,20);
  if(registration)name=field(card,"Full name","Your name",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
  email=field(card,"Email address","you@example.com",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);email.setText(address);
  if(sign||registration){password=field(card,"Password",registration?"At least 12 characters":"Your account password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);if(registration)confirm=field(card,"Confirm password","Repeat your password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
   CheckBox reveal=new CheckBox(this);reveal.setText("Show password");reveal.setTextColor(MUTED);card.addView(reveal);reveal.setOnCheckedChangeListener((v,on)->{for(EditText e:new EditText[]{password,confirm})if(e!=null){e.setTransformationMethod(on?android.text.method.HideReturnsTransformationMethod.getInstance():android.text.method.PasswordTransformationMethod.getInstance());e.setSelection(e.length());}});}
  status=text("",13,GOLD);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);card.addView(status);
  submit=button(card,sign?"Sign in":registration?"Create my account":"Send email",this::perform,true);
  if(sign){button(card,"Forgot password?",()->switchMode("forgot"),false);button(l,"Create a new account",()->switchMode("register"),false);button(l,"Resend verification email",()->switchMode("resend"),false);}else button(l,"Back to sign in",()->switchMode("login"),false);
  if(sign&&Vault.legacyPresent(this)){button(l,"Already had a local account?",()->new AlertDialog.Builder(this).setTitle("Recover your previous workspace").setMessage("Your old local login is not an online account. Register using the SAME email address, verify it, and sign in. Then select Restore previous cameras and enter your old local password. Do not clear app data.").setPositiveButton("Create online account",(a,b)->switchMode("register")).setNegativeButton("Close",null).show(),false);}gap(l,12);TextView foot=text("Internet connection is required to sign in. Your camera connections and credentials stay securely on this device.",12,MUTED);foot.setGravity(Gravity.CENTER);l.addView(foot);
  l.setFocusableInTouchMode(true);l.requestFocus();
 }
 static boolean serviceAvailable(){return !BuildConfig.JAPZ_SERVER_URL.isEmpty();}
 String endpoint()throws Exception{return CentralSession.base(BuildConfig.JAPZ_SERVER_URL);}
 void perform(){
  final String action=mode,em=email.getText().toString().trim(),pw=password==null?"":password.getText().toString(),nm=name==null?"":name.getText().toString().trim();
  if(!android.util.Patterns.EMAIL_ADDRESS.matcher(em).matches()||em.length()>254){status.setText("Enter a valid email address.");return;}
  if(action.equals("login")&&pw.isEmpty()){status.setText("Enter your password.");return;}
  if(action.equals("register")&&(nm.isEmpty()||nm.length()>100||pw.length()<12||pw.length()>128||!pw.equals(confirm.getText().toString()))){status.setText("Enter your name and matching passwords of 12–128 characters.");return;}
  busy=true;submit.setEnabled(false);status.setText("Connecting securely…");
  new Thread(()->{try{String base=endpoint();if(action.equals("login")){CentralSession s=CentralSession.login(base,em,pw);runOnUiThread(()->{if(isFinishing()||isDestroyed()){new Thread(s::logout).start();return;}CentralSession.current=s;getSharedPreferences("japz_service",0).edit().putBoolean("enabled",true).apply();password.setText("");startActivity(new Intent(this,MainActivity.class).putExtra("online",true));finish();});}else{
   JSONObject p=new JSONObject();p.put("email",em);if(action.equals("register")){p.put("name",nm);p.put("password",pw);}JSONObject result=CentralSession.call(base,action.equals("register")?"register":action.equals("forgot")?"reset-request":"verify-request",p,null);
   runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;render("login",em);status.setText(result.optString("message","Request accepted. Check your email."));});
  }}catch(Exception e){runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;submit.setEnabled(true);String detail=e.getMessage();status.setText(detail!=null&&detail.contains("(503)")?"Online account or email service is not enabled. Contact JAPZ support.":detail!=null&&detail.contains("(429)")?"Too many attempts. Try again later.":action.equals("login")?"Sign-in failed. Check credentials, verification and connection.":"Unable to submit. Check your details and connection.");});}}).start();
 }
}
