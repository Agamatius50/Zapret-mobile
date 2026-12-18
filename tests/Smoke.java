package local.zm.plus;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.UUID;
import static hev.htproxy.TProxyService.*;
public class Smoke {
    public static void main(String[] args)throws Exception{
        for(int i=0;i<3;i++){
            Process proc=new ProcessBuilder(Profiles.command("/data/local/tmp/testtpws",i,i)).directory(new File("/data/local/tmp")).redirectErrorStream(true).start();
            String key=UUID.randomUUID().toString().replace("-","");
            try{
                try(OutputStream o=proc.getOutputStream()){o.write(key.getBytes("US-ASCII"));}
                BufferedReader lines=new BufferedReader(new InputStreamReader(proc.getInputStream()));
                String line;int port=0;
                while((line=lines.readLine())!=null){
                    if(line.startsWith("ZM_READY ")){port=Integer.parseInt(line.substring(9));break;}
                }
                if(port<1)throw new IOException("tpws initialization failed");
                ParcelFileDescriptor[] ends=ParcelFileDescriptor.createSocketPair();
                try{
                    String config="tunnel:\n  mtu: 1500\nsocks5:\n  address: 127.0.0.1\n  port: "+port+"\n  username: z\n  password: '"+key+"'\n  udp: udp\n  prefer-tcp: 1\nmisc:\n  max-session-count: 380\n  log-level: error\n  log-file: null\n  task-stack-size: 86016\n  tcp-read-write-timeout: 600000\n";

                    if(!TProxyStartService(config,ends[0].getFd()))throw new IOException("start failed");
                    Thread.sleep(800);
                    if(!TProxyIsRunning()||TProxyGetStats().length!=4||!proc.isAlive())throw new IOException("module stopped");
                    if(!TProxyStopService()||TProxyIsRunning())throw new IOException("quit failed");

                    System.out.println("Mode "+i+" native startup/shutdown passed");
                }finally{ends[0].close();ends[1].close();}
            }finally{proc.destroyForcibly();}
        }
    }
}
