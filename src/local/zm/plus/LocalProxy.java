package local.zm.plus;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Both VPN and probes use a fresh, authenticated loopback listener. */
final class LocalProxy implements AutoCloseable {
    interface Event { void accept(String line); }

    final String key=UUID.randomUUID().toString().replace("-","");
    final int port;
    private final Process child;

    LocalProxy(String path, File dir, int mode, int discord, int video, Event event)
            throws IOException, InterruptedException {
        child=new ProcessBuilder(Profiles.command(path,mode,discord,video))
                .directory(dir).redirectErrorStream(true).start();
        boolean started=false;
        try {
            ArrayBlockingQueue<Integer> ready=new ArrayBlockingQueue<>(1);
            Thread drain=new Thread(()->{
                try(BufferedReader r=new BufferedReader(new InputStreamReader(child.getInputStream()))){
                    String line;
                    while((line=r.readLine())!=null){
                        if(line.startsWith("ZM_READY "))ready.offer(Integer.parseInt(line.substring(9)));
                        else if(event!=null)event.accept(line);
                    }
                }catch(IOException|NumberFormatException ignored){}
                finally{ready.offer(-1);}
            },"tpws-output");
            drain.setDaemon(true);
            drain.start();
            try(OutputStream pipe=child.getOutputStream()){
                pipe.write(key.getBytes(StandardCharsets.US_ASCII));
            }
            Integer bound=ready.poll(12,TimeUnit.SECONDS);
            if(bound==null || bound<1 || bound>65535 || !child.isAlive())
                throw new IOException("tpws");
            port=bound;
            started=true;
        }finally{
            if(!started)close();
        }
    }

    boolean isAlive(){return child.isAlive();}
    @Override public void close(){child.destroyForcibly();}
}
