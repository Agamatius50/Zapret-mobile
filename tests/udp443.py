"""Nonprivileged Linux check of the UDP/443 switch with a simulated TUN.
Call with path to the host shared library as argument. Only sends to loopback."""
import subprocess,sys,os,ctypes,threading,socket as s,time,struct
if len(sys.argv)==2:
    for mode in ('0','1'):
        r=subprocess.run([sys.executable,__file__,sys.argv[1],mode],capture_output=True,check=True)
        sessions=r.stderr.decode().count('socks5 session udp new')
        assert sessions==(2 if mode=='0' else 1),r.stderr
        print("prefer-tcp="+mode+", sessions for UDP ports 443 and 54322:",sessions)
    sys.exit(0)
lib=ctypes.CDLL(sys.argv[1])
tx,rx=s.socketpair(s.AF_UNIX,s.SOCK_DGRAM)
cfg=f"""tunnel:
  mtu: 1500
socks5:
  address: 127.0.0.1
  port: 24047
  udp: udp
  prefer-tcp: {sys.argv[2]}
misc:
  log-file: stderr
  log-level: debug
  task-stack-size: 86016
""".encode()
thread=threading.Thread(target=lib.hev_socks5_tunnel_main_from_str,args=(cfg,len(cfg),rx.fileno()),daemon=True)
thread.start()
time.sleep(.25)
for port in (443,54322):
    tx.send(bytes([69,0,0,33,0,1,0,0,64,17,0,0,10,77,0,1,127,0,0,2])+struct.pack("!HHHH",49160,port,13,0)+b'hello')
    time.sleep(.1)
stats=(ctypes.c_size_t*4)()
lib.hev_socks5_tunnel_stats(*[ctypes.byref(stats,i*ctypes.sizeof(ctypes.c_size_t)) for i in range(4)])
assert stats[0]==2
lib.hev_socks5_tunnel_quit();thread.join(2)
assert not thread.is_alive()
