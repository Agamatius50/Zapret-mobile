package local.zm.plus;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import static local.zm.plus.NetworkProbe.Target;
import static local.zm.plus.StrategySearch.Group;

public final class SelectionTest {
    static void require(boolean value){if(!value)throw new AssertionError();}
    static void response(Target target,String data,boolean valid)throws Exception{
        try{
            NetworkProbe.validate(new ByteArrayInputStream(data.getBytes(StandardCharsets.ISO_8859_1)),
                                  target,"dGhlIHNhbXBsZSBub25jZQ==");
            require(valid);
        }catch(IOException e){require(!valid);}
    }

    public static void main(String[] args)throws Exception{
        int[] count={0};
        StrategySearch.Result r=StrategySearch.run((group,m,d,v,round)->{
            count[0]++;
            if(group==Group.WEB)return new long[]{400,100,200}[m];
            if(group==Group.VIDEO)return new long[]{200,30,10,50}[v];
            if(d==4 && round==2)return 0;
            return new long[]{800,600,300,150,30}[d];
        },0,0,0);
        require(count[0]==28 && r.mode==1 && r.video==2 && r.discord==3);
        require(r.webMs==100 && r.videoMs==10 && r.discordMs==150);
        r=StrategySearch.run((group,m,d,v,round)->0,2,4,3);
        require(!r.any() && r.mode==2 && r.discord==4 && r.video==3);
        r=StrategySearch.run((group,m,d,v,round)->group==Group.DISCORD ? 10+d : 0,1,3,2);
        require(r.any() && !r.youtubeOk() && r.mode==1 && r.video==2 && r.discord==0);
        r=StrategySearch.run((group,m,d,v,round)->{
            if(group==Group.WEB)return 10+m;
            if(group==Group.VIDEO)return m==2 && v==0 ? 20 : 0;
            return 0;
        },0,1,0);
        require(r.youtubeOk() && r.mode==2 && r.video==0 && r.discord==1);
        try{
            StrategySearch.run((group,m,d,v,round)->{throw new InterruptedException();},1,2,3);
            throw new AssertionError();
        }catch(InterruptedException expected){}
        response(Target.VIDEO,"HTTP/1.1 204 No Content\r\n\r\n",true);
        response(Target.VIDEO,"HTTP/1.1 302 Found\r\nLocation: http://example.org\r\n\r\n",false);
        response(Target.API,"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}",false);
        response(Target.API,"HTTP/1.1 429 Rate Limited\r\n\r\n",false);
        response(Target.IMAGE,"HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: 2\r\n\r\nxx",false);
        response(Target.GATEWAY,"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nSec-WebSocket-Accept: bad\r\n\r\n",false);
        String gateway="HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nSec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=\r\n\r\n";
        String hello="{\"op\":10,\"d\":{\"heartbeat_interval\":41250}}";
        response(Target.GATEWAY,gateway,false);
        response(Target.GATEWAY,gateway+"\u0081"+(char)hello.length()+hello,true);
        response(Target.GATEWAY,gateway+"\u0081"+(char)hello.length()+hello.replace("10","11"),false);
        response(Target.API,"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n{\"url\":\"wss://gateway.discord.gg\"}",true);
        System.out.println("Selection, fallback, cancellation and negative HTTP checks passed");

        if(args.length==0)return;
        NetworkProbe p=new NetworkProbe();
        for(Target target:Target.values()){
            try{
                require(p.request(Integer.parseInt(args[0]),"0123456789abcdef0123456789abcdef",target,
                    InetAddress.getByName("192.0.2.1"))>0);
                require(target!=Target.VIDEO);
            }catch(javax.net.ssl.SSLHandshakeException e){
                if(target!=Target.VIDEO)throw e;
                // The local certificate deliberately omits the video hostname.
                System.out.println("Mismatched TLS hostname rejected");
            }
        }
        System.out.println("Authenticated SOCKS and local HTTPS/WebSocket probes passed");
    }
}
