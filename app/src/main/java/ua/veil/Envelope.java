package ua.veil;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

final class Envelope {
    static final int VERSION = 0x56454C01;
    static final int HEADER = 36;
    static final int OVERHEAD = HEADER + 16;
    static final int LIMIT = 16384;

    static int size(byte[] header) {
        ByteBuffer data = ByteBuffer.wrap(header);
        int version = data.getInt();
        int length = data.getInt();
        int overhead = version == VERSION ? OVERHEAD : version == VERSION+1 ? 56 : 36;
        if (version < VERSION || version > VERSION+2 || length <= overhead || length > LIMIT + OVERHEAD)
            throw new IllegalArgumentException("Повідомлення VEIL не знайдено або пошкоджено.");
        return length;
    }

    static byte[] seal(String message, char[] password) throws GeneralSecurityException {
        byte[] plain = message.getBytes(StandardCharsets.UTF_8);
        if (plain.length == 0 || plain.length > LIMIT)
            throw new IllegalArgumentException("Введіть від 1 до 16 384 байтів тексту.");
        byte[] header = new byte[HEADER];
        new SecureRandom().nextBytes(header);
        int length = plain.length + OVERHEAD;
        ByteBuffer.wrap(header).putInt(VERSION).putInt(length);
        try {
            return ByteBuffer.allocate(length).put(header)
                .put(crypt(Cipher.ENCRYPT_MODE, header, password, plain)).array();
        } finally {
            Arrays.fill(plain, (byte)0);
        }
    }

    static String open(byte[] data, char[] password) throws GeneralSecurityException {
        byte[] plain = crypt(Cipher.DECRYPT_MODE, Arrays.copyOf(data, HEADER), password,
                Arrays.copyOfRange(data, HEADER, data.length));
        try {
            return new String(plain, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(plain, (byte)0);
        }
    }

    private static byte[] crypt(int mode, byte[] header, char[] password, byte[] input)
            throws GeneralSecurityException {
        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withSalt(Arrays.copyOfRange(header, 8, 24)).withMemoryAsKB(19456)
            .withIterations(2).withParallelism(1).build());
        byte[] key = new byte[32];
        try {
            generator.generateBytes(password, key);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key,"AES"), new GCMParameterSpec(128, header, 24, 12));
            cipher.updateAAD(header);
            return cipher.doFinal(input);
        } finally {
            Arrays.fill(key, (byte)0);
        }
    }
}
