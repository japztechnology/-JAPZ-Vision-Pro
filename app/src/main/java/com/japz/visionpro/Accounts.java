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
    boolean login(String email,String pass)throws Exception{
        if(!ready||android.os.SystemClock.elapsedRealtime()<retryAt)return false;
        JSONObject u=find(email(email));
        if(u!=null&&u.optBoolean("enabled")&&matches(u,pass)){current=u;failures=0;retryAt=0;return true;}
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
    void changePassword(String old,String nextPassword)throws Exception{
        if(current==null||!matches(current,old))throw new IllegalArgumentException("Current password is incorrect.");
        String email=current.getString("email");JSONArray next=new JSONArray(users.toString());
        for(int i=0;i<next.length();i++){JSONObject u=next.getJSONObject(i);if(u.optString("email").equals(email))setPassword(u,nextPassword);}
        persist(next);
    }
}
