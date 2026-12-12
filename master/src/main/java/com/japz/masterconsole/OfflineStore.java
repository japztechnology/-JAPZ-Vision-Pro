package com.japz.masterconsole;
import android.content.*;import android.util.Base64;import org.json.*;import java.security.*;import java.util.*;import javax.crypto.SecretKeyFactory;import javax.crypto.spec.PBEKeySpec;
final class OfflineStore{
 static final SecureRandom R=new SecureRandom();static final Map<String,Session> S=new HashMap<>();static int fails,ownerFails;static long retry,ownerRetry;
 final android.content.SharedPreferences p;
 OfflineStore(Context c){p=c.getSharedPreferences("master_local_workspace_v1",0);}
 static String mail(String s){return s.trim().toLowerCase(Locale.ROOT);}
 static boolean valid(String s){return s.length()<=254&&android.util.Patterns.EMAIL_ADDRESS.matcher(s).matches();}
 static String random(){byte[] b=new byte[32];R.nextBytes(b);StringBuilder t=new StringBuilder();for(byte x:b)t.append(String.format(Locale.ROOT,"%02x",x&255));return t.toString();}
 static String hash(String pw,byte[] salt)throws Exception{PBEKeySpec spec=new PBEKeySpec(pw.toCharArray(),salt,210000,256);try{return Base64.encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),Base64.NO_WRAP);}finally{spec.clearPassword();}}
 static void password(JSONObject u,String pw,int min)throws Exception{if(pw.length()<min||pw.length()>128)throw new IllegalArgumentException("Use "+min+"–128 characters.");byte[] b=new byte[16];R.nextBytes(b);u.put("salt",Base64.encodeToString(b,Base64.NO_WRAP));u.put("hash",hash(pw,b));}
 static boolean matches(JSONObject u,String pw)throws Exception{return pw.length()>=8&&pw.length()<=128&&MessageDigest.isEqual(u.getString("hash").getBytes(java.nio.charset.StandardCharsets.US_ASCII),hash(pw,Base64.decode(u.getString("salt"),Base64.NO_WRAP)).getBytes(java.nio.charset.StandardCharsets.US_ASCII));}
 boolean configured(){return p.contains("owner");}
 JSONObject owner()throws Exception{return new JSONObject(p.getString("owner","{}"));}
 JSONArray rows()throws Exception{return new JSONArray(p.getString("customers","[]"));}
 void save(JSONArray a)throws Exception{if(!p.edit().putString("customers",a.toString()).commit())throw new IllegalStateException("Storage unavailable.");}
 void createOwner(String em,String pw)throws Exception{synchronized(OfflineStore.class){if(configured())throw new SecurityException("Owner already configured.");em=mail(em);if(!valid(em))throw new IllegalArgumentException("Enter a valid email.");JSONObject o=new JSONObject();o.put("email",em);password(o,pw,12);if(!p.edit().putString("owner",o.toString()).commit())throw new IllegalStateException("Storage unavailable.");}}
 boolean ownerLogin(String em,String pw)throws Exception{synchronized(OfflineStore.class){long now=android.os.SystemClock.elapsedRealtime();if(now<ownerRetry)return false;JSONObject o=owner();boolean ok=mail(em).equals(o.optString("email"))&&matches(o,pw);if(ok){ownerFails=0;return true;}if(++ownerFails>=5){ownerFails=0;ownerRetry=now+30000;}return false;}}
 JSONObject find(JSONArray a,String em){for(int i=0;i<a.length();i++){JSONObject u=a.optJSONObject(i);if(u!=null&&em.equals(u.optString("email")))return u;}return null;}
 JSONObject byId(JSONArray a,int id){for(int i=0;i<a.length();i++){JSONObject u=a.optJSONObject(i);if(u!=null&&id==u.optInt("id"))return u;}return null;}
 JSONObject safe(JSONObject u)throws Exception{JSONObject n=new JSONObject();for(String k:new String[]{"id","email","name","enabled","last_login","app_version"})n.put(k,u.opt(k));n.put("role","customer");n.put("verified",0);n.put("expires_at",0);return n;}
 void create(String em,String name,String pw)throws Exception{synchronized(OfflineStore.class){if(!configured())throw new IllegalStateException("Set up the offline Master first.");em=mail(em);name=name.trim();JSONArray a=rows();if(!valid(em)||em.equals(owner().optString("email"))||name.isEmpty()||name.length()>100||a.length()>=100||find(a,em)!=null)throw new IllegalArgumentException("Use a unique customer email and name.");JSONObject u=new JSONObject();int id;do{id=1+R.nextInt(Integer.MAX_VALUE-1);}while(byId(a,id)!=null);u.put("id",id);u.put("email",em);u.put("name",name);u.put("enabled",1);u.put("last_login",0);u.put("app_version","");password(u,pw,8);a.put(u);save(a);}}
 void rename(int id,String name)throws Exception{synchronized(OfflineStore.class){name=name.trim();if(name.isEmpty()||name.length()>100)throw new IllegalArgumentException("Enter a name of 1–100 characters.");JSONArray a=rows();JSONObject u=byId(a,id);if(u==null)throw new IllegalArgumentException("Customer not found.");u.put("name",name);save(a);}}
 void change(int id,Boolean enabled,String pw)throws Exception{synchronized(OfflineStore.class){JSONArray a=rows();JSONObject u=byId(a,id);if(u==null)throw new IllegalArgumentException("Customer not found.");if(enabled!=null)u.put("enabled",enabled?1:0);if(pw!=null)password(u,pw,8);save(a);S.entrySet().removeIf(e->e.getValue().id==id);}}
 static final class Session{final int id;final long expires;Session(int id){this.id=id;expires=android.os.SystemClock.elapsedRealtime()+86400000L;}}
 JSONObject call(String action,JSONObject data,String token)throws Exception{synchronized(OfflineStore.class){
 if(!configured())throw new IllegalStateException("Open offline Master Console and create its owner account first.");
 if("register".equals(action)){create(data.optString("email"),data.optString("name"),data.optString("password"));return new JSONObject().put("message","Local test account created. Sign in with the same email and password.");}
 if("login".equals(action)){long now=android.os.SystemClock.elapsedRealtime();if(now<retry)throw new IllegalStateException("Too many attempts. Try again in 30 seconds.");JSONArray a=rows();JSONObject u=find(a,mail(data.optString("email")));if(u==null||u.optInt("enabled")!=1||!matches(u,data.optString("password"))){if(++fails>=5){fails=0;retry=now+30000;}throw new SecurityException("Sign-in failed. Check password or ask the offline Master.");}fails=0;u.put("last_login",System.currentTimeMillis());u.put("app_version","12.0 TEST");save(a);S.entrySet().removeIf(e->e.getValue().expires<now||e.getValue().id==u.optInt("id"));String raw=random();S.put(raw,new Session(u.getInt("id")));return new JSONObject().put("token",raw).put("user",safe(u));}
 Session t=S.get(token);if(t==null||t.expires<android.os.SystemClock.elapsedRealtime())throw new SecurityException("Local session expired.");JSONObject u=byId(rows(),t.id);if(u==null||u.optInt("enabled")!=1)throw new SecurityException("Account disabled.");
 if("logout".equals(action)){S.remove(token);return new JSONObject().put("ok",true);}
 if("me".equals(action))return new JSONObject().put("user",safe(u)).put("membership_active",false).put("payments_enabled",false);
 throw new IllegalArgumentException("Unavailable in offline test edition.");
 }}
}
