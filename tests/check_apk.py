from pathlib import Path
import subprocess as sp, zipfile, sys, hashlib
import xml.etree.ElementTree as ET
manifest=ET.parse('AndroidManifest.xml')
android='{http://schemas.android.com/apk/res/android}'
version=manifest.getroot().attrib[android+'versionName']
code=manifest.getroot().attrib[android+'versionCode']
apk=Path('release',f'Zapret-Plus-{version}.apk')
package=sp.check_output(['aapt','dump','badging',str(apk)],text=True).splitlines()[0]
assert f"name='local.zm.plus' versionCode='{code}' versionName='{version}'" in package,package
sp.run(['apksigner','verify','--verbose',str(apk)],check=True)
sp.run(['zipalign','-c','-P','16','4',str(apk)],check=True)
perm=sp.check_output(['aapt','dump','permissions',str(apk)]).decode()
assert set(s.split("'")[1] for s in perm.splitlines() if s.startswith('uses-permission:'))=={
 'android.permission.INTERNET','android.permission.ACCESS_NETWORK_STATE','android.permission.FOREGROUND_SERVICE','android.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED'}
with zipfile.ZipFile(apk) as z:
    assert not z.testzip()
    assert not any(n.lower().endswith(('.exe','.bat','.sys','.dll','.ps1','.p12','.jks','.key','.keystore','.pem')) for n in z.namelist())
    assert len([n for n in z.namelist() if n.endswith('.so')])==6
    for name in ['list-general.txt','list-google.txt','ipset-exclude.txt','list-exclude.txt','list-discord.txt','list-mobile.txt']:
        data=z.read('assets/'+name)
        assert data==Path('assets',name).read_bytes()
        if len(sys.argv)>1 and name not in ('list-discord.txt','list-mobile.txt'):
            with zipfile.ZipFile(sys.argv[1]) as source:
                assert data==source.read('zapret-discord-youtube-2.0.0/lists/'+name)
    for abi in ('arm64-v8a','armeabi-v7a','x86_64'):
        for lib in ('libtpws.so','libhev-socks5-tunnel.so'):
            path=Path('lib',abi,lib)
            assert z.read(str(path))==(Path('build')/path).read_bytes()
            lines=sp.check_output(['readelf','-Wl',str(Path('build')/path)]).decode().splitlines()
            align=[int(s.split()[-1],16) for s in lines if s.strip().startswith('LOAD')]
            assert align and min(align)>=16384,(path,align)
print('Signature, permissions, embedded lists and six native ELF files OK')
print(hashlib.sha256(apk.read_bytes()).hexdigest())

import re
packages=re.findall(r'\{"([\w.]+)","[^"]+"\},',Path('src/local/zm/plus/Settings.java').read_text())
assert packages==[entry.get('{http://schemas.android.com/apk/res/android}name') for entry in manifest.findall('queries/package')]
assert len(packages)==len(set(packages))==21
binary=sp.check_output(['aapt','dump','xmltree',str(apk),'AndroidManifest.xml'],text=True)
assert binary.count('E: package (')==21
for name in packages:
    assert f'="{name}"' in binary,name
with zipfile.ZipFile(apk) as z:
    dex=z.read('classes.dex')
    for name in packages:
        assert name.encode() in dex
    for cls in ('Main','Tunnel','LocalProxy','AutoTune','NetworkProbe','StrategySearch'):
        assert f'Llocal/zm/plus/{cls};'.encode() in dex, cls
    assert 'res/drawable-nodpi-v4/mark.png' in z.namelist() or any(x.endswith('/mark.png') for x in z.namelist())
print('All 21 apps are present in both the APK manifest and DEX. Launcher image OK.')
