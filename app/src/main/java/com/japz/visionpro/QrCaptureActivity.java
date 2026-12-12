package com.japz.visionpro;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.journeyapps.barcodescanner.*;
import com.google.zxing.integration.android.IntentIntegrator;
public final class QrCaptureActivity extends android.app.Activity {
 private CaptureManager capture; private DecoratedBarcodeView scanner;
 private boolean torch=false;
 @Override public void onCreate(Bundle state){
  super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SECURE);
  // Keep the native window inside system bars on Android 15.
  androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(0xff101114);
  TextView title=new TextView(this);title.setText("JAPZ • Scan device QR");title.setTextSize(19);title.setTextColor(0xffe8c36a);title.setPadding(16,16,16,16);root.addView(title);
  scanner=new DecoratedBarcodeView(this);
  scanner.getBarcodeView().setDecoderFactory(new DefaultDecoderFactory(java.util.Collections.singletonList(com.google.zxing.BarcodeFormat.QR_CODE)));
  scanner.setStatusText("Position the QR code inside the frame");
  scanner.getBarcodeView().setFramingRectSize(new Size(Math.min(getResources().getDisplayMetrics().widthPixels*3/4,900),Math.min(getResources().getDisplayMetrics().widthPixels*3/4,900)));
  root.addView(scanner,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);
  Button light=new Button(this);light.setText("Flashlight");light.setOnClickListener(v->{if(torch)scanner.setTorchOff();else scanner.setTorchOn();torch=!torch;light.setText(torch?"Flashlight off":"Flashlight");});
  Button cancel=new Button(this);cancel.setText("Cancel");cancel.setOnClickListener(v->{setResult(RESULT_CANCELED);finish();});controls.addView(light,new LinearLayout.LayoutParams(0,-2,1));controls.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));root.addView(controls);
  setContentView(root);androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(v,i)->{androidx.core.graphics.Insets b=i.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);return i;});androidx.core.view.ViewCompat.requestApplyInsets(root);
  capture=new CaptureManager(this,scanner);capture.initializeFromIntent(getIntent(),state);capture.decode();
 }
 @Override protected void onResume(){super.onResume();if(capture!=null)capture.onResume();}
 @Override protected void onPause(){if(capture!=null)capture.onPause();super.onPause();}
 @Override protected void onDestroy(){if(capture!=null)capture.onDestroy();super.onDestroy();}
 @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(capture!=null)capture.onSaveInstanceState(b);}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(capture!=null)capture.onRequestPermissionsResult(r,p,g);}
}