package local.zm.plus;
import android.content.*;
import android.content.pm.PackageManager;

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
