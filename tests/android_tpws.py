"""Run from project directory with an Android x86_64 emulator via adb.
Only a local echo server on the emulator host participates in this test."""
import subprocess as sp,socket,threading,os,secrets,struct,time,sys
def adb(*args):return sp.check_output(['adb',*args],text=True).strip()
def recv(s,n):
    out=b''
    while len(out)<n:
        b=s.recv(n-len(out))
        if not b:break
        out+=b
    return out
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
for i in range(3):
    args=' '.join(sp.check_output(['java','-cp','build','local.zm.plus.PrintArgs',str(i),str(i)],text=True).splitlines()[1:])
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
            body=os.urandom(65536)
            c.sendall(body)
            assert recv(c,len(body))==body
        print(strategy,"anonymous access rejected, wrong key rejected, 64 KiB OK",flush=True)
    finally:
        adb("forward","--remove","tcp:"+str(fwd))
        p.terminate()
