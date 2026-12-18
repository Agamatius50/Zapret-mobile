"""Run the app's network probes against local SOCKS + TLS fixtures, without Internet access."""
from pathlib import Path
import base64, hashlib, socket, ssl, subprocess as sp, tempfile, threading, queue

with tempfile.TemporaryDirectory() as work:
    tmp=Path(work)
    java=Path("src/local/zm/plus")
    sp.run(["javac","-encoding","UTF-8","-d",work,"tests/SelectionTest.java",
            java/"NetworkProbe.java",java/"StrategySearch.java"],check=True)
    names=["discord.com","gateway.discord.gg","www.youtube.com","i.ytimg.com"]
    key,cert,store=tmp/"server.key",tmp/"server.crt",tmp/"trust.p12"
    sp.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1",
            "-subj","/CN=Local fixture","-addext","subjectAltName="+",".join("DNS:"+n for n in names),
            "-keyout",key,"-out",cert],stderr=sp.PIPE,check=True)
    sp.run(["keytool","-importcert","-noprompt","-file",cert,"-keystore",store,
            "-storepass","local-test"],check=True)
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(cert,key)
    errors=queue.Queue()

    def read(conn,n):
        data=b""
        while len(data)<n:
            part=conn.recv(n-len(data))
            assert part
            data+=part
        return data

    def serve(listener):
        try:
            for name in names+["redirector.googlevideo.com"]:
                with listener.accept()[0] as raw:
                    raw.settimeout(6)
                    assert read(raw,3)==bytes([5,1,2])
                    raw.sendall(bytes([5,2]))
                    assert read(raw,36)==bytes([1,1,122,32])+b"0123456789abcdef"*2
                    raw.sendall(bytes([1,0]))
                    assert read(raw,10)==bytes([5,1,0,1,192,0,2,1,1,187])
                    raw.sendall(bytes([5,0,0,1,127,0,0,1,0,0]))
                    if name not in names:
                        try:
                            with ctx.wrap_socket(raw,server_side=True) as tls:
                                assert not tls.recv(1)
                        except (ssl.SSLError,ConnectionResetError):
                            pass
                        continue
                    with ctx.wrap_socket(raw,server_side=True) as tls:
                        request=b""
                        while b"\r\n\r\n" not in request:
                            request+=read(tls,1)
                        assert b"Host: "+name.encode()+b"\r\n" in request
                        assert b"Cookie:" not in request and b"Authorization:" not in request
                        if name=="discord.com":
                            body=b'{"url":"wss://gateway.discord.gg"}'
                            reply=(b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\n\r\n"
                                   +b"%x\r\n"%len(body)+body+b"\r\n0\r\n\r\n")
                        elif name=="gateway.discord.gg":
                            nonce=request.split(b"Sec-WebSocket-Key: ")[1].split(b"\r\n")[0]
                            accept=base64.b64encode(hashlib.sha1(nonce+b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest())
                            reply=b"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nSec-WebSocket-Accept: "+accept+b"\r\n\r\n"
                            hello=b'{"op":10,"d":{"heartbeat_interval":41250,"extra":"'+b'x'*100+b'"}}'
                            reply+=b"\x81\x7e"+len(hello).to_bytes(2,"big")+hello
                        elif name=="www.youtube.com":
                            reply=b"HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 1\r\n\r\nx"
                        else:
                            reply=b"HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: 98304\r\n\r\n\xff\xd8"+bytes(98302)
                        tls.sendall(reply)
        except Exception as e:
            errors.put(e)

    with socket.socket() as listener:
        listener.bind(("127.0.0.1",0))
        listener.listen()
        listener.settimeout(10)
        t=threading.Thread(target=serve,args=(listener,),daemon=True)
        t.start()
        sp.run(["java",f"-Djavax.net.ssl.trustStore={store}","-Djavax.net.ssl.trustStorePassword=local-test",
                "-cp",work,"local.zm.plus.SelectionTest",str(listener.getsockname()[1])],timeout=30,check=True)
        t.join(12)
        assert not t.is_alive()
        if not errors.empty():
            raise errors.get()
