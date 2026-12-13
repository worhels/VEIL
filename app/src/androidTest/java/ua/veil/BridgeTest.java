package ua.veil;

import org.junit.Test;
import java.net.*;
import java.io.*;
import static org.junit.Assert.*;

public class BridgeTest {
    private byte[] exchange(String route,String key,byte[] body,int expected) throws Exception {
        try(Socket socket=new Socket("127.0.0.1",18781)) {
            socket.setSoTimeout(4000);
            OutputStream out=socket.getOutputStream();
            out.write((route+" HTTP/1.1\r\nAuthorization: Bearer "+key+"\r\nContent-Length: "+body.length+"\r\n\r\n").getBytes());
            out.write(body);
            DataInputStream in=new DataInputStream(socket.getInputStream());
            assertTrue(in.readLine().startsWith("HTTP/1.1 "+expected+" "));
            int length=0;
            for(String line; !(line=in.readLine()).isEmpty();)
                if(line.startsWith("Content-Length: ")) length=Integer.parseInt(line.substring(16));
            byte[] response=new byte[length];
            in.readFully(response);
            return response;
        }
    }

    @Test public void transfer() throws Exception {
        byte[] data=new byte[1024*256];
        new java.util.Random(4).nextBytes(data);
        System.arraycopy("RIFF".getBytes(),0,data,0,4);
        System.arraycopy("WAVE".getBytes(),0,data,8,4);
        try(BridgeServer server=new BridgeServer(InetAddress.getByName("127.0.0.1"),18781,new byte[0],()->{})){
            byte[] empty=new byte[0];
            server.outgoing=new BridgeServer.Media(data);
            exchange("GET /download","wrong",empty,403);
            assertArrayEquals(data,exchange("GET /download",server.key,empty,200));
            exchange("POST /upload",server.key,new byte[100],415);
            exchange("POST /upload",server.key,data,200);
            assertArrayEquals(data,server.incoming.bytes);
            exchange("POST /upload",server.key,new byte[60],409);
            assertArrayEquals(data,server.incoming.bytes);
        }
    }
}
