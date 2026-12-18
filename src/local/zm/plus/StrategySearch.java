package local.zm.plus;

/** Each service has a different rule priority. Avoid a 3 x 4 x 5 product. */
final class StrategySearch {
    enum Group { WEB, VIDEO, DISCORD }
    interface Tester {
        // Milliseconds for each independent run. A failed trial returns zero.
        long trial(Group group,int mode,int discord,int video,int round) throws InterruptedException;
    }
    static final class Result {
        int mode,discord,video;
        long webMs,videoMs,discordMs;
        boolean youtubeOk(){return webMs>0 && videoMs>0;}
        boolean any(){return youtubeOk() || discordMs>0;}
    }

    private static long confirmed(Tester tester,Group group,int m,int d,int v) throws InterruptedException {
        long a=tester.trial(group,m,d,v,1);
        if(a<=0)return 0;
        long b=tester.trial(group,m,d,v,2);
        return b>0 ? Math.max(a,b) : 0;
    }

    static Result run(Tester tester,int mode,int discord,int video) throws InterruptedException {
        Result r=new Result();
        r.mode=mode;r.discord=discord;r.video=video;
        long[] web=new long[3];
        for(int m=0;m<3;m++){
            long time=confirmed(tester,Group.WEB,m,discord,video);
            web[m]=time;
            if(time>0 && (r.webMs==0 || time<r.webMs)){
                r.mode=m;r.webMs=time;
            }
        }
        int fastest=r.mode;
        for(int i=0;i<6;i++){
            int m=i<3 ? i : fastest;
            int v=i<3 ? 0 : i-2;
            long time=confirmed(tester,Group.VIDEO,m,discord,v);
            if(time>0 && web[m]>0 && (r.videoMs==0 || time+web[m]<r.videoMs+r.webMs)){
                r.video=v;r.videoMs=time;r.mode=m;r.webMs=web[m];
            }
        }
        if(!r.youtubeOk()){
            r.mode=mode;r.video=video;
        }
        for(int d=0;d<5;d++){
            long time=confirmed(tester,Group.DISCORD,r.mode,d,r.video);
            if(time>0 && (r.discordMs==0 || time<r.discordMs)){
                r.discord=d;r.discordMs=time;
            }
        }
        return r;
    }
}
