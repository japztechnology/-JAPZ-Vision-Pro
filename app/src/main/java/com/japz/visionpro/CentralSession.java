package com.japz.visionpro;
import org.json.*;import java.net.*;import java.io.*;import java.nio.charset.StandardCharsets;import javax.net.ssl.HttpsURLConnection;
final class CentralSession {
 static volatile CentralSession current;final String base,token,email,scope,name;final int id;
 private CentralSession(String base,String token,JSONObject user)throws Exception{this.base=base;this.token=token;email=user.getString("email");name=user.optString("name",email);id=user.getInt("id");if(!"customer".equals(user.getString("role"))||id<1||!token.matches("[a-f0-9]{64}"))throw new IOException("Invalid customer session.");byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest((base+"\n"+id+"\n"+email).getBytes(StandardCharsets.UTF_8));StringBuilder b=new StringBuilder();for(byte x:digest)b.append(String.format(java.util.Locale.ROOT,"%02x",x&255));scope=b.toString();}
 static final String LOCAL="offline-master-device";
 static android.content.Context context;
 static void init(android.content.Context c){context=c.getApplicationContext();}
 boolean local(){return LOCAL.equals(base);}
 static JSONObject localCall(String action,JSONObject payload,String token)throws Exception{
  if(context==null)throw new IOException("Local workspace not initialized.");
  android.os.Bundle b=new android.os.Bundle();b.putString("data",payload.toString());if(token!=null)b.putString("token",token);
  android.os.Bundle r;try{r=context.getContentResolver().call(android.net.Uri.parse("content://com.japz.masterconsole.local.accounts"),action,null,b);}catch(Exception e){throw new IOException("Install JAPZ Master Console V12.3 on this phone and create a local customer first.");}
  if(r==null)throw new IOException("Local account service unavailable.");String error=r.getString("error");if(error!=null)throw new IOException(error);return new JSONObject(r.getString("result","{}"));
 }
 static String base(String raw)throws Exception{URI u=new URI(raw.trim());if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null)throw new IOException("Enter your deployed HTTPS server address.");String p=u.normalize().getRawPath();if(p==null||!p.matches("[A-Za-z0-9/_\\-.]*"))throw new IOException("Invalid server path.");return new URI("https",null,u.getHost().toLowerCase(java.util.Locale.ROOT),u.getPort(),p.replaceAll("/+$",""),null,null).toString();}
 static JSONObject call(String base,String action,JSONObject payload,String token)throws Exception{if(LOCAL.equals(base))return localCall(action,payload,token);HttpsURLConnection c=(HttpsURLConnection)new URL(base+"/api.php?action="+action).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(12000);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);
 try{byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}int status=c.getResponseCode();if(status<200||status>=300)throw new IOException("Server rejected request ("+status+").");ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>262144)throw new IOException("Invalid response.");}}return new JSONObject(out.toString("UTF-8"));}finally{c.disconnect();}}
 static CentralSession login(String base,String email,String password)throws Exception{JSONObject p=new JSONObject();p.put("email",email);p.put("password",password);p.put("platform","android");p.put("version",BuildConfig.VERSION_NAME);JSONObject r=call(base,"login",p,null);return new CentralSession(base,r.getString("token"),r.getJSONObject("user"));}
 static CentralSession resume(String base,String token)throws Exception{JSONObject user=call(base,"me",new JSONObject(),token).getJSONObject("user");if(user.optInt("enabled")!=1)throw new IOException("Account unavailable.");return new CentralSession(base,token,user);}
 void check()throws Exception{JSONObject u=call(base,"me",new JSONObject(),token).getJSONObject("user");if(u.getInt("id")!=id||!email.equals(u.getString("email"))||!"customer".equals(u.getString("role"))||u.optInt("enabled")!=1)throw new IOException("Account unavailable.");}
 void logout(){try{call(base,"logout",new JSONObject(),token);}catch(Exception ignored){}}
}
