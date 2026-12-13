package ua.veil;

import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.View;
import static java.lang.Math.*;

public final class Wave extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path thread = new Path();

    public Wave(Context context, AttributeSet attrs) {
        super(context, attrs);
        pen.setStyle(Paint.Style.STROKE);
    }

    @Override protected void onMeasure(int width, int height) {
        int w = MeasureSpec.getSize(width);
        setMeasuredDimension(w, min((int)(w * .69), getResources().getDisplayMetrics().heightPixels / 3));
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        pen.setStrokeWidth(w * .00085f);
        pen.setColor(0x32c59280);
        for (int i = 0; i < 12; i++) {
            canvas.drawOval(w*.13f, h*.08f+i*h*.024f, w*.88f, h*.92f-i*h*.024f, pen);
        }
        for (int layer = 0; layer < 2; layer++) {
            boolean red = layer == 1;
            pen.setShader(new LinearGradient(0,h,w,0,
                new int[]{0x00463138,red?0xffe98292:0xffdbbca5,
                        red?0xffad3c53:0xffffedda,red?0xfff78a97:0xffaa8878,0x00463138},
                null,Shader.TileMode.CLAMP));
            for (int j = 0; j <= 150; j++) {
                double t = j / 150.;
                pen.setAlpha((int)(35+80*pow(cos(t*7),4)));
                thread.rewind();
                for (int i = 0; i <= 200; i++) {
                    double x = i / 200.;
                    double y = (red?.83:.55) - .45*x + .24*(t-.5)
                        + .13*sin(x*7.3+t*4+layer*2) + .065*cos(x*11-t*3+layer)
                        + .04*sin(x*17+t*5);
                    if (i == 0) thread.moveTo(0,(float)y*h);
                    else thread.lineTo((float)x*w,(float)y*h);
                }
                canvas.drawPath(thread,pen);
            }
        }
        pen.setShader(null);
    }
}
