package com.japz.visionpro;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;

final class Vault {
    private static final String ALIAS = "japz_vision_devices_v1";
    private final Context context;
    private final String slot;
    Vault(Context c) { this(c,"devices"); }
    Vault(Context c,String slot) { context = c; if(!(c instanceof MainActivity))throw new IllegalStateException("Camera workspace required");String scope=((MainActivity)c).storageScope();if(scope==null)throw new IllegalStateException("Central account required");this.slot=scope.isEmpty()?slot:scope+"_"+slot; }
    // Migration only: no write path to the old unscoped vault.
    private Vault(Context c,String slot,boolean legacy){context=c;this.slot=slot;if(!legacy||!(c instanceof MainActivity)||((MainActivity)c).storageScope()==null||!("devices".equals(slot)||"accounts".equals(slot)))throw new SecurityException("Online workspace required");}
    static boolean legacyPresent(Context c){return c.getSharedPreferences("vault",0).contains("accounts")&&c.getSharedPreferences("vault",0).contains("devices");}
    static String readLegacy(MainActivity c,String slot)throws Exception{return new Vault(c,slot,true).load();}
    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            return kg.generateKey();
        }
        return (SecretKey) ks.getKey(ALIAS, null);
    }
    String load() throws Exception {
        String stored = context.getSharedPreferences("vault", 0).getString(slot, null);
        if (stored == null) return "[]";
        String[] parts = stored.split(":", 2);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }
    void save(String data) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key());
        String value = Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(data.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        if (!context.getSharedPreferences("vault", 0).edit().putString(slot, value).commit()) throw new Exception("Storage unavailable");
    }
}
