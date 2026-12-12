package com.japz.visionpro;

import android.app.Activity;
import android.content.Context;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.biometrics.BiometricManager;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class BiometricAccess {
 private static final String ALIAS="japz_customer_biometric_v1",PREF="japz_biometric";
 interface Result {void done(String value,String error);}
 static boolean available(Context c){
  if(Build.VERSION.SDK_INT<28)return false;
  try{if(Build.VERSION.SDK_INT>=30)return c.getSystemService(BiometricManager.class).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
   FingerprintManager f=c.getSystemService(FingerprintManager.class);return f!=null&&f.isHardwareDetected()&&f.hasEnrolledFingerprints();
  }catch(Exception e){return false;}
 }
 static boolean enabled(Context c){return c.getSharedPreferences(PREF,0).contains("session");}
 static void clear(Context c){c.getSharedPreferences(PREF,0).edit().clear().commit();try{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);}catch(Exception ignored){}}
 private static SecretKey key(boolean create)throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(!create){SecretKey k=(SecretKey)ks.getKey(ALIAS,null);if(k==null)throw new java.security.KeyStoreException("No biometric key");return k;}
  KeyGenParameterSpec.Builder b=new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true);
  if(Build.VERSION.SDK_INT>=30)b.setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG);else b.setUserAuthenticationValidityDurationSeconds(-1);
  KeyGenerator k=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");k.init(b.build());return k.generateKey();
 }
 private static void prompt(Activity a,Cipher cipher,String title,java.util.function.Consumer<Cipher> success,Result r){
  java.util.concurrent.atomic.AtomicBoolean completed=new java.util.concurrent.atomic.AtomicBoolean(false);
  BiometricPrompt.Builder b=new BiometricPrompt.Builder(a).setTitle(title).setSubtitle("JAPZ Vision Pro · Secure device authentication").setNegativeButton("Use password",a.getMainExecutor(),(d,n)->{if(completed.compareAndSet(false,true)&&!a.isFinishing()&&!a.isDestroyed())r.done(null,"Use your password to sign in.");});
  if(Build.VERSION.SDK_INT>=30)b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
  b.build().authenticate(new BiometricPrompt.CryptoObject(cipher),new CancellationSignal(),a.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
   @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult x){if(!completed.compareAndSet(false,true)||a.isFinishing()||a.isDestroyed())return;try{Cipher c=x.getCryptoObject().getCipher();if(c==null)throw new IllegalStateException();success.accept(c);}catch(Exception e){r.done(null,"Biometric authentication could not be completed.");}}
   @Override public void onAuthenticationError(int code,CharSequence message){if(completed.compareAndSet(false,true)&&!a.isFinishing()&&!a.isDestroyed())r.done(null,message.toString());}
  });
 }
 static void enable(Activity a,CentralSession session,Result r){
  if(session==null||session.local()||!available(a)){r.done(null,"Enroll a supported fingerprint or strong biometric in Android settings first. Online accounts only.");return;}
  try{clear(a);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
   prompt(a,c,"Enable fingerprint unlock",cipher->{try{if(CentralSession.current!=session){clear(a);r.done(null,"Account session changed.");return;}String value=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(session.token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);if(!a.getSharedPreferences(PREF,0).edit().putString("session",value).commit())throw new IllegalStateException();r.done("enabled",null);}catch(Exception e){clear(a);r.done(null,"Unable to save secure biometric session.");}},(v,e)->{clear(a);r.done(v,e);});
  }catch(Exception e){clear(a);r.done(null,"Biometric key unavailable. Use password sign-in.");}
 }
 static void unlock(Activity a,Result r){
  if(!enabled(a)){r.done(null,"Use your password to sign in.");return;}
  if(Build.VERSION.SDK_INT<28){r.done(null,"Fingerprint authentication requires Android 9 or later.");return;}
  try{String[] p=a.getSharedPreferences(PREF,0).getString("session","").split(":",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(p[0],Base64.NO_WRAP)));
   prompt(a,c,"Unlock your camera workspace",cipher->{try{String token=new String(cipher.doFinal(Base64.decode(p[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);if(!token.matches("[a-f0-9]{64}"))throw new IllegalStateException();r.done(token,null);}catch(Exception e){clear(a);r.done(null,"Biometric session changed. Sign in using your password.");}},r);
  }catch(Exception e){clear(a);r.done(null,"Biometric enrollment or key changed. Sign in with your password.");}
 }
}
