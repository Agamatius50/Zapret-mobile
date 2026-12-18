package local.zm.plus;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.net.ssl.*;

/** Fresh TCP/TLS sessions. No cookies, auth tokens, redirects or connection pool. */
final class NetworkProbe {
    enum Target {
        API("discord.com","/api/v10/gateway"),
        GATEWAY("gateway.discord.gg","/?v=10&encoding=json"),
        WEB("www.youtube.com","/robots.txt"),
        IMAGE("i.ytimg.com","/vi/aqz-KE-bpKQ/maxresdefault.jpg"),
        VIDEO("redirector.googlevideo.com","/generate_204");
        final String host,path;
        Target(String host,String path){this.host=host;this.path=path;}
    }
    static final int SAMPLE=96*1024;
    private static final String MAGIC="258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final SecureRandom RANDOM=new SecureRandom();
    private volatile Socket current;

    void cancel(){
        Socket s=current;
        if(s!=null)try{s.close();}catch(IOException ignored){}
    }

    static void socks(Socket raw,int port,String key,InetAddress dest)throws IOException {
        raw.connect(new InetSocketAddress("127.0.0.1",port),1200);
        raw.setSoTimeout(4500);
        DataInputStream in=new DataInputStream(raw.getInputStream());
        DataOutputStream out=new DataOutputStream(raw.getOutputStream());
        out.write(new byte[]{5,1,2});
        if(in.readUnsignedShort()!=0x0502)throw new IOException("SOCKS");
        byte[] auth=new byte[36];
        auth[0]=1;auth[1]=1;auth[2]='z';auth[3]=32;
        System.arraycopy(key.getBytes(StandardCharsets.US_ASCII),0,auth,4,32);
        out.write(auth);
        if(in.readUnsignedShort()!=0x0100)throw new IOException("SOCKS auth");
        byte[] ip=dest.getAddress();
        ByteArrayOutputStream request=new ByteArrayOutputStream();
        request.write(new byte[]{5,1,0,(byte)(ip.length==4?1:4)});
        request.write(ip);
        request.write(new byte[]{1,(byte)187});
        out.write(request.toByteArray());
        if(in.readUnsignedShort()!=0x0500 || in.readUnsignedByte()!=0)
            throw new ConnectException("TCP");
        int kind=in.readUnsignedByte();
        if(kind!=1 && kind!=4)throw new IOException("SOCKS address");
        in.readFully(new byte[kind==1?6:18]);
    }

    long request(int port,String keyValue,Target target,InetAddress dest)throws IOException {
        long start=System.nanoTime();
        try(Socket raw=new Socket(Proxy.NO_PROXY)){
            current=raw;
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            socks(raw,port,keyValue,dest);
            SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
            try(SSLSocket ssl=(SSLSocket)factory.createSocket(raw,target.host,443,true)){
                ssl.setSoTimeout(4500);
                SSLParameters params=ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(params);
                ssl.startHandshake();
                String key="";
                StringBuilder req=new StringBuilder("GET ").append(target.path).append(" HTTP/1.1\r\nHost: ")
                    .append(target.host).append("\r\nUser-Agent: ZapretMobile/1.0\r\nAccept-Encoding: identity\r\nCache-Control: no-cache\r\n");
                if(target==Target.GATEWAY){
                    byte[] nonce=new byte[16];
                    RANDOM.nextBytes(nonce);
                    key=Base64.getEncoder().encodeToString(nonce);
                    req.append("Connection: Upgrade\r\nUpgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: ")
                        .append(key).append("\r\n");
                }else req.append("Connection: close\r\n");
                ssl.getOutputStream().write(req.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII));
                validate(new BufferedInputStream(ssl.getInputStream()),target,key);
                return Math.max(1,(System.nanoTime()-start)/1000000);
            }
        }finally{current=null;}
    }

    static String accept(String key)throws IOException {
        try{
            byte[] digest=MessageDigest.getInstance("SHA-1").digest((key+MAGIC).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(digest);
        }catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }

    private static String line(InputStream in)throws IOException {
        StringBuilder s=new StringBuilder();
        while(s.length()<8192){
            int c=in.read();
            if(c<0)throw new EOFException();
            if(c=='\n')return s.toString().trim();
            s.append((char)c);
        }
        throw new IOException("HTTP header");
    }

    static void validate(InputStream in,Target target,String key)throws IOException {
        String[] status=line(in).split(" ",3);
        if(status.length<2 || !status[0].startsWith("HTTP/1."))throw new IOException("HTTP");
        if("429".equals(status[1]))throw new RateLimit();
        String expected=target==Target.GATEWAY?"101":target==Target.VIDEO?"204":"200";
        if(!expected.equals(status[1]))throw new IOException("HTTP "+status[1]);
        Map<String,String> headers=new HashMap<>();
        for(int i=0;;i++){
            if(i>=100)throw new IOException("HTTP headers");
            String row=line(in);
            if(row.isEmpty())break;
            int pos=row.indexOf(':');
            if(pos>0)headers.put(row.substring(0,pos).toLowerCase(Locale.ROOT),row.substring(pos+1).trim());
        }
        if(target==Target.WEB){
            String type=headers.get("content-type");
            if(type==null || !type.toLowerCase(Locale.ROOT).startsWith("text/plain"))
                throw new IOException("YouTube");
        }else if(target==Target.GATEWAY){
            if(!"websocket".equalsIgnoreCase(headers.get("upgrade")) ||
               !accept(key).equals(headers.get("sec-websocket-accept")))
                throw new IOException("Gateway");
            // Discord sends Hello before authentication. No account is needed.
            DataInputStream ws=new DataInputStream(in);
            if(ws.readUnsignedByte()!=0x81)throw new IOException("Gateway frame");
            int n=ws.readUnsignedByte();
            if(n==126)n=ws.readUnsignedShort();
            else if(n>=127)throw new IOException("Gateway length");
            if(n>4096)throw new IOException("Gateway size");
            byte[] frame=new byte[n];
            ws.readFully(frame);
            String hello=new String(frame,StandardCharsets.UTF_8);
            if(!hello.matches("(?s).*\"op\"\\s*:\\s*10\\s*[,}].*") ||
               !hello.matches("(?s).*\"heartbeat_interval\"\\s*:\\s*[1-9][0-9]*.*"))
                throw new IOException("Gateway Hello");
        }else if(target==Target.IMAGE || target==Target.API){
            String type=headers.get("content-type");
            boolean image=target==Target.IMAGE;
            if(type==null || !type.toLowerCase(Locale.ROOT).startsWith(image?"image/jpeg":"application/json"))
                throw new IOException("Content type");
            byte[] data=body(in,headers,image?SAMPLE:1024);
            if(image){
                if(data.length!=SAMPLE || data[0]!=(byte)255 || data[1]!=(byte)216)
                    throw new IOException("Incomplete sample");
            }else if(!new String(data,StandardCharsets.UTF_8).replace("\\/","/")
                    .matches("(?s).*\"url\"\\s*:\\s*\"wss://gateway\\.discord\\.gg/?\".*")){
                throw new IOException("Gateway URL");
            }
        }
    }

    static byte[] body(InputStream in,Map<String,String> headers,int cap)throws IOException {
        boolean chunks="chunked".equalsIgnoreCase(headers.get("transfer-encoding"));
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        try{
            int left=cap;
            if(!chunks && headers.containsKey("content-length"))
                left=Math.min(cap,Integer.parseInt(headers.get("content-length")));
            if(!chunks && !headers.containsKey("content-length")){
                byte[] buf=new byte[Math.min(4096,cap)];
                while(left>0){
                    int count=in.read(buf,0,Math.min(buf.length,left));
                    if(count<0)break;
                    result.write(buf,0,count);
                    left-=count;
                }
                return result.toByteArray();
            }
            while(left>0){
                int n=left;
                if(chunks){
                    n=Integer.parseInt(line(in).split(";",2)[0].trim(),16);
                    if(n<0)throw new IOException("Chunk length");
                    if(n==0)break;
                    n=Math.min(n,left);
                }
                byte[] part=new byte[n];
                new DataInputStream(in).readFully(part);
                result.write(part);
                left-=n;
                if(chunks && left>0 && !line(in).isEmpty())throw new IOException("Chunk ending");
            }
        }catch(NumberFormatException e){throw new IOException("Length",e);}
        return result.toByteArray();
    }
    static final class RateLimit extends IOException {}
}
