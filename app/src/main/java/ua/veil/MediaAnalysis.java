package ua.veil;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import java.util.Locale;
import static java.lang.Math.*;

final class MediaAnalysis {
    private static final int WIDTH=540, HEIGHT=128;
    final int base, ink, accent;
    MediaAnalysis(int base,int ink,int accent) {
        this.base=base;
        this.ink=ink;
        this.accent=accent;
    }

    static String describe(Carrier file) {
        if (file instanceof Carrier.Png) {
            Bitmap b=((Carrier.Png)file).image;
            return "PNG   /   "+b.getWidth()+" × "+b.getHeight()+" px";
        }
        Carrier.Wav a=(Carrier.Wav)file;
        return String.format(Locale.ROOT,"PCM 16   /   %d Гц   /   %d кан.   /   %.2f с",
                a.rate,a.channels,(double)a.samples/a.channels/a.rate);
    }

    Bitmap waveform(Carrier.Wav a) {
        Bitmap b=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        b.eraseColor(base);
        Canvas c=new Canvas(b);
        Paint p=new Paint();
        p.setColor(ink);
        int frames=a.samples/a.channels;
        for(int x=0;x<WIDTH;x++){
            int low=0,high=0;
            int end=(int)((long)(x+1)*frames/WIDTH);
            for(int i=(int)((long)x*frames/WIDTH);i<end;i++){
                int v=a.sample(i*a.channels);
                low=min(low,v);
                high=max(high,v);
            }
            c.drawLine(x,63-high/512f,x,64-low/512f,p);
        }
        return b;
    }

    Bitmap spectrum(Carrier.Wav a) {
        Bitmap b=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        int n=2*HEIGHT;
        android.animation.ArgbEvaluator colors=new android.animation.ArgbEvaluator();
        int frames=a.samples/a.channels;
        double[] real=new double[n],imag=new double[n];
        for(int x=0;x<WIDTH;x++){
            int start=(int)((long)x*max(0,frames-n)/(WIDTH-1));
            for(int i=0;i<n;i++){
                int index=Integer.reverse(i)>>>Integer.numberOfLeadingZeros(n-1);
                double hann=.5-.5*cos(2*PI*i/(n-1));
                real[index]=start+i<frames ? a.sample((start+i)*a.channels)*hann/32768 : 0;
                imag[index]=0;
            }
            for(int size=2;size<=n;size*=2){
                for(int k=0;k<size/2;k++){
                    double co=cos(-2*PI*k/size),si=sin(-2*PI*k/size);
                    for(int i=k;i<n;i+=size){
                        int j=i+size/2;
                        double r=real[j]*co-imag[j]*si, v=real[j]*si+imag[j]*co;
                        real[j]=real[i]-r;
                        imag[j]=imag[i]-v;
                        real[i]+=r;
                        imag[i]+=v;
                    }
                }
            }
            for(int y=0;y<HEIGHT;y++){
                double db=20*log10(max(1e-6,hypot(real[y],imag[y])/(n/4.)));
                float t=(float)max(0,min(1,1+db/90));
                int color=(int)colors.evaluate(
                        t<.65f?t/.65f:(t-.65f)/.35f,t<.65f?base:accent,t<.65f?accent:ink);
                b.setPixel(x,HEIGHT-y-1,color);
            }
        }
        return b;
    }

    static final class Diff {
        final String text;
        final Bitmap map;
        Diff(String text,Bitmap map) { this.text=text; this.map=map; }
    }

    Diff compare(Carrier a,Carrier b) {
        if(a instanceof Carrier.Png && b instanceof Carrier.Png)
            return pixels(((Carrier.Png)a).image,((Carrier.Png)b).image);
        if(!(a instanceof Carrier.Wav && b instanceof Carrier.Wav))
            throw new IllegalArgumentException("Виберіть два файли одного формату.");
        Carrier.Wav first=(Carrier.Wav)a,second=(Carrier.Wav)b;
        if(first.channels!=second.channels || first.rate!=second.rate || first.samples!=second.samples)
            throw new IllegalArgumentException("Тривалість, частота й кількість каналів мають збігатися.");
        double signal=0,noise=0;
        int changed=0;
        for(int i=0;i<first.samples;i++){
            double v=first.sample(i), d=v-second.sample(i);
            signal+=v*v;
            noise+=d*d;
            if(d!=0) changed++;
        }
        String ratio=signal==0?"невизначено":db(signal,noise);
        return new Diff("Змінено відліків: "+changed+" / "+first.samples+"\nSNR: "+ratio,null);
    }

    private static String db(double power,double noise) {
        return noise==0?"∞ дБ":String.format(Locale.ROOT,"%.2f дБ",10*log10(power/noise));
    }

    private Diff pixels(Bitmap a,Bitmap b) {
        int w=a.getWidth(),h=a.getHeight();
        if(w!=b.getWidth() || h!=b.getHeight())
            throw new IllegalArgumentException("Розміри зображень мають збігатися.");
        int scale=max(1,(max(w,h)+899)/900);
        Bitmap map=Bitmap.createBitmap((w+scale-1)/scale,(h+scale-1)/scale,Bitmap.Config.ARGB_8888);
        map.eraseColor(base);
        int[] left=new int[w],right=new int[w],row=new int[map.getWidth()];
        long error=0;
        int changed=0;
        for(int y=0;y<h;y++){
            a.getPixels(left,0,w,0,y,w,1);
            b.getPixels(right,0,w,0,y,w,1);
            if(y%scale==0) java.util.Arrays.fill(row,base);
            for(int x=0;x<w;x++){
                if(((left[x]^right[x])&0xffffff)==0) continue;
                changed++;
                row[x/scale]=accent;
                for(int shift=0;shift<24;shift+=8){
                    int delta=((left[x]>>shift)&255)-((right[x]>>shift)&255);
                    error+=delta*delta;
                }
            }
            if((y+1)%scale==0 || y==h-1) map.setPixels(row,0,row.length,0,y/scale,row.length,1);
        }
        double mse=error/(3.0*w*h);
        return new Diff(String.format(Locale.ROOT,"Змінено пікселів RGB: %d / %d\nMSE: %.8f    ·    PSNR: %s",
                changed,w*h,mse,db(65025,mse)),map);
    }
}
