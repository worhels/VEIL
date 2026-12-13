package ua.veil;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

public final class AnalysisActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout content,results;
    private Button compare;
    private TextView status;
    private Carrier original;
    private MediaAnalysis analysis;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left+dp(20),b.top,b.right+dp(20),b.bottom);
            return insets;
        });
        analysis=new MediaAnalysis(getColor(R.color.panel),getColor(R.color.bone),getColor(R.color.rose));
        TextView back=label(content,"←    V E I L    /    АНАЛІЗ",16,R.color.rose);
        back.setMinHeight(dp(52));
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setOnClickListener(v->finish());
        label(content,"Аналіз медіа",32,R.color.bone).setTypeface(Typeface.SERIF);
        status=label(content,"Читання файлу…",15,R.color.muted);
        load(getIntent().getData(),false);
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

    private TextView label(LinearLayout parent,String text,int size,int color) {
        TextView view=new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(getColor(color));
        view.setPadding(0,dp(9),0,dp(9));
        parent.addView(view,-1,-2);
        return view;
    }

    private void chart(LinearLayout parent,Bitmap image,int height) {
        ImageView view=new ImageView(this);
        view.setScaleType(height==220?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.FIT_XY);
        view.setImageBitmap(image);
        parent.addView(view,-1,dp(height));
    }

    private void load(Uri uri,boolean second) {
        if(second) {
            results.removeAllViews();
            compare.setEnabled(false);
            status.setText("Порівняння…");
        }
        worker.execute(()->{
            try {
                Carrier file;
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    file=Carrier.load(in,!second);
                }
                MediaAnalysis.Diff diff=second?analysis.compare(original,file):null;
                Bitmap preview,spectrum=null;
                if(file instanceof Carrier.Png){
                    Bitmap b=((Carrier.Png)file).image;
                    float ratio=Math.min(1,900f/Math.max(b.getWidth(),b.getHeight()));
                    preview=Bitmap.createScaledBitmap(b,Math.max(1,Math.round(b.getWidth()*ratio)),
                            Math.max(1,Math.round(b.getHeight()*ratio)),true);
                } else {
                    preview=analysis.waveform((Carrier.Wav)file);
                    spectrum=analysis.spectrum((Carrier.Wav)file);
                }
                Bitmap heat=spectrum;
                runOnUiThread(()->{
                    if(!isDestroyed() && !isFinishing()) render(file,preview,heat,diff);
                });
            } catch(IOException|RuntimeException e) {
                runOnUiThread(()->{
                    status.setText(e instanceof IllegalArgumentException ? e.getMessage() : "Не вдалося прочитати файл.");
                    if(compare!=null) compare.setEnabled(true);
                });
            }
        });
    }

    private void render(Carrier file,Bitmap preview,Bitmap heat,MediaAnalysis.Diff diff) {
        boolean first=diff==null;
        if(first) original=file;
        status.setText(MediaAnalysis.describe(original)+(original instanceof Carrier.Png && ((Carrier.Png)original).resized
                ?" · зменшена копія":""));
        LinearLayout parent=first?content:results;
        if(!first) {
            compare.setEnabled(true);
            label(parent,diff.text,17,R.color.rose);
            label(parent,"ДРУГИЙ ФАЙЛ",12,R.color.muted);
        }
        if(heat==null) {
            chart(parent,preview,220);
            if(!first){
                label(parent,"Карта змін  ·  рожевим позначено відмінності",14,R.color.muted);
                chart(parent,diff.map,220);
                showDetail(parent,diff.map);
            }
        } else {
            Carrier.Wav wav=(Carrier.Wav)file;
            label(parent,"Амплітуда  /  канал 1",15,R.color.bone);
            chart(parent,preview,96);
            label(parent,"Спектрограма  /  канал 1  ·  0–"+wav.rate/2+" Гц",15,R.color.bone);
            chart(parent,heat,145);
            label(parent,"Час →     ·     Світліше — сильніший сигнал",13,R.color.muted);
        }
        if(first){
            compare=new Button(this);
            compare.setText("Порівняти з іншим файлом");
            compare.setAllCaps(false);
            compare.setBackgroundResource(R.drawable.wine);
            compare.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(heat==null?"image/png":"audio/*"),1));
            content.addView(compare,-1,dp(56));
            results=new LinearLayout(this);
            results.setOrientation(LinearLayout.VERTICAL);
            content.addView(results,-1,-2);
            String copy=getIntent().getStringExtra("copy");
            if(copy!=null) load(Uri.parse(copy),true);
        } else {
            content.post(()->((ScrollView)content.getParent()).smoothScrollTo(0,compare.getTop()));
        }
    }

    private void showDetail(LinearLayout parent,Bitmap map) {
        int width=Math.min(72,map.getWidth()),height=Math.min(12,map.getHeight());
        int base=getColor(R.color.panel);
        for(int y=0;y<map.getHeight();y++) {
            for(int x=0;x<map.getWidth();x++) {
                if(map.getPixel(x,y)==base) continue;
                int left=Math.min(x,map.getWidth()-width),top=Math.min(y,map.getHeight()-height);
                label(parent,"Фрагмент карти  ·  "+width+" × "+height+"  ·  без згладжування",13,R.color.muted);
                Bitmap crop=Bitmap.createBitmap(map,left,top,width,height);
                Bitmap zoom=Bitmap.createScaledBitmap(crop,width*10,height*10,false);
                chart(parent,zoom,60);
                return;
            }
        }
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if(result==RESULT_OK && data!=null && data.getData()!=null && original!=null) load(data.getData(),true);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
