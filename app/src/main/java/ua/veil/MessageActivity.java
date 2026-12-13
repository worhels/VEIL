package ua.veil;

import android.app.Activity;
import android.app.AlertDialog;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.biometrics.BiometricManager;
import android.os.CancellationSignal;
import javax.crypto.Cipher;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.concurrent.*;

public final class MessageActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private EditText message, password;
    private TextView info, status;
    private Button action, modeButton;
    private int mode;
    private KeyVault vault;
    private final CancellationSignal auth=new CancellationSignal();
    private static final String[] MODES={"Пароль","Одержувач","Цей пристрій"};
    private boolean encode;
    private Carrier carrier;
    private byte[] pending;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.message);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        encode = getIntent().getBooleanExtra("encode",false);
        if(encode) mode=state==null?getSharedPreferences("options",MODE_PRIVATE).getInt("mode",0):state.getInt("mode");
        if (state != null) pending = state.getByteArray("encrypted");
        findViewById(R.id.back).setOnClickListener(v -> finish());
        ((TextView)findViewById(R.id.title)).setText(encode ? "Сховати текст" : "Відкрити текст");
        message = findViewById(R.id.message);
        if (!encode) message.setVisibility(View.GONE);
        password = findViewById(R.id.password);
        info = findViewById(R.id.info);
        status = findViewById(R.id.status);
        vault=new KeyVault(this);
        modeButton=findViewById(R.id.mode);
        modeButton.setEnabled(false);
        modeButton.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Захист повідомлення")
                .setItems(MODES,(d,i)->{mode=i; displayMode();}).show());
        action = findViewById(R.id.action);
        action.setText(encode ? "Зашифрувати й зберегти" : "Розшифрувати");
        action.setOnClickListener(v -> process());
        runTask(() -> {
            try (InputStream in = getContentResolver().openInputStream(getIntent().getData())) {
                carrier = Carrier.load(in, encode);
            }
            if (!encode) pending = carrier.extract();
            String format = carrier.extension().equals("png") ? "PNG" : "WAV";
            if (carrier instanceof Carrier.Png && ((Carrier.Png)carrier).resized)
                format += " · зменшено до " + ((Carrier.Png)carrier).image.getWidth() + " × " + ((Carrier.Png)carrier).image.getHeight();
            final String description = format;
            if (encode && carrier.bits()/8 <= 36) throw new IllegalArgumentException("Замало місця для повідомлення.");
            return () -> {
                info.setText(description + (encode ? "" : "   /   Повідомлення VEIL"));
                if(!encode) mode=java.nio.ByteBuffer.wrap(pending).getInt()-Envelope.VERSION;
                displayMode();
                action.setEnabled(true);
            };
        });
    }

    private void displayMode() {
        modeButton.setEnabled(encode);
        modeButton.setText(MODES[mode]+(encode?"   ▾":""));
        password.setVisibility(mode==KeyVault.PASSWORD?View.VISIBLE:View.GONE);
        String note;
        if(mode==KeyVault.PASSWORD) note="Argon2id  ·  AES-256-GCM  ·  від 10 символів";
        else if(mode==KeyVault.DEVICE) note="Android Keystore  ·  Потрібен захист екрана. Лише на цьому пристрої до видалення VEIL.";
        else note="HPKE  ·  X25519  ·  AES-256-GCM\n"+KeyVault.fingerprint(encode?vault.peer():vault.mine());
        ((TextView)findViewById(R.id.method)).setText(note);
        int overhead=mode==KeyVault.DEVICE?36:mode==KeyVault.RECIPIENT?56:Envelope.OVERHEAD;
        int limit=Math.min(Envelope.LIMIT,Math.min(carrier.bits()/8,Envelope.LIMIT+Envelope.OVERHEAD)-overhead);
        status.setText(encode?"Доступно байтів: "+Math.max(0,limit)+". Передавайте копію без стиснення.":"");
    }

    private void authenticate(String text) {
        if(!getSystemService(android.app.KeyguardManager.class).isDeviceSecure()) {
            status.setText("Налаштуйте PIN-код або пароль блокування екрана Android.");
            return;
        }
        runTask(()->{
            Cipher cipher=KeyVault.localCipher(encode,pending);
            return ()->new BiometricPrompt.Builder(this).setTitle("VEIL · Підтвердіть особу")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                            | BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
                    .authenticate(new BiometricPrompt.CryptoObject(cipher),auth,getMainExecutor(),
                            new BiometricPrompt.AuthenticationCallback(){
                                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                                    if(!isDestroyed()) transform(text,result.getCryptoObject().getCipher());
                                }
                                @Override public void onAuthenticationError(int code,CharSequence reason){
                                    modeButton.setEnabled(encode && carrier!=null);
                    status.setText(reason);
                                    action.setEnabled(true);
                                    modeButton.setEnabled(encode);
                                }
                            });
        });
    }

    private void process() {
        String text = message.getText().toString();
        if (encode && text.isEmpty()) {
            message.setError("Введіть текст");
            return;
        }
        if(mode==KeyVault.DEVICE) { authenticate(text); return; }
        if(mode==KeyVault.RECIPIENT && (encode?vault.peer():vault.mine()).isEmpty()) {
            startActivityForResult(new Intent(this,KeysActivity.class),2);
            return;
        }
        if (mode==KeyVault.PASSWORD && password.length() < 10) {
            password.setError("Щонайменше 10 символів");
            return;
        }
        transform(text,null);
    }

    private void transform(String text,Cipher cipher) {
        String recipient=vault.peer();
        char[] secret = new char[password.length()];
        password.getText().getChars(0,secret.length,secret,0);
        runTask(() -> {
            try {
                if (!encode) {
                    String decoded = mode==KeyVault.PASSWORD?Envelope.open(pending,secret):vault.open(mode,pending,cipher);
                    return () -> {
                        password.setText("");
                        status.setText(decoded);
                        action.setEnabled(true);
                    };
                }
                pending = mode==KeyVault.PASSWORD?Envelope.seal(text,secret):vault.seal(mode,text,recipient,cipher);
                if (pending.length > carrier.bits()/8)
                    throw new IllegalArgumentException("Замало місця. Скоротіть повідомлення.");
                return () -> {
                    String ext = carrier.extension();
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(ext.equals("png") ? "image/png" : "audio/wav")
                        .putExtra(Intent.EXTRA_TITLE,"VEIL-" + System.currentTimeMillis() + "." + ext),1);
                };
            } finally {
                Arrays.fill(secret,'\0');
            }
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("mode",mode);
        state.putByteArray("encrypted",pending);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if(request==2) { displayMode(); return; }
        if (result != RESULT_OK || data == null || data.getData() == null) {
            modeButton.setEnabled(encode);
            status.setText("Збереження скасовано.");
            action.setEnabled(true);
            return;
        }
        Uri target = data.getData();
        runTask(() -> {
            if (carrier == null || pending == null || target.equals(getIntent().getData())) throw new IOException();
            carrier.embed(pending);
            try (OutputStream out = getContentResolver().openOutputStream(target,"wt")) {
                if (out == null) throw new IOException();
                carrier.save(out);
            }
            return () -> {
                password.setText("");
                message.setText("");
                carrier=null;
                pending=null;
                status.setText("Копію збережено. Передавайте її без стиснення.");
                message.setVisibility(View.GONE);
                password.setVisibility(View.GONE);
                Button analyze=findViewById(R.id.compare);
                analyze.setVisibility(View.VISIBLE);
                analyze.setOnClickListener(v->startActivity(new Intent(this,AnalysisActivity.class)
                        .setData(getIntent().getData()).putExtra("copy",target.toString())));
                Button share=findViewById(R.id.transfer);
                share.setVisibility(View.VISIBLE);
                share.setOnClickListener(v->startActivity(new Intent(this,BridgeActivity.class).setData(target)));
                action.setText("На головну");
                action.setOnClickListener(v -> finish());
                action.setEnabled(true);
            };
        });
    }

    private void runTask(Callable<Runnable> task) {
        modeButton.setEnabled(false);
        action.setEnabled(false);
        status.setText("Обробка…");
        worker.execute(() -> {
            try {
                Runnable update = task.call();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) update.run();
                });
            } catch (Exception error) {
                String reason = mode!=0 && !(error instanceof IOException) && !(error instanceof IllegalArgumentException)
                        ? "Ключ не підходить, недоступний або дані пошкоджені."
                        : error instanceof GeneralSecurityException ? "Неправильний пароль або пошкоджені дані."
                        : error instanceof IllegalArgumentException ? error.getMessage() : "Не вдалося обробити файл.";
                runOnUiThread(() -> {
                    modeButton.setEnabled(encode && carrier!=null);
                    status.setText(reason);
                    action.setEnabled(carrier != null && carrier.bits()/8>36 && (encode || pending != null));
                });
            }
        });
    }

    @Override protected void onDestroy() {
        auth.cancel();
        worker.shutdown();
        super.onDestroy();
    }
}
