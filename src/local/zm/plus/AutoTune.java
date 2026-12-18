package local.zm.plus;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.DnsResolver;
import android.os.CancellationSignal;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLException;
import static local.zm.plus.NetworkProbe.Target;
import static local.zm.plus.StrategySearch.Group;

final class AutoTune implements Runnable, StrategySearch.Tester {
    static volatile AutoTune active;
    static volatile String notice="";
    static volatile int revision;
    volatile String progress="Подготовка…";
    private final Context app;
    private final Settings.Link link;
    private final Thread worker=new Thread(this,"strategy-test");
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private final Map<Target,InetAddress> addresses=new EnumMap<>(Target.class);
    private final Set<Group> limited=EnumSet.noneOf(Group.class);
    private final StringBuilder report=new StringBuilder();
    private static final class NoSplit extends IOException {}
    private volatile NetworkProbe probe;
    private volatile boolean cancelled;
    private File dir;
    private int index;

    private AutoTune(Context app,Settings.Link link){this.app=app;this.link=link;}

    static synchronized void start(Context context){
        if(active!=null || Tunnel.state!=0)return;
        Settings.Link link=Settings.link(context);
        if(link==null){
            notice="Нет доступной сети. Проверьте подключение и отключите другие VPN.";
            revision++;
            return;
        }
        notice="";
        active=new AutoTune(context.getApplicationContext(),link);
        active.worker.start();
    }

    synchronized void cancel(){
        cancelled=true;
        progress="Остановка…";
        worker.interrupt();
        NetworkProbe p=probe;
        if(p!=null)p.cancel();
    }

    private void check() throws InterruptedException {
        if(cancelled || Thread.currentThread().isInterrupted() || Tunnel.state!=0 ||
                !link.same(Settings.link(app)))throw new InterruptedException();
    }

    // One address per host and test run, so a DNS rotation cannot pick a
    // different CDN server for every profile. No overrides to Android's DNS.
    private InetAddress address(Target target) throws InterruptedException,UnknownHostException {
        if(!addresses.containsKey(target)){
            ArrayBlockingQueue<List<InetAddress>> queue=new ArrayBlockingQueue<>(1);
            CancellationSignal signal=new CancellationSignal();
            try{
                DnsResolver.getInstance().query(link.network,target.host,0,Runnable::run,signal,
                    new DnsResolver.Callback<List<InetAddress>>(){
                        public void onAnswer(List<InetAddress> list,int code){queue.offer(list);}
                        public void onError(DnsResolver.DnsException e){queue.offer(Collections.emptyList());}
                    });
                List<InetAddress> list=queue.poll(5,TimeUnit.SECONDS);
                InetAddress chosen=null;
                if(list!=null)for(InetAddress ip:list){
                    if(ip.isLoopbackAddress() || ip.isLinkLocalAddress() || ip.isAnyLocalAddress() ||
                       ip.isSiteLocalAddress() || ip.isMulticastAddress())continue;
                    chosen=ip;
                    if(ip instanceof Inet4Address)break;
                }
                addresses.put(target,chosen);
            }finally{signal.cancel();}
        }
        InetAddress ip=addresses.get(target);
        if(ip==null)throw new UnknownHostException(target.host);
        return ip;
    }

    private long request(LocalProxy proxy,Target target,Semaphore splits) throws IOException,InterruptedException {
        check();
        InetAddress ip=address(target);
        check();
        NetworkProbe p=new NetworkProbe();
        probe=p;
        ScheduledFuture<?> deadline=timer.schedule(p::cancel,8,TimeUnit.SECONDS);
        try{
            long ms=p.request(proxy.port,proxy.key,target,ip);
            // A successful direct pass-through does not validate the proposed rule.
            if(!splits.tryAcquire(1,TimeUnit.SECONDS))throw new NoSplit();
            return ms;
        }finally{
            deadline.cancel(false);
            probe=null;
        }
    }

    private static String speed(long ms){
        return String.format(Locale.ROOT,"%.2f Мбит/с",NetworkProbe.SAMPLE*8.0/(1000*ms));
    }

    @Override public long trial(Group group,int mode,int discord,int video,int round)
            throws InterruptedException {
        check();
        String name=group==Group.DISCORD ? "Discord · "+Settings.DISCORD[discord] :
            group==Group.WEB ? "YouTube · "+Settings.MODES[mode] :
            "Googlevideo · "+(video==0 ? Settings.MODES[mode] : Settings.VIDEO[video]);
        if(round==1){
            index++;
            report.append('\n').append(name).append("  ");
        }else report.append(" / ");
        progress=index+" из 14   ·   "+round+"/2\n"+name;
        if(limited.contains(group)){report.append("лимит");return 0;}
        Target target=group==Group.WEB?Target.WEB:group==Group.VIDEO?Target.VIDEO:Target.API;
        Semaphore splits=new Semaphore(0);
        try(LocalProxy proxy=new LocalProxy(app.getApplicationInfo().nativeLibraryDir+"/libtpws.so",
                dir,mode,discord,video,line->{if(line.startsWith("ZM_SPLIT "))splits.release();})){
            long ms=request(proxy,target,splits);
            if(group==Group.WEB){
                target=Target.IMAGE;
                ms=request(proxy,target,splits);
            }else if(group==Group.DISCORD){
                target=Target.GATEWAY;
                ms+=request(proxy,target,splits);
            }
            report.append(group==Group.WEB ? speed(ms) : ms+" мс");
            return ms;
        }catch(NetworkProbe.RateLimit e){
            limited.add(group);
            report.append("HTTP 429");
        }catch(UnknownHostException e){
            report.append("DNS · ").append(target.host);
        }catch(IOException e){
            String reason=e instanceof NoSplit ? "правило не сработало" :
                e instanceof SSLException ? "TLS" :
                e instanceof SocketTimeoutException ? "тайм-аут" :
                e instanceof ConnectException ? "TCP" :
                e.getMessage()!=null && e.getMessage().matches("HTTP [0-9]{3}")?e.getMessage():"нет ответа";
            report.append(reason).append(" · ").append(target.host);
        }
        check();
        return 0;
    }

    private synchronized void save(StrategySearch.Result r) throws InterruptedException {
        check();
        String summary=link.label+"\n"+
            (r.youtubeOk() ? "YouTube · "+speed(r.webMs)+"\nGooglevideo · "+r.videoMs+" мс" :
               "YouTube · нет подтверждения")+"\n"+
            (r.discordMs>0 ? "Discord · API и Gateway за "+r.discordMs+" мс" :
                "Discord · нет подтверждения");
        SharedPreferences.Editor edit=link.store(app).edit();
        if(r.any()){
            edit.putInt("mode",r.mode).putInt("discord",r.discord).putInt("video",r.video)
                .putBoolean("active",true).putBoolean("tcp",true);
            report.append("\n\nВыбрано при проверке");
            if(r.youtubeOk())report.append("\nYouTube · ").append(Settings.MODES[r.mode])
                .append("\nGooglevideo · ").append(Settings.VIDEO[r.video]);
            if(r.discordMs>0)report.append("\nDiscord · ").append(Settings.DISCORD[r.discord]);
            summary+="\nПодтверждённые режимы сохранены.";
        }else summary+="\nПрежние настройки сохранены.";
        edit.putString("summary",summary).putString("report",report.toString()).apply();
    }

    @Override public void run(){
        try{
            check();
            dir=Settings.prepareLists(app);
            SharedPreferences p=Settings.profile(app);
            StrategySearch.Result result=StrategySearch.run(this,
                Settings.choice(p,"mode",Settings.MODES,Settings.DEFAULT_MODE),
                Settings.choice(p,"discord",Settings.DISCORD,0),
                Settings.choice(p,"video",Settings.VIDEO,0));
            save(result);
        }catch(InterruptedException e){
            notice=cancelled?"Проверка отменена.":"Сеть изменилась. Запустите проверку снова.";
        }catch(IOException|RuntimeException e){
            notice="Не удалось завершить проверку. Настройки не изменены.";
        }finally{
            timer.shutdownNow();
            active=null;
            revision++;
        }
    }
}
