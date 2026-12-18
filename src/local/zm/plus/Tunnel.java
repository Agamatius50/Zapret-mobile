package local.zm.plus;
import android.app.*;
import android.content.*;
import android.net.VpnService;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static hev.htproxy.TProxyService.*;

public final class Tunnel extends VpnService {
    static volatile int state; // 0 stopped, 1 starting, 2 active, 3 stopping
    static volatile String error="";
    static volatile long up,down;
    static volatile int splitHellos,serverHellos;
    static final String STOP="local.zm.plus.STOP";
    private volatile boolean ending;
    private static final String CH="tunnel";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Thread worker;

    private Notification notice(String text){
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH,"Локальный VPN",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off=PendingIntent.getService(this,1,new Intent(this,Tunnel.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CH).setSmallIcon(R.drawable.status).setContentTitle("Zapret Mobile+")
            .setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(new Notification.Action.Builder(null,"Отключить",off).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null || STOP.equals(intent.getAction())){finishTunnel();return START_NOT_STICKY;}
        if(worker!=null)return START_NOT_STICKY;
        ending=false;state=1;error="";up=down=0;
        splitHellos=serverHellos=0;
        try{
            startForeground(21,notice("Запуск локального VPN…"));
            worker=new Thread(this::runTunnel,"local-tunnel");
            worker.start();
        }catch(RuntimeException e){error="Android не разрешил запуск VPN. Откройте приложение и повторите.";state=0;stopSelf();}
        return START_NOT_STICKY;
    }
    private void finishTunnel(){
        ending=true;
        if(worker==null){stopSelf();return;}
        state=3;
        worker.interrupt();
    }
    @Override public void onRevoke(){ui.post(this::finishTunnel);}
    @Override public void onDestroy(){ending=true;if(worker!=null)worker.interrupt();super.onDestroy();}
    private void runTunnel(){
        java.lang.Process proxy=null;
        ParcelFileDescriptor tun=null;
        boolean started=false;
        String issue="Не удалось открыть встроенные списки.";
        try {
            SharedPreferences p=Settings.prefs(this);
            int mode=Settings.choice(p,"mode",Settings.MODES,Settings.DEFAULT_MODE);
            int discord=Settings.choice(p,"discord",Settings.DISCORD,0);
            int video=Settings.choice(p,"video",Settings.VIDEO,0);
            File dir=getFilesDir();
            for(String name:Settings.LISTS){
                try(InputStream in=getAssets().open(name); FileOutputStream out=openFileOutput(name,MODE_PRIVATE)){
                    byte[] buf=new byte[4096]; int n;
                    while((n=in.read(buf))>0)out.write(buf,0,n);
                }
            }
            Builder b=new Builder().setSession("Zapret Mobile+").setMtu(1500)
                .addAddress("10.77.0.1",32).addAddress("fd61:67:7a::1",128)
                .addRoute("0.0.0.0",0).addRoute("::",0).setMetered(false)
                .setConfigureIntent(PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE));
            // Optional third-party DNS is off until the user explicitly enables it.
            if (p.getBoolean("public_dns",false)) {
                b.addDnsServer("8.8.8.8").addDnsServer("8.8.4.4");
            }
            int count=0;
            boolean scoped=true,hasDiscord=false;
            for(int i=0;i<Settings.APPS.length;i++) if(Settings.enabled(this,i)){
                String pkg=Settings.APPS[i][0];
                scoped &= Settings.supportsUdpProfile(pkg);
                hasDiscord |= "com.discord".equals(pkg);
                b.addAllowedApplication(pkg); count++;
            }
            int udpProfiles=scoped && p.getBoolean("udp_profiles",false) ? (hasDiscord ? 3 : 1) : 0;
            if(count==0){issue="Выберите хотя бы одно установленное приложение.";throw new IOException();}
            issue="Не удалось запустить tpws. Проверьте установку APK.";
            String path=getApplicationInfo().nativeLibraryDir+"/libtpws.so";
            String key=UUID.randomUUID().toString().replace("-","");
            proxy=new ProcessBuilder(Profiles.command(path,mode,discord,video)).directory(dir).redirectErrorStream(true).start();
            final java.lang.Process child=proxy;
            ArrayBlockingQueue<Integer> ready=new ArrayBlockingQueue<>(1);
            Thread drain=new Thread(()->{
                try(BufferedReader r=new BufferedReader(new InputStreamReader(child.getInputStream()))){
                    String line;
                    while((line=r.readLine())!=null){
                        if(line.startsWith("ZM_READY "))ready.offer(Integer.parseInt(line.substring(9)));
                        else if(line.startsWith("ZM_SPLIT "))splitHellos++;
                        else if(line.equals("ZM_SERVER_HELLO"))serverHellos++;
                    }
                }catch(Exception ignored){}finally{ready.offer(-1);}
            },"tpws-output");
            drain.setDaemon(true);drain.start();
            try(OutputStream pipe=proxy.getOutputStream()){pipe.write(key.getBytes(StandardCharsets.US_ASCII));}
            Integer port=ready.poll(12,TimeUnit.SECONDS);
            if(port==null||port<1||!proxy.isAlive())throw new IOException();
            issue="Не удалось создать туннель. Проверьте разрешение VPN и настройки других VPN.";
            String conf="tunnel:\n  mtu: 1500\nsocks5:\n  address: 127.0.0.1\n  port: "+port+
                "\n  username: z\n  password: '"+key+"'\n  udp: udp\n  prefer-tcp: "+(p.getBoolean("tcp",Settings.DEFAULT_TCP)?1:0)+
                "\n  udp-profiles: "+udpProfiles+
                "\nmisc:\n  max-session-count: 380\n  log-level: error\n  log-file: null\n  task-stack-size: 86016\n  tcp-read-write-timeout: 600000\n";
            if(ending || prepare(this)!=null)throw new IOException();
            tun=b.establish();
            if(tun==null)throw new IOException();
            issue="Не удалось загрузить сетевой модуль. Перезапустите приложение.";
            started=TProxyStartService(conf,tun.getFd());
            if(!started)throw new IOException();
            Thread.sleep(350);
            if(!TProxyIsRunning()||!proxy.isAlive())throw new IOException();
            if(ending)return;
            getSystemService(NotificationManager.class).notify(21,notice("Локальный VPN включён · "+Settings.MODES[mode]));
            state=2;
            issue="Сетевой модуль остановился. Включите VPN заново.";
            while(!ending){
                if(!proxy.isAlive() || !TProxyIsRunning())throw new IOException();
                long[] stats=TProxyGetStats();up=stats[1];down=stats[3];
                Thread.sleep(800);
            }
        } catch(InterruptedException ignored) {
        } catch(Exception|LinkageError e){if(!ending)error=issue;}
        finally{
            state=3;
            if(started)TProxyStopService();
            if(tun!=null)try{tun.close();}catch(IOException ignored){}
            if(proxy!=null)proxy.destroyForcibly();
            ui.post(()->{worker=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();state=0;});
        }
    }
}
