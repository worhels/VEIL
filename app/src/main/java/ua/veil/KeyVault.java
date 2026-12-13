package ua.veil;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.hpke.HPKE;

final class KeyVault {
    static final int PASSWORD=0, RECIPIENT=1, DEVICE=2;
    private static final String LOCAL="veil.device.v1", WRAP="veil.identity.v1";
    private static final byte[] INFO="VEIL/HPKE/1".getBytes(StandardCharsets.US_ASCII);
    private final SharedPreferences prefs;

    KeyVault(Context context) { prefs=context.getSharedPreferences("vault",Context.MODE_PRIVATE); }

    private static HPKE hpke() {
        return new HPKE(HPKE.mode_base,HPKE.kem_X25519_SHA256,HPKE.kdf_HKDF_SHA256,HPKE.aead_AES_GCM256);
    }

    private static synchronized SecretKey key(String alias,boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing=(SecretKey)store.getKey(alias,null);
        if(existing!=null) return existing;
        if(!create) throw new GeneralSecurityException();
        KeyGenerator generator=KeyGenerator.getInstance("AES","AndroidKeyStore");
        KeyGenParameterSpec.Builder spec=new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256);
        if(LOCAL.equals(alias)) spec.setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG|KeyProperties.AUTH_DEVICE_CREDENTIAL);
        generator.init(spec.build());
        return generator.generateKey();
    }

    static String encode(byte[] bytes) { return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    static byte[] decode(String value) { return Base64.getUrlDecoder().decode(value); }
    String mine() { return prefs.getString("public",""); }
    String peer() { return prefs.getString("peer",""); }
    void setPeer(String value) {
        if(!value.isEmpty()) {
            byte[] bytes=decode(value);
            if(bytes.length!=32 || !encode(bytes).equals(value)) throw new IllegalArgumentException();
            HPKE h=hpke();
            try { h.seal(h.deserializePublicKey(bytes),INFO,INFO,INFO,null,null,null); }
            catch(Exception e) { throw new IllegalArgumentException(); }
        }
        prefs.edit().putString("peer",value).apply();
    }

    static String fingerprint(String value) {
        if(value.isEmpty()) return "Не вибрано";
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(decode(value));
            StringBuilder id=new StringBuilder();
            for(int i=0;i<16;i++) {
                if(i>0 && i%2==0) id.append(' ');
                id.append(String.format(java.util.Locale.ROOT,"%02X",hash[i]));
            }
            return id.toString();
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    void createIdentity() throws Exception {
        synchronized(KeyVault.class) {
            if(!mine().isEmpty()) return;
            HPKE h=hpke();
            AsymmetricCipherKeyPair pair=h.generatePrivateKey();
            byte[] pub=h.serializePublicKey(pair.getPublic());
            byte[] raw=h.serializePrivateKey(pair.getPrivate());
            try {
                Cipher wrapper=Cipher.getInstance("AES/GCM/NoPadding");
                wrapper.init(Cipher.ENCRYPT_MODE,key(WRAP,true));
                wrapper.updateAAD(pub);
                if(!prefs.edit().putString("public",encode(pub)).putString("iv",encode(wrapper.getIV()))
                        .putString("wrapped",encode(wrapper.doFinal(raw))).commit()) throw new GeneralSecurityException();
            } finally { Arrays.fill(raw,(byte)0); }
        }
    }

    private AsymmetricCipherKeyPair identity(HPKE h) throws Exception {
        byte[] pub=decode(mine());
        Cipher wrapper=Cipher.getInstance("AES/GCM/NoPadding");
        wrapper.init(Cipher.DECRYPT_MODE,key(WRAP,false),new GCMParameterSpec(128,decode(prefs.getString("iv",""))));
        wrapper.updateAAD(pub);
        byte[] raw=wrapper.doFinal(decode(prefs.getString("wrapped","")));
        try { return h.deserializePrivateKey(raw,pub); }
        finally { Arrays.fill(raw,(byte)0); }
    }

    static Cipher localCipher(boolean encrypt,byte[] packet) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        if(encrypt) cipher.init(Cipher.ENCRYPT_MODE,key(LOCAL,true));
        else cipher.init(Cipher.DECRYPT_MODE,key(LOCAL,false),new GCMParameterSpec(128,packet,8,12));
        return cipher;
    }

    byte[] seal(int mode,String text,String recipient,Cipher cipher) throws Exception {
        byte[] plain=text.getBytes(StandardCharsets.UTF_8);
        try {
            int size=plain.length+(mode==DEVICE?36:56);
            if(plain.length==0 || size>Envelope.LIMIT+Envelope.OVERHEAD)
                throw new IllegalArgumentException("Текст задовгий або порожній.");
            ByteBuffer out=ByteBuffer.allocate(size).putInt(Envelope.VERSION+mode).putInt(size);
            if(mode==DEVICE) {
                out.put(cipher.getIV());
                cipher.updateAAD(out.array(),0,20);
                return out.put(cipher.doFinal(plain)).array();
            }
            HPKE h=hpke();
            byte[][] result=h.seal(h.deserializePublicKey(decode(recipient)),INFO,
                    Arrays.copyOf(out.array(),8),plain,null,null,null);
            return out.put(result[1]).put(result[0]).array();
        } finally { Arrays.fill(plain,(byte)0); }
    }

    String open(int mode,byte[] packet,Cipher cipher) throws Exception {
        byte[] plain;
        if(mode==DEVICE) {
            cipher.updateAAD(packet,0,20);
            plain=cipher.doFinal(packet,20,packet.length-20);
        } else {
            HPKE h=hpke();
            plain=h.open(Arrays.copyOfRange(packet,8,40),identity(h),INFO,Arrays.copyOf(packet,8),
                    Arrays.copyOfRange(packet,40,packet.length),null,null,null);
        }
        try { return new String(plain,StandardCharsets.UTF_8); }
        finally { Arrays.fill(plain,(byte)0); }
    }
}
