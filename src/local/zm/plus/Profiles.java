package local.zm.plus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Host-based rules. Android limits which apps reach this proxy. */
final class Profiles {
    private static final String BASE_PORTS = "80,443,2053,2083,2087,2096,8443";
    private static void filter(List<String> args, String ports, String... files) {
        args.add("--filter-tcp=" + ports);
        for (String file : files) args.add("--hostlist=" + file);
        args.add("--hostlist-exclude=list-exclude.txt");
        args.add("--ipset-exclude=ipset-exclude.txt");
    }
    private static void common(List<String> args, int mode) {
        if (mode == 1) args.add("--tlsrec=host+1");
        args.add(mode == 2 ? "--split-pos=1" : "--split-pos=1,midsld");
    }
    private static void domain(List<String> args, String ports, String host) {
        filter(args, ports);
        args.add("--hostlist-domains=" + host);
    }

    static List<String> command(String path,int mode,int discord) {
        return command(path,mode,discord,0);
    }

    static List<String> command(String path,int mode,int discord,int video) {
        List<String> args=new ArrayList<>(Arrays.asList(path,"--socks","--no-resolve",
                "--bind-addr=127.0.0.1","--port=1080","--nosplice","--maxconn=400"));
        // More specific rules go first. Mirror the split positions, not raw TCP headers.
        if (video != 0) {
            domain(args,"443","googlevideo.com");
            if (video == 3) {
                args.add("--split-pos=2");
            } else {
                args.add(video==1 ? "--split-pos=1,midsld-1" : "--split-pos=1,sld+2,midsld+2,endhost-3");
                args.add("--disorder=tls");
            }
            args.add("--new");
        }
        if (discord >= 3) {
            domain(args,"2053,2083,2087,2096,8443","discord.media");
            args.add(discord==3 ? "--split-pos=1,sld+1,midsld+1" : "--split-pos=2");
            args.add("--new");
        }
        filter(args, BASE_PORTS, "list-discord.txt");
        switch (discord) {
            case 0:
                args.add("--tlsrec=midsld");
                args.add("--split-pos=1,host+1,endhost-1");
                break;
            case 1:
                args.add("--split-pos=1,host,midsld");
                break;
            case 3:
                args.add("--split-pos=1,sld+1,midsld+1");
                args.add("--disorder=tls");
                break;
            case 4:
                args.add("--split-pos=2");
                break;
            default:
                common(args,mode);
        }
        args.add("--new");
        filter(args,BASE_PORTS + ",5222,5223,5228","list-mobile.txt");
        common(args,mode);
        args.add("--new");
        filter(args,BASE_PORTS,"list-general.txt","list-google.txt");
        common(args,mode);
        return args;
    }
}
