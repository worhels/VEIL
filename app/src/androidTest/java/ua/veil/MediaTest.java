package ua.veil;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.nio.*;
import java.security.GeneralSecurityException;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaTest {
    private static final String TEXT = "Привіт, світе! 🔑";
    private static final char[] PASS = "тестове гасло".toCharArray();

    private byte[] roundTrip(byte[] original) throws Exception {
        Carrier file = Carrier.load(new ByteArrayInputStream(original));
        file.embed(Envelope.seal(TEXT,PASS));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        file.save(out);
        byte[] copy = out.toByteArray();
        Carrier restored = Carrier.load(new ByteArrayInputStream(copy));
        assertEquals(TEXT,Envelope.open(restored.extract(),PASS));
        return copy;
    }

    @Test public void png() throws Exception {
        Bitmap image = Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        image.eraseColor(0xff774466);
        image.setPixel(0,0,0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG,100,out);
        byte[] copy = roundTrip(out.toByteArray());
        Bitmap result = BitmapFactory.decodeByteArray(copy,0,copy.length);
        assertEquals(0,result.getPixel(0,0));
        for(int i=1;i<4096;i++)
            assertTrue((result.getPixel(i%64,i/64)^0xff774466) >>> 1 == 0);
    }

    @Test public void wav() throws Exception {
        ByteBuffer b = ByteBuffer.allocate(4140).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(4132).put("WAVEfmt ".getBytes()).putInt(16)
            .putShort((short)1).putShort((short)1).putInt(16000).putInt(32000)
            .putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(4096);
        while (b.hasRemaining()) b.putShort((short)(b.position()*27));
        byte[] copy = roundTrip(b.array());
        for(int i=0;i<copy.length;i++)
            assertTrue(Math.abs(copy[i]-b.get(i)) <= (i>=44 && i%2==0 ? 1 : 0));
    }

    @Test public void authentication() throws Exception {
        byte[] packet = Envelope.seal(TEXT,PASS);
        try { Envelope.open(packet,"wrong password".toCharArray()); fail(); }
        catch (GeneralSecurityException expected) { }
        packet[packet.length-1] ^= 1;
        try { Envelope.open(packet,PASS); fail(); }
        catch (GeneralSecurityException expected) { }
    }

    @Test(expected=IllegalArgumentException.class) public void truncatedWav() throws Exception {
        Carrier.load(new ByteArrayInputStream("RIFF".getBytes()));
    }

    @Test(expected=IllegalArgumentException.class) public void insufficientCapacity() throws Exception {
        Bitmap image = Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888);
        image.eraseColor(0xff223344);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG,100,out);
        Carrier.load(new ByteArrayInputStream(out.toByteArray())).embed(new byte[9]);
    }
}
