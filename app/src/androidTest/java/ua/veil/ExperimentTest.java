package ua.veil;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.UUID;
import org.junit.*;
import static org.junit.Assert.*;

public class ExperimentTest {
    private final Instrumentation device=InstrumentationRegistry.getInstrumentation();
    private final Context context=device.getTargetContext();
    private final File dir=new File(context.getFilesDir(),"experiment");
    private static final String TEXT="Перевірка цілісності конфіденційного повідомлення після стеганографічного приховування даних.";

    @Test public void pairedTransfer() throws Exception {
        String role=androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("role");
        Assume.assumeTrue(role!=null);
        dir.mkdirs();
        KeyVault vault=new KeyVault(context);
        vault.createIdentity();
        java.nio.file.Path config=new File(dir,"session").toPath();
        if(role.equals("init")) {
            java.nio.file.Files.write(config,vault.mine().getBytes());
            return;
        }
        String value=new String(java.nio.file.Files.readAllBytes(config)).trim();
        java.nio.file.Files.delete(config);
        if(role.equals("send")) {
            try(BridgeServer server=new BridgeServer(java.net.InetAddress.getByName("127.0.0.1"),8787,new byte[0],()->{})){
                Carrier source=read(new File(dir,"dog.png"));
                byte[] packet=vault.seal(1,TEXT,value,null);
                try {vault.open(1,packet,null);fail("Wrong key accepted");}
                catch(org.bouncycastle.crypto.InvalidCipherTextException expected) { }
                source.embed(packet);
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                source.save(out);
                server.outgoing=new BridgeServer.Media(out.toByteArray());
                java.nio.file.Files.write(config,server.key.getBytes());
                for(int i=0;i<300 && server.incoming==null;i++) SystemClock.sleep(100);
                assertNotNull(server.incoming);
                assertArrayEquals(server.outgoing.bytes,server.incoming.bytes);
                java.nio.file.Files.write(new File(dir,"roundtrip.png").toPath(),server.incoming.bytes);
            } finally { java.nio.file.Files.deleteIfExists(config); }
        } else {
            byte[] png=exchange("GET /download",value,new byte[0]);
            Carrier file=Carrier.load(new ByteArrayInputStream(png));
            assertEquals(TEXT,vault.open(1,file.extract(),null));
            exchange("POST /upload",value,png);
            java.nio.file.Files.write(new File(dir,"received.png").toPath(),png);
        }
    }

    private byte[] exchange(String path,String key,byte[] body) throws Exception {
        try(java.net.Socket socket=new java.net.Socket("127.0.0.1",8787)) {
            socket.setSoTimeout(8000);
            OutputStream out=socket.getOutputStream();
            out.write((path+" HTTP/1.1\r\nAuthorization: Bearer "+key+"\r\nContent-Length: "+body.length+"\r\n\r\n").getBytes());
            out.write(body);
            DataInputStream in=new DataInputStream(socket.getInputStream());
            assertTrue(in.readLine().startsWith("HTTP/1.1 200 "));
            int length=0;
            for(String line;!(line=in.readLine()).isEmpty();)
                if(line.startsWith("Content-Length: ")) length=Integer.parseInt(line.substring(16));
            byte[] result=new byte[length];
            in.readFully(result);
            return result;
        }
    }

    @Test public void pngPassword() throws Exception { check("png",false); }
    @Test public void pngRecipient() throws Exception { check("png",true); }
    @Test public void wavPassword() throws Exception { check("wav",false); }
    @Test public void wavRecipient() throws Exception { check("wav",true); }

    private Carrier read(File file) throws Exception {
        try(InputStream in=new FileInputStream(file)) { return Carrier.load(in); }
    }

    private void check(String ext,boolean recipient) throws Exception {
        Assume.assumeTrue(new File(dir,"dog.png").isFile());
        File source=new File(dir,ext.equals("png")?"dog.png":"voice.wav");
        if(ext.equals("wav")) {
            try(InputStream in=device.getContext().getAssets().open("signal.wav");
                OutputStream out=new FileOutputStream(source)) {
                byte[] chunk=new byte[8192];
                for(int n;(n=in.read(chunk))!=-1;) out.write(chunk,0,n);
            }
        }
        KeyVault vault=new KeyVault(context);
        if(recipient) vault.createIdentity();
        char[] secret=UUID.randomUUID().toString().toCharArray();
        Carrier carrier=read(source);
        byte[] packet=recipient?vault.seal(1,TEXT,vault.mine(),null):Envelope.seal(TEXT,secret);
        carrier.embed(packet);
        String name=(recipient?"recipient":"password")+"-"+ext;
        File output=new File(dir,name+"."+ext);
        try(OutputStream out=new FileOutputStream(output)) { carrier.save(out); }
        Carrier restored=read(output);
        byte[] bytes=restored.extract();
        assertArrayEquals(packet,bytes);
        assertEquals(TEXT,recipient?vault.open(1,bytes,null):Envelope.open(bytes,secret));
        MediaAnalysis.Diff diff=new MediaAnalysis(0xff211d1e,0xfff3ebdc,0xffde899b).compare(read(source),restored);
        try(PrintWriter report=new PrintWriter(new File(dir,name+".txt"),"UTF-8")) {
            report.println(name+" | "+TEXT);
            report.println("bytes: "+source.length()+" -> "+output.length()+" | packet: "+packet.length);
            report.println(diff.text);
            report.println("device secure: "+context.getSystemService(KeyguardManager.class).isDeviceSecure());
        }
        if(!recipient) return;
        Activity screen=device.startActivitySync(new Intent(context,AnalysisActivity.class)
                .setData(Uri.fromFile(source)).putExtra("copy",Uri.fromFile(output).toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            SystemClock.sleep(1700);
            device.waitForIdleSync();
            try(OutputStream out=new FileOutputStream(new File(dir,ext+"-analysis.png"))) {
                assertTrue(device.getUiAutomation().takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
            }
        } finally { device.runOnMainSync(screen::finish); }
    }
}
