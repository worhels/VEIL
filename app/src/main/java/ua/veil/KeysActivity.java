package ua.veil;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.*;
import java.io.*;
import java.util.concurrent.*;

public final class KeysActivity extends Activity {
    private static final String PREFIX="VEIL:X25519:";
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private KeyVault vault;
    private LinearLayout column;
    private TextView identity,peer;
    private ImageView qr;
    private Bitmap code;

    private TextView label(String text,int size) {
        TextView view=new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setPadding(0,dp(9),0,dp(9));
        column.addView(view,-1,-2);
        return view;
    }
    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density*n); }
    private void button(String title,Runnable task) {
        Button b=new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setBackgroundResource(R.drawable.panel);
        b.setOnClickListener(v->task.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52));
        lp.topMargin=dp(9);
        column.addView(b,lp);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        vault=new KeyVault(this);
        ScrollView root=new ScrollView(this);
        column=new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column);
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v,i)->{
            Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left+dp(20),b.top+dp(10),b.right+dp(20),b.bottom+dp(18));
            return i;
        });
        label("←    V E I L    /    КЛЮЧІ",17).setOnClickListener(v->finish());
        label("Мій відкритий ключ",27).setTypeface(Typeface.SERIF);
        qr=new ImageView(this);
        column.addView(qr,-1,dp(185));
        identity=label("Створення ключа…",15);
        button("Зберегти QR-код",()->{
            if(code!=null) startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("image/png").putExtra(Intent.EXTRA_TITLE,"VEIL-public.png"),1);
        });
        label("Передайте цей QR-код відправнику. Видалення застосунку знищить доступ до ваших приватних ключів.",14)
                .setTextColor(getColor(R.color.muted));
        label("Одержувач",25).setTypeface(Typeface.SERIF);
        peer=label(KeyVault.fingerprint(vault.peer()),15);
        peer.setTextColor(getColor(R.color.rose));
        button("Імпортувати QR із зображення",()->startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*"),2));
        button("Вибрати власний ключ",()->confirm(vault.mine()));
        button("Забути одержувача",()->select(""));
        io.execute(()->{
            try {
                vault.createIdentity();
                BitMatrix matrix=new QRCodeWriter().encode(PREFIX+vault.mine(),BarcodeFormat.QR_CODE,640,640);
                Bitmap image=Bitmap.createBitmap(640,640,Bitmap.Config.ARGB_8888);
                int dark=getColor(R.color.black),light=getColor(R.color.bone);
                for(int y=0;y<640;y++) for(int x=0;x<640;x++) image.setPixel(x,y,matrix.get(x,y)?dark:light);
                runOnUiThread(()->{
                    code=image;
                    qr.setImageBitmap(image);
                    identity.setText(KeyVault.fingerprint(vault.mine()));
                });
            } catch(Exception ex) { runOnUiThread(()->identity.setText("Ключ недоступний. Перевірте Android Keystore.")); }
        });
    }

    private void select(String value) {
        vault.setPeer(value);
        peer.setText(KeyVault.fingerprint(value));
    }

    private void confirm(String value) {
        if(value.isEmpty() || isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle("Звірте відбиток з одержувачем")
            .setMessage(KeyVault.fingerprint(value)).setNegativeButton("Скасувати",null)
            .setPositiveButton("Вибрати",(d,i)->{
                try { select(value); } catch(IllegalArgumentException invalid) { notifyUser("Невірний ключ"); }
            }).show();
    }

    private void notifyUser(String text) {
        runOnUiThread(()->Toast.makeText(this,text,Toast.LENGTH_LONG).show());
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null) return;
        io.execute(()->{
            try {
                if(request==1) {
                    try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")) {
                        if(out==null || !code.compress(Bitmap.CompressFormat.PNG,100,out)) throw new IOException();
                    }
                    notifyUser("QR-код збережено");
                    return;
                }
                Bitmap image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),data.getData()),
                        (decoder,info,source)->{
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            decoder.setTargetSampleSize(1+Math.max(info.getSize().getWidth(),info.getSize().getHeight())/1600);
                        });
                int w=image.getWidth(),h=image.getHeight();
                int[] pixels=new int[w*h];
                image.getPixels(pixels,0,w,0,0,w,h);
                String raw=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                        new RGBLuminanceSource(w,h,pixels)))).getText();
                if(!raw.startsWith(PREFIX) || KeyVault.decode(raw.substring(PREFIX.length())).length!=32)
                    throw new IOException();
                runOnUiThread(()->confirm(raw.substring(PREFIX.length())));
            } catch(Exception ex) { notifyUser(request==1?"Не вдалося зберегти QR-код":"Не знайдено QR-коду ключа VEIL"); }
        });
    }
    @Override protected void onDestroy() { io.shutdown(); super.onDestroy(); }
}
