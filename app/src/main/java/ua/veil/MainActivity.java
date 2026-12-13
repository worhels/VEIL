package ua.veil;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.net.Uri;
import android.view.WindowInsets;
import android.widget.ScrollView;


public final class MainActivity extends Activity {

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.home);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        findViewById(R.id.nav_home).setOnClickListener(v ->
                ((ScrollView)findViewById(R.id.scroll)).smoothScrollTo(0,0));
        findViewById(R.id.bridge).setOnClickListener(v -> startActivity(new Intent(this, BridgeActivity.class)));
        for (int id : new int[]{R.id.hide,R.id.nav_hide,R.id.show,R.id.nav_show,R.id.audio}) {
            findViewById(id).setOnClickListener(v -> {
                int mode = id == R.id.audio ? 3 : id == R.id.hide || id == R.id.nav_hide ? 1 : 2;
                if(mode==1) {
                    new AlertDialog.Builder(this).setTitle("Оберіть носій")
                        .setItems(new String[]{"Вибрати PNG або WAV","Записати голос"},(dialog,index)->{
                            if(index==0) pick(1);
                            else startActivity(new Intent(this,VoiceActivity.class));
                        }).show();
                } else pick(mode);
            });
        }
        for (int id : new int[]{R.id.key,R.id.nav_key}) {
            findViewById(id).setOnClickListener(v -> startActivity(new Intent(this,KeysActivity.class)));
        }
        findViewById(R.id.settings).setOnClickListener(v->settings());
    }

    private void settings() {
        android.content.SharedPreferences preferences=getSharedPreferences("options",MODE_PRIVATE);
        String[] options={"Пароль","Одержувач","Цей пристрій"};
        new AlertDialog.Builder(this).setTitle("Типовий захист")
                .setSingleChoiceItems(options,preferences.getInt("mode",0),(dialog,index)->{
                    preferences.edit().putInt("mode",index).apply();
                    dialog.dismiss();
                }).setNeutralButton("Дозволи Android",(d,i)->startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))))
                .setNegativeButton("Закрити",null).show();
    }

    private void pick(int mode) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/png","audio/wav","audio/x-wav"}),mode);
    }

    @Override protected void onActivityResult(int mode, int result, Intent data) {
        super.onActivityResult(mode,result,data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri file = data.getData();
        Class<?> screen = mode == 3 ? AnalysisActivity.class : MessageActivity.class;
        startActivity(new Intent(this, screen).setData(file)
                .putExtra("encode", mode == 1).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
}