package local.zm.plus;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import java.io.*;

final class Settings {
    static final String[][] APPS={
        {"com.google.android.youtube","YouTube"},
        {"com.discord","Discord"},
        {"com.instagram.android","Instagram"},
        {"com.whatsapp","WhatsApp"},
        {"com.whatsapp.w4b","WhatsApp Business"},
        {"com.instagram.lite","Instagram Lite"},
        {"org.telegram.messenger","Telegram"},
        {"org.telegram.messenger.web","Telegram (с сайта)"},
        {"org.thunderdog.challegram","Telegram X"},
        {"com.facebook.katana","Facebook"},
        {"com.facebook.lite","Facebook Lite"},
        {"com.facebook.orca","Messenger"},
        {"com.instagram.barcelona","Threads"},
        {"com.twitter.android","X (Twitter)"},
        {"org.thoughtcrime.securesms","Signal"},
        {"com.viber.voip","Viber"},
        {"com.snapchat.android","Snapchat"},
        {"com.linkedin.android","LinkedIn"},
        {"com.google.android.apps.youtube.music","YouTube Music"},
        {"com.android.chrome","Chrome"},
        {"org.mozilla.firefox","Firefox"},
    };
    static final int DEFAULT_MODE=1;
    static final boolean DEFAULT_TCP=false;
    static final String[] VIDEO={"Как у остальных","Видео · Disorder","Видео · Disorder 2","Видео · ALT2"};
    static final String[] VIDEO_HELP={
        "Видеопотоки YouTube используют общий режим.",
        "Две точки разделения из режима WS Disorder для googlevideo.com. Возможна дополнительная задержка.",
        "Четыре точки разделения для googlevideo.com. Попробуйте, если первый режим не помог.",
        "Разделение после второго байта без изменения порядка. Для сравнения скорости."
    };
    static final String[] DISCORD={"Отдельный TLS", "Разделение TCP", "Как у остальных","Discord · ALT","Discord · ALT2"};
    static final String[] DISCORD_HELP={
        "Для подключения и загрузки каналов Discord. У YouTube останется общий режим.",
        "Пробуйте, если Discord зависает при подключении. Правила для других сервисов не меняются.",
        "Для Discord применяется общий режим подключения.",
        "Точки разделения ALT с имитацией изменения порядка TCP. Отдельное правило для discord.media.",
        "Разделение после второго байта. Отдельное правило для discord.media."
    };
    static final String[] MODES={"Основной","Разделение TLS","Совместимость"};
    static final String[] HELP={"Разделяет первое сообщение по имени сайта.","Делит приветствие TLS на две записи. Попробуйте, если видео не запускается.","Делит сообщение после первого байта. Попробуйте, если другие режимы мешают загрузке."};
    static final String[] LISTS={"list-general.txt","list-google.txt","list-exclude.txt","ipset-exclude.txt","list-discord.txt","list-mobile.txt"};
    static SharedPreferences prefs(Context c){ return c.getSharedPreferences("prefs",0); }
    static File prepareLists(Context c) throws IOException {
        for(String name:LISTS){
            try(InputStream in=c.getAssets().open(name); FileOutputStream out=c.openFileOutput(name,Context.MODE_PRIVATE)){
                byte[] buf=new byte[4096]; int n;
                while((n=in.read(buf))>0)out.write(buf,0,n);
            }
        }
        return c.getFilesDir();
    }

    static final class Link {
        final Network network;
        final String id,label;
        Link(Network net,String id,String label){this.network=net;this.id=id;this.label=label;}
        boolean same(Link other){
            return other!=null && network.equals(other.network) && id.equals(other.id);
        }
        SharedPreferences store(Context c){return c.getSharedPreferences("tune_"+id,0);}
    }

    static Link link(Context c){
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        Network n=cm.getActiveNetwork();
        if(n==null)return null;
        NetworkCapabilities caps=cm.getNetworkCapabilities(n);
        if(caps==null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))return null;
        boolean mobile=caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
        if(mobile){
            try{
                TelephonyManager tm=c.getSystemService(TelephonyManager.class);
                int data=SubscriptionManager.getDefaultDataSubscriptionId();
                if(tm!=null && SubscriptionManager.isValidSubscriptionId(data))
                    tm=tm.createForSubscriptionId(data);
                String code=tm==null ? "" : tm.getNetworkOperator();
                if(code!=null && code.matches("[0-9]{5,6}"))
                    return new Link(n,"cell_"+code,"Оператор "+code);
            }catch(SecurityException|UnsupportedOperationException ignored){}
        }
        // No SSID, location or SIM identifiers. A Wi-Fi result belongs only
        // to this connection, not every access point with the same name.
        int boot=android.provider.Settings.Global.getInt(c.getContentResolver(),
                android.provider.Settings.Global.BOOT_COUNT,0);
        return new Link(n,"net_"+boot+"_"+n.getNetworkHandle(),
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":mobile?"Мобильная сеть":"Текущая сеть");
    }

    static SharedPreferences profile(Context c){
        Link link=link(c);
        if(link!=null){
            SharedPreferences saved=link.store(c);
            if(saved.getBoolean("active",false))return saved;
        }
        return prefs(c);
    }
    static int choice(SharedPreferences prefs, String key, String[] choices, int fallback){
        Object value=prefs.getAll().get(key);
        if(!(value instanceof Integer))return fallback;
        int index=(Integer)value;
        return index>=0 && index<choices.length ? index : fallback;
    }
    static boolean installed(Context c,int i){
        try{return c.getPackageManager().getApplicationInfo(APPS[i][0],0).enabled;}
        catch(PackageManager.NameNotFoundException e){return false;}
    }
    static boolean enabled(Context c,int i){return prefs(c).getBoolean(APPS[i][0],i<2)&&installed(c,i);}
    static boolean supportsUdpProfile(String pkg){
        return "com.discord".equals(pkg) || "com.google.android.youtube".equals(pkg)
            || "com.google.android.apps.youtube.music".equals(pkg);
    }
}
