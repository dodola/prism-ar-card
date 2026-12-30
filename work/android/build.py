"""Build Prism with the local Android SDK and pinned OpenCV and ARCore distributions.
Requires Python 3.10+, JDK 17/21, platform 35, build-tools 35.0.0, CMake 3.22.1 and NDK 27.2.
Creates a local testing key in build/ unless PRISM_KEYSTORE is supplied.
"""
import os, subprocess, sys, zipfile, shutil, hashlib, urllib.request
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
if '--emulator' in sys.argv:abis=['x86_64']
def fetch(url, dest, checksum):
    if not dest.is_file():
        with urllib.request.urlopen(url,timeout=120) as src, dest.with_suffix('.part').open('wb') as dst:
            shutil.copyfileobj(src,dst)
        dest.with_suffix('.part').replace(dest)
    if hashlib.sha256(dest.read_bytes()).hexdigest()!=checksum:
        raise ValueError('Checksum mismatch: '+dest.name)
cv=bd/'opencv-4.13.0';aar=bd/'opencv-4.13.0.aar'
if not (cv/'ready').is_file():
    fetch('https://repo.maven.apache.org/maven2/org/opencv/opencv/4.13.0/'+aar.name,aar,'a8c9b0929d8d6367bb476320a1f36587db2b57ea18d8f7521ce509514903ca04')
    with zipfile.ZipFile(aar) as z:
        for n in z.namelist():
            if n.startswith(('prefab/modules/opencv_java4/include/', 'jni/')):z.extract(n,cv)
    (cv/'ready').touch()
for model,sha in [('palm_detection_mediapipe','78ff51c38496b7fc8b8ebdb6cc8c1abb02fa6c38427c6848254cdaba57fcce7c'),
                  ('handpose_estimation_mediapipe','db0898ae717b76b075d9bf563af315b29562e11f8df5027a1ef07b02bef6d81c')]:
    fetch('https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models/'+model+'/'+model+'_2023feb.onnx',st/'assets'/(model+'.onnx'),sha)
ext='.exe' if os.name=='nt' else ''
if '--no-native' not in sys.argv:
    for abi in abis:
        where=bd/abi
        run(cm/('cmake'+ext),'-S',st/'cpp','-B',where,'-G','Ninja','-DCMAKE_MAKE_PROGRAM='+(cm/('ninja'+ext)).as_posix(),
            '-DCMAKE_TOOLCHAIN_FILE='+(ndk/'build/cmake/android.toolchain.cmake').as_posix(),
            '-DANDROID_ABI='+abi,'-DANDROID_PLATFORM=android-26','-DCMAKE_BUILD_TYPE=Release',
            '-DANDROID_STL=c++_shared','-DPRISM_CV='+cv.as_posix())
        run(cm/('cmake'+ext),'--build',where,'--parallel','7')
        strip=next((ndk/'toolchains/llvm/prebuilt').glob('*/bin/llvm-strip'+ext))
        run(strip,'--strip-unneeded',where/'libprism.so')
if '--native-only' in sys.argv:sys.exit()
# Google Maven. The AAR requires androidx.annotation and includes an installer UI.
# Also update AndroidManifest.xml when changing the ARCore SDK version.
google='https://dl.google.com/dl/android/maven2/'
ar=bd/'arcore-1.58.0';ar.mkdir(exist_ok=True)
core=ar/'core-1.58.0.aar'
annotations=ar/'annotation-1.3.0.jar'
fetch(google+'com/google/ar/core/1.58.0/'+core.name,core,
      '250533f8e8a3190db715bdb704ae6c757d3fe9dac094690c35351d98ddc4a567')
fetch(google+'androidx/annotation/annotation/1.3.0/'+annotations.name,annotations,
      '97dc45afefe3a1e421da42b8b6e9f90491477c45fc6178203e3a5e8a05ee8553')
with zipfile.ZipFile(core) as z:
    for n in z.namelist():
        if n=='classes.jar' or n.startswith(('res/','jni/')):z.extract(n,ar)
dependencies=[ar/'classes.jar',annotations]
aapt2=bt/('aapt2'+ext)
gen=bd/'gen';gen.mkdir(exist_ok=True)
cl=bd/'classes';cl.mkdir(exist_ok=True)
for f in cl.rglob('*.class'):f.unlink()
run(aapt2,'compile','--dir',st/'res','-o',bd/'res.zip')
run(aapt2,'compile','--dir',ar/'res','-o',ar/'res.zip')
run(aapt2,'link','-I',android,'--manifest',st/'AndroidManifest.xml','--java',gen,
    '--extra-packages','com.google.ar.core','-A',st/'assets','-o',bd/'resources.apk',bd/'res.zip',ar/'res.zip')
run(java/'javac','--release','11','-encoding','UTF-8','-classpath',os.pathsep.join(map(str,[android,*dependencies])),
    '-d',cl,*st.rglob('*.java'),*gen.rglob('*.java'))
run(java/'jar','--create','--file',bd/'code.jar','-C',cl,'.')
run(java/'java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','26','--lib',android,
    '--output',bd,bd/'code.jar',*dependencies)
# On Windows aapt2 emits backslashes inside nested asset paths. Rewriting both
# ZIP headers together keeps assets/packs/ paths consistent after normalization.
with zipfile.ZipFile(bd/'resources.apk') as resources, zipfile.ZipFile(bd/'app-unaligned.apk','w') as z:
    for entry in resources.infolist():
        z.writestr(entry,resources.read(entry))
    z.write(bd/'classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
    for abi in abis:
        libs=[bd/abi/'libprism.so',cv/'jni'/abi/'libopencv_java4.so',cv/'jni'/abi/'libc++_shared.so',
              ar/'jni'/abi/'libarcore_sdk_c.so',ar/'jni'/abi/'libarcore_sdk_jni.so']
        for lib in libs:
            z.write(lib,'lib/'+abi+'/'+lib.name,compress_type=zipfile.ZIP_DEFLATED,compresslevel=2 if '--emulator' in sys.argv else 6)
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
