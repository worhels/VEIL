package ua.veil;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

abstract class Carrier {
    abstract int bits();
    abstract int read(int index);
    abstract void write(int index, int bit);
    abstract void save(OutputStream out) throws IOException;
    abstract String extension();

    static Carrier load(InputStream input) throws IOException {
        return load(input, false);
    }

    static Carrier load(InputStream input, boolean resize) throws IOException {
        if (input == null) throw new IOException();
        BufferedInputStream in = new BufferedInputStream(input);
        in.mark(65536);
        int first = in.read();
        in.reset();
        if (first == 'R') return new Wav(in);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(in, null, options);
        if (!"image/png".equals(options.outMimeType) || options.outWidth <= 0 || options.outHeight <= 0
                || (!resize && (long)options.outWidth * options.outHeight > 12_500_000))
            throw new IllegalArgumentException("Виберіть PNG до 12,5 Мп або WAV PCM 16 біт.");
        options.inSampleSize = 1;
        long pixels = (long)options.outWidth * options.outHeight;
        if (pixels > 500_000_000L || options.outWidth > 100_000 || options.outHeight > 100_000)
            throw new IllegalArgumentException("Завеликі розміри зображення.");
        while (pixels > 12_500_000L * options.inSampleSize * options.inSampleSize)
            options.inSampleSize *= 2;
        in.reset();
        options.inJustDecodeBounds = false;
        options.inMutable = true;
        Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
        if (bitmap == null) throw new IOException();
        boolean resized=options.inSampleSize>1;
        if (resize && (long)bitmap.getWidth()*bitmap.getHeight()>3_900_000) {
            SizeCounter counter=new SizeCounter();
            if (!bitmap.compress(Bitmap.CompressFormat.PNG,100,counter)) throw new IOException();
            if (counter.length > BridgeServer.LIMIT-512*1024) {
                double ratio=Math.sqrt(3_900_000.0/(bitmap.getWidth()*bitmap.getHeight()));
                Bitmap scaled=Bitmap.createScaledBitmap(bitmap,Math.max(1,(int)(bitmap.getWidth()*ratio)),
                        Math.max(1,(int)(bitmap.getHeight()*ratio)),true);
                if (scaled!=bitmap) bitmap.recycle();
                bitmap=scaled.isMutable()?scaled:scaled.copy(Bitmap.Config.ARGB_8888,true);
                if (bitmap!=scaled) scaled.recycle();
                resized=true;
            }
        }
        return new Png(bitmap,resized);
    }

    private static final class SizeCounter extends OutputStream {
        long length;
        @Override public void write(int value) { length++; }
        @Override public void write(byte[] bytes,int offset,int count) { length+=count; }
    }

    int capacity() { return Math.min(Envelope.LIMIT, bits()/8 - Envelope.OVERHEAD); }

    void embed(byte[] data) {
        if (data.length > bits()/8)
            throw new IllegalArgumentException("Замало місця. Доступно байтів: " + Math.max(0,capacity()));
        for (int i=0; i<data.length*8; i++) write(i, (data[i/8] >>> (i%8)) & 1);
    }

    byte[] extract() {
        int length = Envelope.size(bytes(Envelope.HEADER));
        return bytes(length);
    }

    private byte[] bytes(int count) {
        if (count > bits()/8) throw new IllegalArgumentException("Файл замалий або пошкоджений.");
        byte[] result = new byte[count];
        for (int i=0; i<count*8; i++) result[i/8] |= (read(i)&1) << (i%8);
        return result;
    }

    static final class Png extends Carrier {
        final Bitmap image;
        final int[] positions = new int[(Envelope.LIMIT + Envelope.OVERHEAD)*8];
        int count;

        final boolean resized;
        Png(Bitmap image, boolean resized) {
            this.resized = resized;
            this.image = image;
            int width = image.getWidth();
            int[] row = new int[width];
            for (int y=0; y<image.getHeight() && count<positions.length; y++) {
                image.getPixels(row,0,width,0,y,width,1);
                for (int x=0; x<width && count<positions.length; x++)
                    if ((row[x] >>> 24) == 255) positions[count++] = y*width+x;
            }
        }
        int bits() { return count; }
        int read(int i) {
            int w = image.getWidth();
            return image.getPixel(positions[i]%w,positions[i]/w);
        }
        void write(int i, int bit) {
            int w = image.getWidth();
            image.setPixel(positions[i]%w,positions[i]/w,(read(i)&~1)|bit);
        }
        String extension() { return "png"; }
        void save(OutputStream out) throws IOException {
            if (!image.compress(Bitmap.CompressFormat.PNG,100,out)) throw new IOException();
        }
    }

    static final class Wav extends Carrier {
        final byte[] data;
        int start, samples, channels, rate;
        int sample(int index) {
            int p = start + 2 * index;
            return (data[p] & 255) | (data[p+1] << 8);
        }
        Wav(InputStream in) throws IOException {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] block = new byte[8192];
            for (int n; (n=in.read(block))!=-1;) {
                if (buffer.size()+n > 16*1024*1024) throw new IllegalArgumentException("Ліміт WAV — 16 МіБ.");
                buffer.write(block,0,n);
            }
            data = buffer.toByteArray();
            ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            boolean pcm = false;
            if (data.length >= 44 && b.getInt(0)==0x46464952 && b.getInt(8)==0x45564157
                    && b.getInt(4)==data.length-8) {
                for (int p=12; p<=data.length-8;) {
                    int n=b.getInt(p+4);
                    if (n<0 || n>data.length-p-8) break;
                    if (b.getInt(p)==0x20746d66 && n>=16) {
                        channels = b.getShort(p+10);
                        rate = b.getInt(p+12);
                        pcm = b.getShort(p+8)==1 && b.getShort(p+22)==16
                                && channels>0 && channels<=8 && rate>0 && rate<=384000
                                && b.getShort(p+20)==channels*2;
                    }
                    if (b.getInt(p)==0x61746164 && pcm && n>0 && n%(2*channels)==0) {
                        start=p+8;
                        samples=n/2;
                        return;
                    }
                    p+=8+n+(n&1);
                }
            }
            throw new IllegalArgumentException("Потрібен WAV PCM 16 біт без стиснення.");
        }
        int bits() { return samples; }
        int read(int i) { return data[start+i*2]; }
        void write(int i,int bit) { data[start+i*2]=(byte)((read(i)&~1)|bit); }
        String extension() { return "wav"; }
        void save(OutputStream out) throws IOException { out.write(data); }
    }
}
