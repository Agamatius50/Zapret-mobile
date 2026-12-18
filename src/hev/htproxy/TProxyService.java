package hev.htproxy;
public final class TProxyService {
    static { System.loadLibrary("hev-socks5-tunnel"); }
    // Pass the session configuration directly to JNI. Never persist its credentials.
    public static native boolean TProxyStartService(String configYaml,int fd);
    public static native boolean TProxyStopService();
    public static native boolean TProxyIsRunning();
    public static native long[] TProxyGetStats();
}
