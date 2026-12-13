package ua.veil;

import android.graphics.Bitmap;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AnalysisTest {
    private final MediaAnalysis tools=new MediaAnalysis(0xff000000,0xffffffff,0xffaa0000);

    @Test public void pcmSignalRoundTrip() throws Exception {
        Carrier.Wav voice;
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext()
                .getAssets().open("signal.wav")){
            voice=(Carrier.Wav)Carrier.load(in);
        }
        assertEquals(190400,voice.samples);
        Bitmap spectrum=tools.spectrum(voice);
        assertFalse(spectrum.sameAs(tools.waveform(voice)));
        Carrier.Wav copy=new Carrier.Wav(new ByteArrayInputStream(voice.data));
        assertTrue(tools.compare(voice,copy).text.contains("∞"));
        String message="Перевірка аудіозапису";
        char[] password="контрольний приклад".toCharArray();
        copy.embed(Envelope.seal(message,password));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        copy.save(out);
        Carrier restored=Carrier.load(new ByteArrayInputStream(out.toByteArray()));
        assertEquals(message,Envelope.open(restored.extract(),password));
        assertFalse(tools.compare(voice,restored).text.contains("∞"));
    }

    @Test public void rgbError() {
        Bitmap a=Bitmap.createBitmap(2,1,Bitmap.Config.ARGB_8888);
        a.eraseColor(0xff000000);
        Bitmap b=a.copy(Bitmap.Config.ARGB_8888,true);
        b.setPixel(1,0,0xff000001);
        MediaAnalysis.Diff diff=tools.compare(new Carrier.Png(a,false),new Carrier.Png(b,false));
        assertTrue(diff.text.contains("0.16666667"));
        assertEquals(0xffaa0000,diff.map.getPixel(1,0));
        assertEquals(0xff000000,diff.map.getPixel(0,0));
    }

    @Test public void resizeBeforeEncodingOnly() throws Exception {
        Bitmap large=Bitmap.createBitmap(4000,3200,Bitmap.Config.ARGB_8888);
        large.eraseColor(0xff332211);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        large.compress(Bitmap.CompressFormat.PNG,100,bytes);
        large.recycle();
        try {
            Carrier.load(new ByteArrayInputStream(bytes.toByteArray()));
            fail();
        } catch (IllegalArgumentException expected) { }
        Carrier.Png small=(Carrier.Png)Carrier.load(new ByteArrayInputStream(bytes.toByteArray()),true);
        assertTrue(small.resized);
        assertEquals(2000,small.image.getWidth());
        assertEquals(1600,small.image.getHeight());
    }
}
