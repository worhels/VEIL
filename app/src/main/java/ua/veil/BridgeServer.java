package ua.veil;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.*;

final class BridgeServer implements Closeable {
    static final int LIMIT = 16 * 1024 * 1024;
    static final class Media {
        final byte[] bytes;
        final String ext;
        Media(byte[] bytes) throws IOException {
            this.bytes = bytes;
            if (bytes.length >= 33 && new DataInputStream(new ByteArrayInputStream(bytes)).readLong()==0x89504e470d0a1a0aL)
                ext = "png";
            else if (bytes.length>=44 && ascii(bytes,0).equals("RIFF") && ascii(bytes,8).equals("WAVE"))
                ext = "wav";
            else throw new IOException("Invalid media signature");
        }
        private static String ascii(byte[] data,int offset) {
            return new String(data,offset,4,StandardCharsets.US_ASCII);
        }
        String mime() { return ext.equals("png")?"image/png":"audio/wav"; }
    }

    private final ServerSocket listener;
    private final byte[] page;
    private final Runnable onReceive;
    private final ExecutorService thread = Executors.newSingleThreadExecutor();
    private volatile Socket active;
    volatile Media outgoing, incoming;
    final String key;

    BridgeServer(InetAddress address,int port,byte[] page,Runnable onReceive) throws IOException {
        this.page=page;
        this.onReceive=onReceive;
        byte[] random=new byte[24];
        new SecureRandom().nextBytes(random);
        key=Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        listener=new ServerSocket(port,4,address);
        thread.execute(this::serve);
    }

    private void serve() {
        while (!listener.isClosed()) {
            try (Socket client=listener.accept()) {
                active=client;
                if (listener.isClosed()) return;
                client.setSoTimeout(10000);
                handle(new BufferedInputStream(client.getInputStream()),client.getOutputStream());
            } catch (IOException ignored) {
                continue;
            } finally { active=null; }
        }
    }

    private void handle(InputStream in,OutputStream out) throws IOException {
        ByteArrayOutputStream header=new ByteArrayOutputStream();
        int tail=0;
        while (tail!=0x0d0a0d0a) {
            int c=in.read();
            if (c<0 || header.size()>=8192) return;
            header.write(c);
            tail=(tail<<8)|c;
        }
        String[] lines=header.toString("US-ASCII").split("\r\n");
        if (lines.length==0) return;
        String route=lines[0];
        if (route.equals("GET / HTTP/1.1")) {
            reply(out,"200 OK","text/html; charset=utf-8",page);
            return;
        }
        boolean authorized=false;
        int length=-1;
        for (String line:lines) {
            int sep=line.indexOf(':');
            if (sep<0) continue;
            String name=line.substring(0,sep), value=line.substring(sep+1).trim();
            if (name.equalsIgnoreCase("Authorization")) authorized=value.equals("Bearer "+key);
            if (name.equalsIgnoreCase("Transfer-Encoding")) return;
            if (name.equalsIgnoreCase("Content-Length")) {
                if (length!=-1 || !value.matches("[0-9]{1,8}")) return;
                length=Integer.parseInt(value);
            }
        }
        Media selected=outgoing;
        if (!authorized) respond(out,"403 Forbidden","");
        else if (route.equals("GET /state HTTP/1.1")) respond(out,"200 OK",selected==null?"":selected.ext);
        else if (route.equals("GET /download HTTP/1.1") && selected!=null)
            reply(out,"200 OK",selected.mime(),selected.bytes);
        else if (route.equals("POST /upload HTTP/1.1")) {
            if (incoming!=null) { respond(out,"409 Conflict",""); return; }
            if (length<1 || length>LIMIT) { respond(out,"413 Payload Too Large",""); return; }
            byte[] bytes=new byte[length];
            new DataInputStream(in).readFully(bytes);
            try { incoming=new Media(bytes); }
            catch (IOException invalid) { respond(out,"415 Unsupported Media Type",""); return; }
            onReceive.run();
            respond(out,"200 OK","");
        } else respond(out,"404 Not Found","");
    }

    private static void respond(OutputStream out,String status,String text) throws IOException {
        reply(out,status,"text/plain",text.getBytes(StandardCharsets.UTF_8));
    }

    private static void reply(OutputStream out,String status,String type,byte[] bytes) throws IOException {
        String header="HTTP/1.1 "+status+"\r\nContent-Type: "+type+"\r\nContent-Length: "+bytes.length
                +"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff"
                +"\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; "
                +"connect-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors 'none'\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    @Override public void close() {
        try { listener.close(); } catch (IOException ignored) { }
        Socket current=active;
        if (current!=null) try { current.close(); } catch (IOException ignored) { }
        thread.shutdownNow();
    }
}
