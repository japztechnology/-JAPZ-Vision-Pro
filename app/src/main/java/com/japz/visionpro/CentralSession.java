package com.japz.visionpro;
import org.json.*;import java.net.*;import java.io.*;import java.nio.charset.StandardCharsets;import javax.net.ssl.HttpsURLConnection;
final class CentralSession {
 static volatile CentralSession current;final String base,token,email,scope,name;final int id;
 private CentralSession(String base,String token,JSONObject user)throws Exception{this.base=base;this.token=token;email=user.getString("email");name=user.optString("name",email);id=user.getInt("id");if(!"customer".equals(user.getString("role"))||id<1||!token.matches("[a-f0-9]{64}"))throw new IOException("Invalid customer session.");byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest((base+"\n"+id+"\n"+email).getBytes(StandardCharsets.UTF_8));StringBuilder b=new StringBuilder();for(byte x:digest)b.append(String.format(java.util.Locale.ROOT,"%02x",x&255));scope=b.toString();}
 static android.content.Context context;
 static void init(android.content.Context c){context=c.getApplicationContext();}
 static String base(String ignored){return "offline-test-device";}
 static JSONObject call(String base,String action,JSONObject payload,String token)throws Exception{
 if(context==null)throw new IOException("Local service unavailable.");
 android.os.Bundle b=new android.os.Bundle();b.putString("data",payload.toString());if(token!=null)b.putString("token",token);
 android.os.Bundle r;try{r=context.getContentResolver().call(android.net.Uri.parse("content://com.japz.masterconsole.offlinetest.accounts"),action,null,b);}catch(Exception e){throw new IOException("Install and set up JAPZ Master Console Offline Test on this phone.");}
 if(r==null)throw new IOException("Local service unavailable.");String error=r.getString("error");if(error!=null)throw new IOException(error);return new JSONObject(r.getString("result","{}"));
 }
 static CentralSession login(String base,String email,String password)throws Exception{JSONObject p=new JSONObject();p.put("email",email);p.put("password",password);p.put("platform","android");p.put("version","12.0-test");JSONObject r=call(base,"login",p,null);return new CentralSession(base,r.getString("token"),r.getJSONObject("user"));}
 void check()throws Exception{JSONObject u=call(base,"me",new JSONObject(),token).getJSONObject("user");if(u.getInt("id")!=id||!email.equals(u.getString("email"))||!"customer".equals(u.getString("role"))||u.optInt("enabled")!=1)throw new IOException("Account unavailable.");}
 void logout(){try{call(base,"logout",new JSONObject(),token);}catch(Exception ignored){}}
}
