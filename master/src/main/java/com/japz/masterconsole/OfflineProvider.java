package com.japz.masterconsole;
import android.content.*;import android.database.Cursor;import android.net.Uri;import android.os.Bundle;import org.json.JSONObject;
public final class OfflineProvider extends ContentProvider{
 @Override public boolean onCreate(){return true;}
 @Override public Bundle call(String method,String arg,Bundle input){
  if(!"com.japz.visionpro".equals(getCallingPackage())||getContext().getPackageManager().checkSignatures(android.os.Binder.getCallingUid(),android.os.Process.myUid())!=android.content.pm.PackageManager.SIGNATURE_MATCH||getContext().checkCallingPermission("com.japz.masterconsole.ACCESS_LOCAL_ACCOUNTS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("Only the signed JAPZ customer app is permitted.");
  Bundle out=new Bundle();try{if(!java.util.Arrays.asList("login","me","logout").contains(method))throw new SecurityException("Use Master Console to manage local customers.");if(input==null)throw new IllegalArgumentException("Missing request.");String json=input.getString("data","{}");if(json.length()>16384)throw new IllegalArgumentException("Request too large.");out.putString("result",new OfflineStore(getContext()).call(method,new JSONObject(json),input.getString("token","")).toString());}catch(Exception e){out.putString("error",e instanceof SecurityException||e instanceof IllegalArgumentException||e instanceof IllegalStateException?e.getMessage():"Local account service unavailable.");}return out;
 }
 @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
 @Override public String getType(Uri u){return null;}
 @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
 @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
 @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
