"""Run from project directory with an Android x86_64 emulator via adb.
Only a local echo server on the emulator host participates in this test."""
import subprocess as sp,socket,threading,os,secrets,struct,time,sys,ssl,queue
def adb(*args):return sp.check_output(['adb',*args],text=True).strip()
def recv(s,n):
    out=b''
    while len(out)<n:
        b=s.recv(n-len(out))
        if not b:break
        out+=b
    return out

def hello(host):
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    # Make the first TLS record larger than a typical TCP segment.
    ctx.set_alpn_protocols(["h2"]+[str(i)+"a"*199 for i in range(8)])
    output=ssl.MemoryBIO()
    session=ctx.wrap_bio(ssl.MemoryBIO(),output,server_hostname=host)
    try:
        session.do_handshake()
    except ssl.SSLWantReadError:
        pass
    data=output.read()
    assert 1460<len(data)==5+int.from_bytes(data[3:5],"big")
    return data

def read_record(server):
    header=recv(server,5)
    assert len(header)==5 and header[:1]==b'\x16',header
    length=int.from_bytes(header[3:5],"big")
    body=recv(server,length)
    assert len(body)==length
    return header+body

def check_stream(client,server,host,cut):
    data=hello(host)
    if cut:
        client.sendall(data[:cut])
        time.sleep(.15)
    client.sendall(data[cut:])
    record=read_record(server)
    payload=record[5:]
    split=len(payload)<len(data)-5
    if split:
        payload+=read_record(server)[5:]
    assert payload==data[5:], "ClientHello payload corrupted"
    # Synthetic response prefix for testing the two counters, not a TLS session.
    for piece in (b"\x16\x03",b"\x03\x00\x04\x02\x00\x00\x00"):
        server.sendall(piece)
        assert recv(client,len(piece))==piece
    print(f"{host}: {len(data)} bytes, first write={cut or len(data)}, TLS records={1+split}",flush=True)
    return split

def stream_tests(connect,key,events,tls,video,discord):
    # 10.0.2.2 maps to the CI runner's loopback. Keep the port and profile
    # selection unchanged and avoid sending any traffic to the named sites.
    failures=[]
    with socket.socket() as test:
        test.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1)
        test.bind(("127.0.0.1",8443))
        test.listen(1)
        test.settimeout(8)
        if video:
            rules={"r3.googlevideo.com":(1,{1:3,2:5,3:2}[video]),
                   "cdn.discord.media":(2,4 if discord==3 else 2),
                   "gateway.discord.gg":(3,4 if discord==3 else 2)}
        else:
            rules={"www.youtube.com":(3,3),"gateway.discord.gg":(1,4)}
        for host in (*rules,"example.org",None):
            for cut in ((1360,) if video and host else (0,1,1360) if host else (0,)):
                with connect() as client:
                    client.sendall(bytes([5,1,2]))
                    assert recv(client,2)==bytes([5,2])
                    client.sendall(bytes([1,1,122,32])+key)
                    assert recv(client,2)==bytes([1,0])
                    client.sendall(bytes([5,1,0,1,10,0,2,2])+struct.pack("!H",8443))
                    reply=recv(client,10)
                    assert reply[:2]==bytes([5,0]),reply
                    with test.accept()[0] as server:
                        server.settimeout(5)
                        if host is None:
                            # Ambiguous one-byte non-TLS message must not stall.
                            client.sendall(b"\x16")
                            assert recv(server,1)==b"\x16"
                            server.sendall(b"ok")
                            assert recv(client,2)==b"ok"
                            continue
                        split=check_stream(client,server,host,cut)
                        if split!=(tls and host!="example.org"):
                            failures.append((host,cut))
                        if host!="example.org":
                            profile,writes=rules[host]
                            event=events.get(timeout=3)
                            assert event==f"ZM_SPLIT {profile} {writes} {1+tls}",event
                            assert events.get(timeout=3)=="ZM_SERVER_HELLO"
                            print(event,"ServerHello detected",flush=True)
    assert not failures,("Unexpected TLS record layout",failures)
    assert events.empty(),"Unlisted traffic triggered a profile"

def collect_events(stream,events):
    for line in stream:
        if line.startswith(b'ZM_'):
            events.put(line.decode().strip())
listener=socket.socket()
listener.bind(('127.0.0.1',0));listener.listen(5);listener.settimeout(30)
def echo():
    with listener.accept()[0] as c:
        while True:
            d=c.recv(8192)
            if not d:break
            c.sendall(d)
adb('push','build/lib/x86_64/libtpws.so','/data/local/tmp/testtpws')
adb('push','assets/.','/data/local/tmp/')
sp.run(['javac','-d','build','src/local/zm/plus/Profiles.java','tests/PrintArgs.java'],check=True)
for i,discord,video in [(0,0,0),(1,1,0),(2,2,0),(1,0,0),(0,1,0),(0,3,1),(0,3,2),(0,4,3)]:
    probe=i!=discord
    if probe:
        if "--auth-only" in sys.argv: break
        # Only the emulator scratch copy is changed. The APK correctly excludes
        # private addresses, including the host alias 10.0.2.2.
        adb("shell","sed -i '/^10[.]0[.]0[.]0\\/8/d' /data/local/tmp/ipset-exclude.txt")
    args=' '.join(sp.check_output(['java','-cp','build','local.zm.plus.PrintArgs',str(i),str(discord),str(video)],text=True).splitlines()[1:])
    if video:
        # The local listener uses an unprivileged port. The production 443
        # filter and negative 8443 case are exercised in profiles.py.
        args=args.replace('--filter-tcp=443 ','--filter-tcp=8443 ',1)
    strategy=str(i)
    key=secrets.token_hex(16).encode()
    p=sp.Popen(['adb','shell','-T','cd /data/local/tmp; chmod 755 testtpws; timeout 40 ./testtpws '+args],stdin=sp.PIPE,stdout=sp.PIPE)
    p.stdin.write(key);p.stdin.flush()
    port=None
    for line in p.stdout:
        if line.startswith(b'ZM_READY '):port=int(line.split()[1]);break
    assert port
    fwd=int(adb("forward","tcp:0","tcp:"+str(port)))
    def conn():return socket.create_connection(('127.0.0.1',fwd),timeout=12)
    try:
        if probe:
            print(f"Testing general={i}, Discord={discord}, video={video}",flush=True)
            events=queue.Queue()
            threading.Thread(target=collect_events,args=(p.stdout,events),daemon=True).start()
            stream_tests(conn,key,events,i==1,video,discord)
            continue
        with conn() as c:
            c.sendall(bytes([5,1,0]))
            assert recv(c,2)!=bytes([5,0])
        with conn() as c:
            c.sendall(bytes([5,1,2]))
            assert recv(c,2)==bytes([5,2])
            c.sendall(bytes([1,1,122,32])+b'X'*32)
            assert recv(c,2)!=bytes([1,0])
        with conn() as c:
            c.sendall(bytes([5,1,2]))
            assert recv(c,2)==bytes([5,2])
            c.sendall(bytes([1,1,122,32])+key)
            assert recv(c,2)==bytes([1,0])
            if "--auth-only" in sys.argv:
                print(strategy,"anonymous access rejected, wrong key rejected, valid key accepted",flush=True)
                continue
            threading.Thread(target=echo,daemon=True).start()
            c.sendall(bytes([5,1,0,1,10,0,2,2])+struct.pack("!H",listener.getsockname()[1]))
            response=recv(c,10)
            assert response[:2]==bytes([5,0]),response
            body=os.urandom(2*1024*1024)
            sender=threading.Thread(target=c.sendall,args=(body,),daemon=True)
            sender.start()
            with c.makefile('rb') as data:
                assert data.read(len(body))==body
            sender.join(3)
            assert not sender.is_alive()
        print(strategy,"anonymous access rejected, wrong key rejected, 2 MiB OK",flush=True)
    finally:
        adb("forward","--remove","tcp:"+str(fwd))
        p.terminate()
        p.wait(timeout=5)
        if probe:
            adb("push","assets/ipset-exclude.txt","/data/local/tmp/ipset-exclude.txt")
