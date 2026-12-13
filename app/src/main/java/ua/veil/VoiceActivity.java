package ua.veil;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public final class VoiceActivity extends Activity {
    private static final int RATE=16000, MAX_SECONDS=120;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private volatile boolean recording;
    private byte[] wav;
    private TextView time,notice;
    private Button record,play,save;
    private AudioTrack track;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.voice);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);
            return i;
        });
        findViewById(R.id.back).setOnClickListener(v->finish());
        time=findViewById(R.id.time);
        notice=findViewById(R.id.status);
        play=findViewById(R.id.play);
        save=findViewById(R.id.save);
        record=findViewById(R.id.record);
        record.setOnClickListener(v->{
            if(recording) {
                record.setEnabled(false);
                recording=false;
            } else if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},1);
            } else begin();
        });
        play.setOnClickListener(v->preview());
        save.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("audio/wav").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_TITLE,"VEIL-voice-"+System.currentTimeMillis()+".wav"),2));
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) begin();
        else notice.setText("Для запису дозвольте доступ до мікрофона в налаштуваннях Android.");
    }

    private void begin() {
        stopPreview();
        wav=null;
        time.setText("00:00");
        recording=true;
        record.setText("Зупинити");
        save.setEnabled(false);
        play.setEnabled(false);
        notice.setText("Триває запис  ·  до 2 хвилин");
        io.execute(()->{
            AudioRecord mic=null;
            try {
                int buffer=Math.max(4096,AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT));
                mic=new AudioRecord(MediaRecorder.AudioSource.MIC,RATE,AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,buffer);
                mic.startRecording();
                if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING) throw new IOException();
                ByteArrayOutputStream pcm=new ByteArrayOutputStream();
                byte[] chunk=new byte[3200];
                while(recording && pcm.size()<RATE*2*MAX_SECONDS) {
                    int n=mic.read(chunk,0,chunk.length);
                    if(n<=0) throw new IOException();
                    pcm.write(chunk,0,n);
                    int seconds=pcm.size()/(RATE*2);
                    runOnUiThread(()->time.setText(String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60)));
                }
                if(pcm.size()<RATE) throw new IOException();
                int size=pcm.size();
                ByteBuffer data=ByteBuffer.allocate(size+44).order(ByteOrder.LITTLE_ENDIAN);
                data.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(size+36)
                        .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
                        .putShort((short)1).putShort((short)1).putInt(RATE).putInt(2*RATE)
                        .putShort((short)2).putShort((short)16)
                        .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(size).put(pcm.toByteArray());
                runOnUiThread(()->{
                    wav=data.array();
                    notice.setText("Запис готовий. Збережіть оригінал перед додаванням тексту.");
                });
            } catch(IOException|RuntimeException error) {
                runOnUiThread(()->notice.setText("Не вдалося записати. Перевірте мікрофон і говоріть понад секунду."));
            } finally {
                if(mic!=null) mic.release();
                runOnUiThread(()->{
                    recording=false;
                    record.setEnabled(true);
                    record.setText(wav==null?"Записати":"Записати заново");
                    save.setEnabled(wav!=null);
                    play.setEnabled(wav!=null);
                });
            }
        });
    }

    private void preview() {
        if(track!=null) { stopPreview(); return; }
        try {
            int size=wav.length-44;
            track=new AudioTrack.Builder().setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(size).build();
            if(track.write(wav,44,size)!=size) throw new IllegalStateException();
            track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener(){
                public void onMarkerReached(AudioTrack current) { if(current==track) stopPreview(); }
                public void onPeriodicNotification(AudioTrack current) { }
            });
            track.setNotificationMarkerPosition(size/2-1);
            track.play();
            play.setText("Зупинити відтворення");
        } catch(RuntimeException error) {
            stopPreview();
            notice.setText("Не вдалося відтворити запис.");
        }
    }

    private void stopPreview() {
        if(track!=null) { track.release(); track=null; }
        play.setText("Прослухати");
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null || wav==null) return;
        Uri uri=data.getData();
        record.setEnabled(false);
        save.setEnabled(false);
        io.execute(()->{
            try {
                try(OutputStream output=getContentResolver().openOutputStream(uri,"wt")) {
                    if(output==null) throw new IOException();
                    output.write(wav);
                }
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing()) return;
                    startActivity(new Intent(this,MessageActivity.class).setData(uri).putExtra("encode",true));
                    finish();
                });
            } catch(IOException|SecurityException error) {
                runOnUiThread(()->{
                    notice.setText("Не вдалося зберегти WAV.");
                    record.setEnabled(true);
                    save.setEnabled(true);
                });
            }
        });
    }

    @Override protected void onPause() {
        recording=false;
        stopPreview();
        super.onPause();
    }

    @Override protected void onDestroy() { io.shutdown(); super.onDestroy(); }
}
