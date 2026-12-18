package local.zm.plus;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.VpnService;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class Main extends Activity {
    static final int INK=0xff162647, MUTED=0xff526482, BLUE=0xff3255d9, MINT=0xff9af1d1, WHITE=0xffffffff;
    SharedPreferences p;
    LinearLayout root,card,apps;
    TextView title,details,action,mode,summary,help,discord,discordHelp,video,videoHelp,more;
    Switch tcp,dns,udpProfiles;
    TextView udpHelp;
    boolean expanded;
    Handler ui=new Handler(Looper.getMainLooper());
    int last=-1,selected;
    boolean pending;
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    GradientDrawable bg(int color,int r){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(r));return g;}
    LinearLayout box(boolean horizontal,int pad){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);l.setPadding(dp(pad),dp(pad),dp(pad),dp(pad));return l;
    }
    void add(LinearLayout parent,View child,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);parent.addView(child,lp);
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this); t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",0));t.setIncludeFontPadding(false);return t;
    }
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    void weight(LinearLayout l,View child){l.addView(child,new LinearLayout.LayoutParams(0,-2,1));}
    void button(TextView t,int color,int r){
        t.setGravity(Gravity.CENTER);t.setMinHeight(dp(52));pad(t,14,10);
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x235285d0),bg(color,r),null));
        t.setClickable(true);t.setFocusable(true);
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        p=Settings.prefs(this);
        ScrollView scroll=new ScrollView(this);
        scroll.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=35){
                Insets a=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(a.left,a.top,a.right,a.bottom);
            }
            return in;
        });
        root=box(false,18);scroll.addView(root,new ScrollView.LayoutParams(-1,-2));
        LinearLayout top=box(true,0);
        ImageView logo=new ImageView(this);logo.setImageResource(R.mipmap.launcher);top.addView(logo,dp(34),dp(34));
        TextView name=text("Zapret Mobile+",20,INK,true);pad(name,10,0);weight(top,name);
        TextView info=text("Справка",14,BLUE,true);button(info,0x00000000,16);pad(info,6,6);
        info.setOnClickListener(v->guide());top.addView(info);add(root,top,0);
        card=box(false,20);card.setBackground(bg(INK,24));add(root,card,12);
        TextView mark=text("ЛОКАЛЬНЫЙ VPN",11,MINT,true);mark.setLetterSpacing(0.13f);add(card,mark,0);
        title=text("",26,WHITE,true);add(card,title,9);
        details=text("",14,0xffcbd6ef,false);details.setMinLines(2);add(card,details,7);
        action=text("",17,INK,true);button(action,MINT,15);add(card,action,16);
        action.setOnClickListener(v->toggle());
        LinearLayout h=box(true,0);weight(h,text("Приложения",18,INK,true));
        summary=text("",13,MUTED,false);h.addView(summary);add(root,h,22);
        apps=box(false,0);apps.setBackground(bg(WHITE,18));add(root,apps,10);
        more=text("",14,BLUE,true);button(more,0x00000000,14);
        more.setOnClickListener(v->{expanded=!expanded;loadApps();refresh();});add(root,more,0);
        add(root,text("Подключение",18,INK,true),10);
        LinearLayout opts=box(false,16);opts.setBackground(bg(WHITE,18));add(root,opts,10);
        add(opts,text("Общий режим",14,MUTED,true),0);
        mode=picker("Общий режим","mode",Settings.MODES,Settings.DEFAULT_MODE);
        add(opts,mode,0);help=text("",14,MUTED,false);add(opts,help,0);
        divider(opts);
        add(opts,text("Видео YouTube",14,MUTED,true),16);
        video=picker("Видео YouTube","video",Settings.VIDEO,0);
        add(opts,video,0);videoHelp=text("",14,MUTED,false);add(opts,videoHelp,0);
        divider(opts);
        add(opts,text("Discord",14,MUTED,true),16);
        discord=picker("Режим для Discord","discord",Settings.DISCORD,0);
        add(opts,discord,0);discordHelp=text("",14,MUTED,false);add(opts,discordHelp,0);renderMode();
        divider(opts);
        tcp=option("Предпочитать TCP","tcp",Settings.DEFAULT_TCP);add(opts,tcp,3);
        add(opts,text("Отключает UDP на порту 443 у всех выбранных приложений. Если пропала связь, выключите эту опцию.",13,MUTED,false),0);
        divider(opts);
        udpProfiles=option("UDP Flowseal · эксперимент","udp_profiles",false);
        add(opts,udpProfiles,3);
        udpHelp=text("",13,MUTED,false);add(opts,udpHelp,0);
        divider(opts);
        dns=option("Google Public DNS","public_dns",false);add(opts,dns,3);
        add(opts,text("Если каналы не загружаются, попробуйте сменить DNS. Запросы имён сайтов от выбранных приложений могут поступать в Google без шифрования.",13,MUTED,false),0);
        TextView foot=text("Версия "+BuildInfo.VERSION+"   ·   zapret / tpws",12,MUTED,false);foot.setGravity(Gravity.CENTER);add(root,foot,19);
        setContentView(scroll);
    }
    void divider(LinearLayout opts) {
        View line=new View(this);line.setBackgroundColor(0xffe2e8f2);
        add(opts,line,15);line.getLayoutParams().height=dp(1);
    }
    TextView picker(String label,String key,String[] choices,int initial){
        TextView t=text("",17,BLUE,true);t.setGravity(Gravity.CENTER_VERTICAL);t.setMinHeight(dp(48));
        t.setFocusable(true);
        t.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(choices,Settings.choice(p,key,choices,initial),(d,i)->{
            if(Tunnel.state==0&&!pending)p.edit().putInt(key,i).apply();
            d.dismiss();renderMode();
        }).setNegativeButton("Отмена",null).show());
        return t;
    }
    Switch toggleView(){
        Switch sw=new Switch(this);
        int[][] states={{android.R.attr.state_checked},{}};
        sw.setThumbTintList(new android.content.res.ColorStateList(states,new int[]{BLUE,0xff8a98ae}));
        sw.setTrackTintList(new android.content.res.ColorStateList(states,new int[]{0xffb9ccff,0xffe3e9f2}));
        sw.setMinHeight(dp(48));sw.setMinWidth(dp(48));
        return sw;
    }
    Switch option(String label,String key,boolean initial){
        Switch sw=toggleView();sw.setText(label);sw.setTextSize(16);sw.setTextColor(INK);
        sw.setSwitchPadding(dp(8));sw.setChecked(p.getBoolean(key,initial));
        sw.setOnCheckedChangeListener((v,c)->{p.edit().putBoolean(key,c).apply();refresh();});return sw;
    }
    void renderMode(){
        int i=Settings.choice(p,"mode",Settings.MODES,Settings.DEFAULT_MODE);
        mode.setText(Settings.MODES[i]+"  ▾");help.setText(Settings.HELP[i]);
        mode.setContentDescription("Общий режим. "+Settings.MODES[i]);
        int d=Settings.choice(p,"discord",Settings.DISCORD,0);
        discord.setText(Settings.DISCORD[d]+"  ▾");discordHelp.setText(Settings.DISCORD_HELP[d]);
        discord.setContentDescription("Discord. "+Settings.DISCORD[d]);
        int v=Settings.choice(p,"video",Settings.VIDEO,0);
        video.setText(Settings.VIDEO[v]+"  ▾");videoHelp.setText(Settings.VIDEO_HELP[v]);
        video.setContentDescription("Видео YouTube. "+Settings.VIDEO[v]);
    }
    void loadApps(){
        apps.removeAllViews();
        int hidden=0;
        for(int i=0;i<Settings.APPS.length;i++){
            int idx=i;
            boolean found=Settings.installed(this,i);
            if(!found && i>3){hidden++;if(!expanded)continue;}
            LinearLayout row=box(true,0);pad(row,16,4);row.setMinimumHeight(dp(56));
            ImageView icon=new ImageView(this);row.addView(icon,dp(28),dp(28));
            try{icon.setImageDrawable(getPackageManager().getApplicationIcon(Settings.APPS[i][0]));}
            catch(Exception e){icon.setImageResource(R.drawable.status);icon.setColorFilter(0xffaebad0);}
            TextView t=text(Settings.APPS[i][1],16,found?INK:MUTED,true);pad(t,12,3);weight(row,t);
            if(found){
                Switch sw=toggleView();sw.setChecked(Settings.enabled(this,i));sw.setContentDescription(Settings.APPS[i][1]);
                sw.setOnCheckedChangeListener((v,c)->{p.edit().putBoolean(Settings.APPS[idx][0],c).apply();refresh();});
                row.addView(sw);row.setOnClickListener(v->{if(sw.isEnabled())sw.toggle();});row.setFocusable(true);
            }else row.addView(text("Недоступно",12,MUTED,false));
            add(apps,row,0);
        }
        more.setVisibility(hidden>0?View.VISIBLE:View.GONE);
        more.setText(expanded?"Скрыть недоступные":"Ещё приложения ("+hidden+")  ▾");
    }
    void refresh(){
        int s=Tunnel.state;last=s;
        boolean scoped=true,hasDiscord=false;
        selected=0;
        for(int i=0;i<Settings.APPS.length;i++) if(Settings.enabled(this,i)){
            selected++;
            scoped &= Settings.supportsUdpProfile(Settings.APPS[i][0]);
            hasDiscord |= "com.discord".equals(Settings.APPS[i][0]);
        }
        summary.setText("Выбрано  "+selected);
        boolean editable=s==0&&!pending;
        tcp.setEnabled(editable);dns.setEnabled(editable);
        udpProfiles.setEnabled(editable && scoped && selected>0);
        String scope="Только для YouTube, YouTube Music и Discord. Снимите отметки с остальных приложений.";
        String effect=tcp.isChecked() ? (hasDiscord ? "Только голос Discord. Для QUIC выключите «Предпочитать TCP»." :
            "QUIC заблокирован. Выключите «Предпочитать TCP», чтобы включить обработку UDP.") :
            "Для QUIC"+(hasDiscord ? " и голоса Discord." : ".");
        udpHelp.setText(!scoped || selected==0 ? "Неактивно. "+scope :
            effect+" Добавляет один пакет в начале подходящего UDP-соединения. Может ухудшить связь.");
        for(TextView view:new TextView[]{mode,discord,video}){
            view.setEnabled(editable);view.setTextColor(editable?BLUE:INK);
        }
        for(int i=0;i<apps.getChildCount();i++){
            LinearLayout row=(LinearLayout)apps.getChildAt(i);
            if(row.getChildAt(2) instanceof Switch){
                row.setEnabled(editable);row.getChildAt(2).setEnabled(editable);
            }
        }
        title.setText(new String[]{"Выключен","Запуск…","Включён","Отключение…"}[s]);
        action.setText(s==0?"Включить":s==2?"Отключить":"Подождите…");
        action.setEnabled(!pending&&(s==2||s==0&&selected>0)); action.setAlpha(action.isEnabled()?1f:0.55f);
        if(s==0)details.setText(!Tunnel.error.isEmpty()?Tunnel.error:selected==0?"Выберите приложение из списка ниже.":"Только для отмеченных приложений. Внешний VPN-сервер не используется.");
        else if(s==2)stats();else details.setText("Настройки доступны после отключения.");
    }
    String size(long n){return android.text.format.Formatter.formatShortFileSize(this,n);}
    void stats(){
        details.setText("↓  "+size(Tunnel.down)+"     ↑  "+size(Tunnel.up)+
            "\nРазделено ClientHello  "+Tunnel.splitHellos+"   ·   ServerHello  "+Tunnel.serverHellos);
    }
    final Runnable tick=new Runnable(){public void run(){if(last!=Tunnel.state)refresh();else if(last==2)stats();ui.postDelayed(this,650);}};
    @Override protected void onResume(){super.onResume();loadApps();refresh();ui.post(tick);}
    @Override protected void onPause(){ui.removeCallbacks(tick);super.onPause();}
    void toggle(){
        try{
            if(Tunnel.state==2){startService(new Intent(this,Tunnel.class).setAction(Tunnel.STOP));return;}
            if(Tunnel.state!=0||selected==0||pending)return;
            Tunnel.error="";
            Intent i=VpnService.prepare(this);
            if(i==null)launch();else startActivityForResult(i,42);
        }catch(Exception e){Tunnel.error="Android не разрешил запуск. Проверьте настройки VPN.";refresh();}
    }
    void launch(){
        pending=true;refresh();
        try{startForegroundService(new Intent(this,Tunnel.class));}
        catch(Exception e){Tunnel.error="Не удалось запустить VPN. Проверьте системные ограничения.";}
        ui.postDelayed(()->{pending=false;refresh();},950);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==42){if(result==RESULT_OK)launch();else{Tunnel.error="Запрос VPN отменён. Чтобы повторить, нажмите «Включить».";refresh();}}
    }
    void guide(){
        new AlertDialog.Builder(this).setTitle("Проверка подключения").setMessage(
        "1. Отметьте нужные приложения. Нажмите «Включить» и подтвердите запрос Android. Одновременно в этом профиле работает один VPN.\n\n"+
        "2. Если у Discord растёт только ClientHello, проверьте «Discord · ALT», затем «Discord · ALT2». Включите «Предпочитать TCP». Для медленного видео попробуйте «Видео · Disorder» и «Видео · ALT2» по очереди.\n\n"+
        "3. Для отдельной проверки QUIC выберите только YouTube, выключите «Предпочитать TCP» и включите «UDP Flowseal». При ухудшении связи отключите эксперимент. Для звонков Discord этот режим также обрабатывает начало голосовых UDP-соединений.\n\n"+
        "4. После каждой смены режима полностью закройте и заново откройте проверяемое приложение. Для сравнения можно проверить Wi-Fi и мобильную сеть отдельно.\n\n"+
        "ClientHello показывает, сколько первых TLS-сообщений прокси отправил частями. ServerHello показывает, сколько из них получили начало ответа TLS. Это общие счётчики за сеанс. Для проверки одного сервиса выберите только его. Ответ ещё не означает, что загрузка завершится.\n\n"+
        "Голос, видеозвонки и соединения напрямую по IP могут оставаться недоступны. Внешний IP не меняется. Приложение не расшифровывает HTTPS. Автообновления нет.").setPositiveButton("Понятно",null).show();
    }
}
