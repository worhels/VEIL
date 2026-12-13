package ua.veil;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

public final class BridgeActivity extends Activity {
    private static final String LAN="android.permission.ACCESS_LOCAL_NETWORK";
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private volatile BridgeServer session;
    private TextView status,address;
    private Button send,save;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable timeout=this::finish;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.bridge);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);
            return i;
        });
        status=findViewById(R.id.status);
        address=findViewById(R.id.address);
        send=findViewById(R.id.send);
        save=findViewById(R.id.save);
        findViewById(R.id.back).setOnClickListener(v->finish());
        findViewById(R.id.stop).setOnClickListener(v->finish());
        send.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/png","audio/wav","audio/x-wav"}),1));
        save.setOnClickListener(v->{
            BridgeServer.Media file=session.incoming;
            if (file!=null) startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(file.mime())
                    .putExtra(Intent.EXTRA_TITLE,"VEIL-"+System.currentTimeMillis()+"."+file.ext),2);
        });
        if (!emulated() && Build.VERSION.SDK_INT>=37 && checkSelfPermission(LAN)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{LAN},3);
        else startSession();
    }

    private boolean emulated() {
        return Build.HARDWARE.startsWith("ranchu") || Build.PRODUCT.startsWith("sdk_");
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (grants.length>0 && grants[0]==PackageManager.PERMISSION_GRANTED) startSession();
        else status.setText("Для передавання потрібен доступ до локальної мережі.");
    }

    private String host() throws IOException {
        if (emulated()) {
            try (BufferedReader reader=new BufferedReader(new InputStreamReader(openFileInput("bridge.host")))) {
                String ip=reader.readLine();
                if (ip!=null && InetAddresses.isNumericAddress(ip)) return ip;
            }
        } else {
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            LinkProperties links=cm.getLinkProperties(cm.getActiveNetwork());
            if (links!=null) for (LinkAddress link:links.getLinkAddresses()) {
                InetAddress ip=link.getAddress();
                if (ip instanceof Inet4Address && ip.isSiteLocalAddress()) return ip.getHostAddress();
            }
        }
        throw new IOException();
    }

    private void startSession() {
        io.execute(()->{
            try {
                String ip=host();
                byte[] html;
                try (InputStream stream=getAssets().open("bridge.html")) {
                    html=read(stream);
                }
                InetAddress bind=InetAddress.getByName(emulated()?"127.0.0.1":ip);
                session=new BridgeServer(bind,8787,html,()->runOnUiThread(this::received));
                String url="http://"+ip+":8787/#"+session.key;
                BitMatrix matrix=new QRCodeWriter().encode(url,BarcodeFormat.QR_CODE,540,540);
                Bitmap qr=Bitmap.createBitmap(540,540,Bitmap.Config.RGB_565);
                int dark=getColor(R.color.black), light=getColor(R.color.bone);
                for (int y=0;y<540;y++) for(int x=0;x<540;x++)
                    qr.setPixel(x,y,matrix.get(x,y)?dark:light);
                runOnUiThread(()->{
                    if (isDestroyed() || isFinishing()) return;
                    ((ImageView)findViewById(R.id.qr)).setImageBitmap(qr);
                    address.setText(ip+"   ·   Сеанс на 10 хвилин");
                    send.setEnabled(true);
                    timer.postDelayed(timeout,600000);
                    Uri target=getIntent().getData();
                    if(target!=null) transfer(1,target);
                });
            } catch (Exception e) {
                if (session!=null) session.close();
                runOnUiThread(()->status.setText(emulated()?"Запустіть Bridge на ПК й відкрийте цей екран знову."
                        :"Перевірте Wi-Fi та доступ до локальної мережі."));
            }
        });
    }

    private void received() {
        if (isDestroyed() || session==null || session.incoming==null) return;
        save.setText("Зберегти отриманий файл · "+session.incoming.ext.toUpperCase(java.util.Locale.ROOT));
        save.setVisibility(View.VISIBLE);
    }

    private static byte[] read(InputStream in) throws IOException {
        if (in==null) throw new IOException();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];
        for (int n;(n=in.read(buf))!=-1;) {
            if (out.size()+n>BridgeServer.LIMIT) throw new IOException();
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (result!=RESULT_OK || data==null || data.getData()==null) return;
        transfer(code,data.getData());
    }

    private void transfer(int code,Uri uri) {
        status.setText("Обробка…");
        io.execute(()->{
            try {
                if (session==null) throw new IOException();
                if (code==1) {
                    try (InputStream in=getContentResolver().openInputStream(uri)) {
                        session.outgoing=new BridgeServer.Media(read(in));
                    }
                    String ext=session.outgoing.ext;
                    runOnUiThread(()->status.setText("Доступно у браузері · "+ext));
                } else {
                    BridgeServer.Media file=session.incoming;
                    if (file==null) throw new IOException();
                    try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                        if (out==null) throw new IOException();
                        out.write(file.bytes);
                    }
                    session.incoming=null;
                    runOnUiThread(()->{
                        save.setVisibility(View.GONE);
                        received();
                        status.setText("Файл збережено.");
                        if(!isFinishing() && !isDestroyed())
                            new android.app.AlertDialog.Builder(this).setTitle("Відкрити повідомлення?")
                                .setNegativeButton("Залишитися",null)
                                .setPositiveButton("Відкрити",(d,i)->{
                                    startActivity(new Intent(this,MessageActivity.class).setData(uri));
                                    finish();
                                }).show();
                    });
                }
            } catch (IOException | SecurityException error) {
                runOnUiThread(()->status.setText("Перевірте доступ до файлу та формат. PNG або WAV до 16 МіБ."));
            }
        });
    }

    @Override protected void onDestroy() {
        timer.removeCallbacks(timeout);
        io.execute(()->{ if(session!=null) session.close(); });
        io.shutdown();
        super.onDestroy();
    }
}
