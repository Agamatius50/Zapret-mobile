"""Loopback network tests using a datagram socket pair in place of /dev/tun.
On Linux run make shared within native/hev, set LD_LIBRARY_PATH to the
bin directories of its three dependencies, pass the path to the .so."""
import socket as s,threading,ctypes,os,struct,time,sys,secrets
pack=struct.pack
def checksum(data):
    data+=b'\0'*(len(data)%2)
    a=sum(struct.unpack("!%dH"%(len(data)//2),data))
    while a>>16:a=(a&65535)+(a>>16)
    return 65535-a
def ipv4(body,proto):
    header=pack("!BBHHHBBH4s4s",69,0,20+len(body),400,0,64,proto,0,src,dst)
    return header[:10]+pack("!H",checksum(header))+header[12:]+body
def udp(port,data):
    return ipv4(pack("!HHHH",49160,port,len(data)+8,0)+data,17)
def tcp(seq,ack,flags,msg=b''):
    head=pack("!HHIIBBHHH",41000,8443,seq,ack,80,flags,65535,0,0)
    check=checksum(src+dst+pack("!BBH",0,6,len(head)+len(msg))+head+msg)
    return ipv4(head[:16]+pack("!H",check)+head[18:]+msg,6)
def readn(c,n):
    out=b''
    while len(out)<n:
        b=c.recv(n-len(out))
        assert b
        out+=b
    return out
def local_socks(server,key):
    c,_=server.accept();c.settimeout(4)
    with c:
        assert readn(c,3)==bytes([5,1,2])
        c.sendall(bytes([5,2]))
        assert readn(c,36)==bytes([1,1,122,32])+key.encode()
        c.sendall(bytes([1,0]))
        assert readn(c,10)==bytes([5,1,0,1])+dst+pack('!H',8443)
        c.sendall(bytes([5,0,0,1])+dst+pack('!H',8443))
        assert readn(c,5)==b'hello'
        c.sendall(b'world')
        time.sleep(.15)
lib=ctypes.CDLL(sys.argv[1])
src=s.inet_aton("10.77.0.1");dst=s.inet_aton("127.0.0.2")
for i in range(3):
    tx,rx=s.socketpair(s.AF_UNIX,s.SOCK_DGRAM)
    tx.settimeout(2)
    srv=s.socket();srv.bind(('127.0.0.1',0));srv.listen(1);srv.settimeout(3)
    key=secrets.token_hex(16)
    cfg=f"""tunnel:
  mtu: 1500
socks5:
  address: 127.0.0.1
  port: {srv.getsockname()[1]}
  username: z
  password: '{key}'
  udp: udp
  prefer-tcp: {i%2}
misc:
  max-session-count: 380
  log-level: error
  log-file: null
  task-stack-size: 86016
  tcp-read-write-timeout: 600000
""".encode()
    thread=threading.Thread(target=lib.hev_socks5_tunnel_main_from_str,args=(cfg,len(cfg),rx.fileno()),daemon=True)
    thread.start()
    time.sleep(.15)
    try:
        for port in (0,0,443):
            with s.socket(s.AF_INET,s.SOCK_DGRAM) as sock:
                try: sock.bind(("127.0.0.2",port))
                except PermissionError:
                    if port!=443: raise
                    print("Skipped reserved UDP port 443")
                    continue
                sock.settimeout(.4)
                p=sock.getsockname()[1]
                for n in range(2):
                    payload=os.urandom(96+n*900)
                    tx.send(udp(p,payload))
                    if port==443 and i%2:
                        try:sock.recvfrom(1024)
                        except TimeoutError:continue
                        raise AssertionError("UDP/443 passed unexpectedly")
                    msg,peer=sock.recvfrom(2048);assert msg==payload
                    sock.sendto(msg,peer)
                    response=tx.recv(2048);assert response[28:]==payload and response[20:22]==pack("!H",p)
        print("UDP passed",i)
        worker=threading.Thread(target=local_socks,args=(srv,key),daemon=True);worker.start()
        tx.send(tcp(100,0,2));syn=tx.recv(2048);assert syn[33]&18==18
        ack=struct.unpack("!I",syn[24:28])[0]+1
        tx.send(tcp(101,ack,16));tx.send(tcp(101,ack,24,b'hello'))
        for _ in range(8):
            if tx.recv(2048).endswith(b'world'):break
        else:raise AssertionError("No TCP reply")
        tx.send(tcp(106,ack+5,20));worker.join(1)
        print("TCP and authenticated SOCKS passed",i)
    finally:
        lib.hev_socks5_tunnel_quit();thread.join(2)
        assert not thread.is_alive()
        srv.close();tx.close();rx.close()
print("Three start/stop cycles OK")
