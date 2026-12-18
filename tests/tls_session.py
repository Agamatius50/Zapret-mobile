"""Pass generated ClientHello through the production parser and finish a real, local TLS session."""
import ssl, subprocess as sp, os, tempfile
from pathlib import Path

with tempfile.TemporaryDirectory() as tmp:
    key=str(Path(tmp)/'test.key')
    cert=str(Path(tmp)/'test.crt')
    hosts=['gateway.discord.gg','discord.com','i.instagram.com','g.whatsapp.net','www.youtube.com','example.org','r3.googlevideo.com','cdn.discord.media']
    sp.run(['openssl','req','-x509','-newkey','rsa:2048','-nodes','-days','1',
            '-subj','/CN=Local test only','-addext','subjectAltName='+','.join('DNS:'+host for host in hosts),
            '-keyout',key,'-out',cert],check=True,stderr=sp.PIPE)
    client=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    client.load_verify_locations(cert)
    server=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    server.load_cert_chain(cert,key)
    def handshake(conn):
        try: conn.do_handshake()
        except ssl.SSLWantReadError: return False
        return True
    def run(cmd,host):
        ci,co,si,so=[ssl.MemoryBIO() for _ in range(4)]
        a=client.wrap_bio(ci,co,server_hostname=host)
        b=server.wrap_bio(si,so,server_side=True)
        assert not handshake(a)
        h=co.read()
        pkt=sp.check_output(cmd,input=h,cwd='assets',env={**os.environ,'TEST_PORT':'8443' if host.endswith('.media') else '443','CHECK_HEX':'1'}).splitlines()[-1]
        si.write(bytes.fromhex(pkt.decode()))
        for _ in range(8):
            sb=handshake(b)
            ci.write(so.read())
            ca=handshake(a)
            si.write(co.read())
            if ca and sb: break
        assert ca and sb
        for sender,out,recv,inp in [(a,co,b,si),(b,so,a,ci)]:
            data=os.urandom(8192)
            assert sender.write(data)==len(data)
            inp.write(out.read())
            assert recv.read(len(data))==data
    count=0
    for mode in range(3):
        for discord in range(5):
            video=mode+1 if discord>=3 else 0
            argv=sp.check_output(['java','-cp','build/profiles','local.zm.plus.PrintArgs',str(mode),str(discord),str(video)],text=True).splitlines()
            cmd=[str(Path('build/check_profiles').resolve())]+argv[1:]
            for version in [ssl.TLSVersion.TLSv1_2,ssl.TLSVersion.TLSv1_3]:
                client.maximum_version=version
                for host in hosts:
                    run(cmd,host)
                    count+=1
    print(count,'local TLS sessions with certificate verification and bidirectional payloads passed')
