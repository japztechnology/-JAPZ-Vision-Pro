package com.japz.visionpro;

import android.content.Context;
import android.util.Base64;
import org.json.*;
import java.security.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.util.Locale;

final class Accounts {
    final Vault vault;
    JSONArray users;
    JSONObject current;
    boolean ready;
    int failures;
    long retryAt;
    Accounts(Context context){
        vault=new Vault(context,"accounts");
        try{
            users=new JSONArray(vault.load());
            int masters=0;
            for(int i=0;i<users.length();i++){
                JSONObject u=users.getJSONObject(i);
                if(u.getBoolean("master"))masters++;
                u.getString("email");u.getString("salt");u.getString("hash");
            }
            ready=users.length()==0||masters==1;
        }catch(Exception e){ready=false;users=new JSONArray();}
    }
    static String email(String value){return value.trim().toLowerCase(Locale.ROOT);}
    static boolean validEmail(String value){return value.length()<=254&&android.util.Patterns.EMAIL_ADDRESS.matcher(value).matches();}
    static boolean validPassword(String value){return value.length()>=8&&value.length()<=128;}
    static byte[] hash(String password,byte[] salt)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,210000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    static void setPassword(JSONObject u,String password)throws Exception{
        if(!validPassword(password))throw new IllegalArgumentException("Use 8–128 characters.");
        byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
        u.put("salt",Base64.encodeToString(salt,Base64.NO_WRAP));u.put("hash",Base64.encodeToString(hash(password,salt),Base64.NO_WRAP));
    }
    static boolean matches(JSONObject u,String password)throws Exception{
        if(!validPassword(password))return false;
        return MessageDigest.isEqual(hash(password,Base64.decode(u.getString("salt"),Base64.NO_WRAP)),Base64.decode(u.getString("hash"),Base64.NO_WRAP));
    }
    boolean master(){return current!=null&&current.optBoolean("master");}
    boolean allowed(String key){return current!=null&&(master()||current.optBoolean(key));}
    JSONObject find(String email){for(int i=0;i<users.length();i++){JSONObject u=users.optJSONObject(i);if(u!=null&&u.optString("email").equals(email))return u;}return null;}
    void persist(JSONArray next)throws Exception{vault.save(next.toString());String email=current==null?null:current.optString("email");users=next;current=email==null?null:find(email);}
    JSONObject create(String email,String name,String pass,boolean master)throws Exception{
        JSONObject u=new JSONObject();u.put("email",email);u.put("name",name);u.put("master",master);u.put("enabled",true);u.put("snapshot",false);u.put("ptz",false);setPassword(u,pass);return u;
    }
    void bootstrap(String email,String name,String pass)throws Exception{
        if(!ready||users.length()!=0)throw new SecurityException();
        email=email(email);if(!validEmail(email)||name.trim().isEmpty())throw new IllegalArgumentException("Enter a valid email and name.");
        JSONArray next=new JSONArray();next.put(create(email,name.trim(),pass,true));persist(next);current=find(email);
    }
    boolean login(String email,String pass,String otp)throws Exception{
        if(!ready||android.os.SystemClock.elapsedRealtime()<retryAt)return false;
        JSONObject u=find(email(email));
        if(u!=null&&u.optBoolean("enabled")&&matches(u,pass)){
            String secret=u.optString("totp","");
            if(secret.isEmpty()){current=u;failures=0;retryAt=0;return true;}
            long step=validStep(secret,otp,u.optLong("totpLast",-1));
            if(step>=0){JSONArray next=new JSONArray(users.toString());for(int i=0;i<next.length();i++){JSONObject v=next.getJSONObject(i);if(v.optString("email").equals(u.optString("email")))v.put("totpLast",step);}persist(next);current=find(u.optString("email"));failures=0;retryAt=0;return true;}
        }
        failures++;if(failures>=5){retryAt=android.os.SystemClock.elapsedRealtime()+30000;failures=0;}return false;
    }
    void add(String email,String name,String pass,boolean snapshot,boolean ptz)throws Exception{
        if(!master())throw new SecurityException();
        email=email(email);if(!validEmail(email)||name.trim().isEmpty()||find(email)!=null||users.length()>=100)throw new IllegalArgumentException("Enter a unique valid email and name (max 100 accounts).");
        JSONArray next=new JSONArray(users.toString());JSONObject u=create(email,name.trim(),pass,false);u.put("snapshot",snapshot);u.put("ptz",ptz);next.put(u);persist(next);
    }
    void modify(String email,boolean enabled,boolean snapshot,boolean ptz,String password,boolean remove)throws Exception{
        if(!master())throw new SecurityException();
        JSONObject target=find(email);if(target==null||target.optBoolean("master"))throw new SecurityException();
        JSONArray next=new JSONArray();for(int i=0;i<users.length();i++){
            JSONObject u=new JSONObject(users.getJSONObject(i).toString());
            if(u.optString("email").equals(email)){if(remove)continue;u.put("enabled",enabled);u.put("snapshot",snapshot);u.put("ptz",ptz);if(!password.isEmpty())setPassword(u,password);}
            next.put(u);
        }persist(next);
    }
    static boolean contains(JSONArray a,String id){if(a!=null)for(int i=0;i<a.length();i++)if(id.equals(a.optString(i)))return true;return false;}
    boolean canView(String id){return master()||current!=null&&current.optBoolean("enabled")&&contains(current.optJSONArray("shared"),id)&&contains(current.optJSONArray("accepted"),id);}
    void assign(String email,JSONArray ids)throws Exception{
        if(!master())throw new SecurityException();
        JSONObject target=find(email);if(target==null||target.optBoolean("master"))throw new SecurityException();
        JSONArray next=new JSONArray(users.toString());
        for(int i=0;i<next.length();i++){
            JSONObject u=next.getJSONObject(i);if(!email.equals(u.optString("email")))continue;
            JSONArray accepted=new JSONArray();for(int k=0;k<ids.length();k++){String id=ids.getString(k);if(contains(u.optJSONArray("accepted"),id))accepted.put(id);}
            u.put("shared",ids);u.put("accepted",accepted);
        }persist(next);
    }
    void accept(String id,boolean accept)throws Exception{
        if(current==null||master()||!contains(current.optJSONArray("shared"),id))throw new SecurityException();
        String email=current.optString("email");JSONArray next=new JSONArray(users.toString());
        for(int i=0;i<next.length();i++){JSONObject u=next.getJSONObject(i);if(!email.equals(u.optString("email")))continue;
            JSONArray previous=u.optJSONArray("accepted"),updated=new JSONArray();
            if(previous!=null)for(int k=0;k<previous.length();k++)if(!id.equals(previous.optString(k)))updated.put(previous.getString(k));
            if(accept)updated.put(id);u.put("accepted",updated);
        }persist(next);
    }
    void updateProfile(String name,String phone)throws Exception{
        if(current==null||name.trim().isEmpty()||name.length()>80||phone.length()>40)throw new IllegalArgumentException("Enter a valid name and optional phone number.");
        String email=current.optString("email");JSONArray next=new JSONArray(users.toString());
        for(int i=0;i<next.length();i++){JSONObject u=next.getJSONObject(i);if(email.equals(u.optString("email"))){u.put("name",name.trim());u.put("phone",phone.trim());}}
        persist(next);
    }

    static String newTotpSecret(){byte[] key=new byte[20];new SecureRandom().nextBytes(key);return Base64.encodeToString(key,Base64.NO_WRAP);}
    static String base32(String secret){
        final String chars="ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";byte[] data=Base64.decode(secret,Base64.NO_WRAP);StringBuilder result=new StringBuilder();int buffer=0,bits=0;
        for(byte x:data){buffer=(buffer<<8)|(x&255);bits+=8;while(bits>=5){bits-=5;result.append(chars.charAt((buffer>>bits)&31));}}
        if(bits>0)result.append(chars.charAt((buffer<<(5-bits))&31));return result.toString();
    }
    static long validStep(String secret,String code,long last)throws Exception{
        if(code==null||!code.matches("[0-9]{6}"))return -1;
        javax.crypto.Mac mac=javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec(Base64.decode(secret,Base64.NO_WRAP),"HmacSHA1"));
        long now=System.currentTimeMillis()/30000L;
        for(int delta=-1;delta<=1;delta++){long step=now+delta;if(step<=last||step<0)continue;byte[] digest=mac.doFinal(java.nio.ByteBuffer.allocate(8).putLong(step).array());int o=digest[digest.length-1]&15;int value=((digest[o]&127)<<24)|((digest[o+1]&255)<<16)|((digest[o+2]&255)<<8)|(digest[o+3]&255);String expected=String.format(Locale.ROOT,"%06d",value%1000000);if(MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII),code.getBytes(java.nio.charset.StandardCharsets.US_ASCII)))return step;}
        return -1;
    }
    void setTotp(String password,String secret,String code,boolean enable)throws Exception{
        if(current==null||!matches(current,password))throw new IllegalArgumentException("Current password is incorrect.");
        String existing=current.optString("totp","");if(enable&&!existing.isEmpty()||!enable&&existing.isEmpty())throw new IllegalArgumentException("Refresh your security settings.");
        String check=enable?secret:existing;long step=validStep(check,code,enable?-1:current.optLong("totpLast",-1));if(step<0)throw new IllegalArgumentException("Invalid or already-used code. Use the next code from your authenticator.");
        String email=current.optString("email");JSONArray next=new JSONArray(users.toString());for(int i=0;i<next.length();i++){JSONObject u=next.getJSONObject(i);if(email.equals(u.optString("email"))){if(enable){u.put("totp",secret);u.put("totpLast",step);}else{u.remove("totp");u.remove("totpLast");}}}persist(next);
    }

    void changePassword(String old,String nextPassword)throws Exception{
        if(current==null||!matches(current,old))throw new IllegalArgumentException("Current password is incorrect.");
        String email=current.getString("email");JSONArray next=new JSONArray(users.toString());
        for(int i=0;i<next.length();i++){JSONObject u=next.getJSONObject(i);if(u.optString("email").equals(email))setPassword(u,nextPassword);}
        persist(next);
    }
}
