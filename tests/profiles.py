"""Use production Java options and the tpws parser with in-memory TLS. No external connections."""
import os,ssl,subprocess,itertools
from pathlib import Path
context=ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
def hello(name):
    out=ssl.MemoryBIO()
    con=context.wrap_bio(ssl.MemoryBIO(),out,server_hostname=name)
    try: con.do_handshake()
    except ssl.SSLWantReadError: pass
    return out.read()
def check(args,mode,discord,name,port,profile):
    pkt=hello(name)
    result=subprocess.check_output(args,input=pkt,cwd='assets',
             env={**os.environ,'TEST_PORT':str(port)}).decode().splitlines()[-1]
    tag,splits,newlen,rule=result.split()
    common=([2,2,1][mode],5 if mode==1 else 0)
    expected=[(0,0), [(3,5),(3,0),common][discord],common,common][profile]
    got=(int(splits),int(newlen)-len(pkt))
    assert tag=='RESULT' and int(rule)==profile and got==expected,(name,port,mode,discord,profile,expected,got,result)
targets={
  3:['www.youtube.com','r3.googlevideo.com','music.youtube.com','youtubei.googleapis.com'],
  1:['gateway.discord.gg','cdn.discordapp.com','discord.com','discord.media','media.discordapp.net','discordapp.com','discord.gg','dis.gd'],
  2:['i.instagram.com','scontent.cdninstagram.com','g.whatsapp.net','web.whatsapp.com','wa.me',
     'b-api.facebook.com','scontent.fbcdn.net','web.telegram.org','t.me','www.snapchat.com',
     'chat.signal.org','www.linkedin.com','api.x.com','www.threads.com','www.viber.com','pbs.twimg.com','www.messenger.com'],
  0:['notyoutube.com','notdiscord.com','notinstagram.com','example.org','whatsapp.com.example.org','yandex.ru','gateway.discord.gg.example.com']
}
cases=[(name,443,prof) for prof,names in targets.items() for name in names]
cases+=[('g.whatsapp.net',5222,2),('g.whatsapp.net',5223,2),('g.whatsapp.net',5228,2),
        ('discord.com',8443,1),('discord.com',22,0),('www.youtube.com',5222,0)]
for mode,discord in itertools.product(range(3),repeat=2):
    argv=subprocess.check_output(['java','-cp','build/profiles','local.zm.plus.PrintArgs',str(mode),str(discord)],text=True).splitlines()
    args=[str(Path('build/check_profiles').resolve())]+argv[1:]
    for case in cases:
        check(args,mode,discord,*case)
    print('mode',mode,'Discord',discord,len(cases),'passed')
print(len(cases)*9,'routing checks passed')

# Exercise the exact split markers and order flags for video, chat and media.
for video,discord in itertools.product((1,2,3),(3,4)):
    argv=subprocess.check_output(['java','-cp','build/profiles','local.zm.plus.PrintArgs','1',str(discord),str(video)],text=True).splitlines()
    args=[str(Path('build/check_profiles').resolve())]+argv[1:]
    for host,port,rule in [('r3.googlevideo.com',443,1),('cdn.discord.media',8443,2),
                           ('gateway.discord.gg',443,3),('discord.media',443,3),
                           ('www.youtube.com',443,5),('r3.googlevideo.com',8443,5),
                           ('discord.media.example.org',443,0),('notgooglevideo.com',443,0)]:
        pkt=hello(host)
        lines=subprocess.check_output(args,input=pkt,cwd='assets',
            env={**os.environ,'TEST_PORT':str(port),'CHECK_FLAGS':'1'}).decode().splitlines()
        _,count,length,profile=lines[-2].split()
        flags,*offsets=map(int,lines[-1].split()[1:])
        assert int(profile)==rule,(host,port,profile,rule)
        sld=host.split('.')[-2]
        start=pkt.index(host.encode())+host.rindex(sld)
        mid=start+len(sld)//2
        end=pkt.index(host.encode())+len(host)
        if rule==1:
            expected={1:[1,mid-1],2:[1,start+2,mid+2,end-3],3:[2]}[video]
        elif rule in (2,3):
            expected=[1,start+1,mid+1] if discord==3 else [2]
        elif rule==5:
            expected=[1,mid+5]
        else:
            expected=[]
        assert offsets==expected,(host,port,video,discord,offsets,expected)
        assert bool(flags&1)==((rule==1 and video!=3) or (rule==3 and discord==3))
        assert int(length)==len(pkt)+(5 if rule==5 else 0)
print('48 video, Discord, media and negative profile checks passed')
