package com.japz.masterconsole;
import android.app.*;import android.os.Bundle;import android.net.Uri;import android.graphics.Typeface;import android.graphics.drawable.GradientDrawable;import android.view.*;import android.webkit.*;import android.widget.*;import java.net.URI;
public final class MasterActivity extends Activity {
 final int GOLD=0xffe8c36a,BG=0xff101114,WHITE=0xfff5f5f5;WebView web;String base;LinearLayout root;TextView status;
 void installRoot(LinearLayout frame){if(android.os.Build.VERSION.SDK_INT>=30){getWindow().setDecorFitsSystemWindows(false);frame.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()),k=i.getInsets(WindowInsets.Type.ime());v.setPadding(b.left+dp(12),b.top+dp(8),b.right+dp(12),Math.max(b.bottom,k.bottom)+dp(8));return i;});}else frame.setPadding(dp(12),dp(8),dp(12),dp(8));setContentView(frame);frame.requestApplyInsets();}
 ImageView logo(int size){ImageView v=new ImageView(this);v.setImageResource(R.drawable.japz_brand);v.setScaleType(ImageView.ScaleType.FIT_CENTER);v.setContentDescription("JAPZ Vision Pro");v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return v;}
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
 Button button(String name,Runnable action){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setTextColor(BG);GradientDrawable d=new GradientDrawable();d.setColor(GOLD);d.setCornerRadius(dp(10));b.setBackground(d);b.setOnClickListener(v->action.run());return b;}
 static final String OFFICIAL="https://japz-vision-pro.japztechnology.workers.dev";
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);connect();}
 void connect(){base=OFFICIAL;CookieManager.getInstance().removeAllCookies(done->open());}
 void setup(){if(web!=null){web.stopLoading();web.destroy();web=null;}root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(32),dp(20),dp(20));root.setBackgroundColor(BG);installRoot(root);root.addView(logo(96));root.addView(text("JAPZ MASTER CONSOLE",24,GOLD));root.addView(text("PRIVATE ADMINISTRATION",13,WHITE));root.addView(button("Open Master Console",this::connect));}
 boolean allowed(Uri u){try{URI target=new URI(u.toString()),origin=new URI(base);return "https".equalsIgnoreCase(target.getScheme())&&origin.getHost().equalsIgnoreCase(target.getHost())&&port(origin)==port(target)&&target.getUserInfo()==null&&(target.getPath().equals(origin.getPath()+"/index.php")||target.getPath().equals(origin.getPath()+"/")||target.getPath().equals(origin.getPath()));}catch(Exception e){return false;}}
 int port(URI u){return u.getPort()==-1?443:u.getPort();}
 void open(){if(isFinishing()||isDestroyed())return;root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);installRoot(root);LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.addView(logo(42));Button back=button("Lock",()->{if(web!=null)web.stopLoading();CookieManager.getInstance().removeAllCookies(null);setup();});bar.addView(back,new LinearLayout.LayoutParams(0,dp(45),1));bar.addView(button("Refresh",()->{if(web!=null)web.reload();}),new LinearLayout.LayoutParams(0,dp(45),1));root.addView(bar);
 web=new WebView(this);web.getSettings().setJavaScriptEnabled(false);web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);web.setWebViewClient(new WebViewClient(){
 @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !allowed(r.getUrl());}
 @Override public void onReceivedSslError(WebView v,SslErrorHandler h,android.net.http.SslError e){h.cancel();Toast.makeText(MasterActivity.this,"Invalid server certificate.",Toast.LENGTH_LONG).show();}
 @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())Toast.makeText(MasterActivity.this,"Server unavailable. Check hosting and HTTPS.",Toast.LENGTH_LONG).show();}
 });root.addView(web,new LinearLayout.LayoutParams(-1,0,1));web.loadUrl(base+"/index.php?page=master");}
 @Override public void onBackPressed(){if(web!=null){CookieManager.getInstance().removeAllCookies(null);setup();}else super.onBackPressed();}
 @Override protected void onDestroy(){if(web!=null){web.destroy();web=null;}CookieManager.getInstance().removeAllCookies(null);super.onDestroy();}
}
