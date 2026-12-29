"""Build the offline APK using the local Android SDK, no Maven dependencies.
Requires Python 3.10+, JDK 17/21, platform 35, build-tools 35.0.0, CMake 3.22.1 and NDK 27.2.
Creates a local testing key in build/ unless PRISM_KEYSTORE is supplied.
"""
import os, subprocess, sys, zipfile, shutil
from pathlib import Path
here=Path(__file__).resolve().parent
os.chdir(here)
sdk=Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or (Path(os.environ.get('LOCALAPPDATA',''))/'Android/Sdk'))
bt=sdk/'build-tools'/'35.0.0';android=sdk/'platforms/android-35/android.jar'
java=Path(os.environ['JAVA_HOME'])/'bin'
ndk=sdk/'ndk/27.2.12479018';cm=sdk/'cmake/3.22.1/bin'
st=here/'app/src/main';bd=here/'build'
bd.mkdir(exist_ok=True)
def run(*args):
    print('>',Path(args[0]).name,flush=True)
    subprocess.run([str(p) for p in args],check=True)
abis=['arm64-v8a','armeabi-v7a','x86_64']
ext='.exe' if os.name=='nt' else ''
if '--no-native' not in sys.argv:
    for abi in abis:
        where=bd/abi
        run(cm/('cmake'+ext),'-S',st/'cpp','-B',where,'-G','Ninja','-DCMAKE_MAKE_PROGRAM='+(cm/('ninja'+ext)).as_posix(),
            '-DCMAKE_TOOLCHAIN_FILE='+(ndk/'build/cmake/android.toolchain.cmake').as_posix(),
            '-DANDROID_ABI='+abi,'-DANDROID_PLATFORM=android-26','-DCMAKE_BUILD_TYPE=Release')
        run(cm/('cmake'+ext),'--build',where,'--parallel','7')
        strip=next((ndk/'toolchains/llvm/prebuilt').glob('*/bin/llvm-strip'+ext))
        run(strip,'--strip-unneeded',where/'libprism.so')
if '--native-only' in sys.argv:sys.exit()
aapt2=bt/('aapt2'+ext)
gen=bd/'gen';gen.mkdir(exist_ok=True)
cl=bd/'classes';cl.mkdir(exist_ok=True)
for f in cl.rglob('*.class'):f.unlink()
run(aapt2,'compile','--dir',st/'res','-o',bd/'res.zip')
run(aapt2,'link','-I',android,'--manifest',st/'AndroidManifest.xml','--java',gen,'-A',st/'assets','-o',bd/'resources.apk',bd/'res.zip')
run(java/'javac','--release','11','-encoding','UTF-8','-classpath',android,'-d',cl,*st.rglob('*.java'),*gen.rglob('*.java'))
run(java/'jar','--create','--file',bd/'code.jar','-C',cl,'.')
run(java/'java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','26','--lib',android,'--output',bd,bd/'code.jar')
shutil.copyfile(bd/'resources.apk',bd/'app-unaligned.apk')
with zipfile.ZipFile(bd/'app-unaligned.apk','a') as z:
    z.write(bd/'classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
    for abi in abis:z.write(bd/abi/'libprism.so','lib/'+abi+'/libprism.so')
run(bt/('zipalign'+ext),'-P','16','-f','4',bd/'app-unaligned.apk',bd/'aligned.apk')
key=Path(os.environ.get('PRISM_KEYSTORE',bd/'test-key.p12'))
if 'PRISM_KEYSTORE' not in os.environ and not key.exists():
    import secrets
    token=secrets.token_urlsafe(24)
    (bd/'local-pass.txt').write_text(token)
    os.environ['PRISM_SIGN_PASS']=token
    run(java/'keytool','-genkeypair','-keystore',key,'-alias','prism-local','-dname','CN=Prism Local Build','-storepass:env','PRISM_SIGN_PASS','-keyalg','RSA','-keysize','3072','-validity','10000')
elif 'PRISM_KEYSTORE' not in os.environ:
    os.environ['PRISM_SIGN_PASS']=(bd/'local-pass.txt').read_text().strip()
apk=bd/'Prism.apk'
def signer(*args):run(java/'java','-jar',bt/'lib/apksigner.jar',*args)
signer('sign','--ks',key,'--ks-pass','env:PRISM_SIGN_PASS','--out',apk,bd/'aligned.apk')
signer('verify','--verbose',apk)
run(bt/('zipalign'+ext),'-c','-P','16','4',apk)
print('Built',apk)
