"""Windows local release build. Requires JDK17, Android SDK 34, Python 3.10+."""
from pathlib import Path
import os,sys,subprocess as sp,zipfile,secrets,shutil
os.chdir(Path(__file__).parent)
sdk=Path(os.environ.get("ANDROID_HOME",Path.home()/"Android"))
bt=sdk/"build-tools/34.0.0"
jar=sdk/"platforms/android-34/android.jar"
out=Path("build-local")
out.mkdir(exist_ok=True)
src=Path("app/src/main")
def run(*args): sp.run(list(map(str,args)),check=True)
manifest=out/"AndroidManifest.xml"
manifest.write_text((src/"AndroidManifest.xml").read_text(encoding='utf8').replace('<manifest ','<manifest package="cn.qingshi.local" android:versionCode="1" android:versionName="0.1.0" '),encoding="utf8")
with zipfile.ZipFile('app/libs/tess.aar') as a:
 a.extract('classes.jar',out)
run(bt/'aapt2.exe','compile','--dir',src/'res','-o',out/'res.zip')
run(bt/'aapt2.exe','link','-I',jar,'--manifest',manifest,'--min-sdk-version','30','--target-sdk-version','34','-A',src/'assets','-o',out/'raw.apk',out/'res.zip')
cl=out/"classes"
cl.mkdir(exist_ok=True)
run('javac','-encoding','UTF-8','-source','8','-target','8','-bootclasspath',str(jar)+';'+str(bt/'core-lambda-stubs.jar'),'-cp',out/'classes.jar','-d',cl,*src.rglob('*.java'))
run('jar','cf',out/'app.jar','-C',cl,'.')
run('java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','30','--lib',jar,'--output',out,out/'app.jar',out/'classes.jar')
with zipfile.ZipFile('app/libs/tess.aar') as a,zipfile.ZipFile(out/'raw.apk','a',compression=8) as z:
 z.write(out/'classes.dex','classes.dex')
 for name in a.namelist():
  if name.endswith('.so') and name.startswith('jni/'):z.writestr('lib/'+name[4:],a.read(name))
run(bt/'zipalign.exe','-f','4',out/'raw.apk',out/'aligned.apk')
key=Path(os.environ.get('QS_KEYS','../private-signing'))
key.mkdir(exist_ok=True)
ks=key/'qingshi.p12'
pw=key/'password'
if not ks.exists():
 if not pw.exists():pw.write_text(secrets.token_hex(24),encoding='ascii')
 run('keytool','-genkeypair','-alias','qingshi','-keystore',ks,'-storepass:file',pw,'-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Qingshi Local')
def sign(*a):run('java','-jar',bt/'lib/apksigner.jar',*a)
apk=out/'Qingshi.apk'
sign('sign','--ks',ks,'--ks-pass','file:'+str(pw),'--out',apk,out/'aligned.apk')
sign('verify','--verbose',apk)
