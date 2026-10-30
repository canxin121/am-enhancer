#!/usr/bin/env python3
"""Build only the independent, unsigned read-only UI observer APK. No ADB/signing."""
import argparse
import hashlib
import json
import os
import pathlib
import subprocess
import zipfile

HERE = pathlib.Path(__file__).resolve().parent
PACKAGE = "cn.cxits.amenhancer.uiprobe"

def run(args):
    result = subprocess.run([str(x) for x in args], check=True, capture_output=True, text=True)
    return result.stdout

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=pathlib.Path, default=pathlib.Path(os.environ.get("ANDROID_SDK_ROOT", "/opt/homebrew/share/android-commandlinetools")))
    parser.add_argument("--build-tools", default="36.0.0")
    parser.add_argument("--platform", default="android-34")
    parser.add_argument("--out", type=pathlib.Path, required=True, help="New output directory; must not exist")
    args = parser.parse_args()
    sdk=args.sdk.resolve(); bt=sdk/"build-tools"/args.build_tools; android=sdk/"platforms"/args.platform/"android.jar"
    for path in (android, bt/"aapt2", bt/"d8", bt/"zipalign", bt/"aapt"):
        if not path.is_file(): raise SystemExit("Required local SDK tool missing: "+str(path))
    out=args.out.resolve(); out.mkdir(parents=True, exist_ok=False)
    classes=out/"classes"; dex=out/"dex"; classes.mkdir(); dex.mkdir()
    sources=sorted((HERE/"src").rglob("*.java"))
    run(["javac","--release","8","-encoding","UTF-8","-classpath",android,"-d",classes,*sources])
    run([bt/"d8","--min-api","30","--lib",android,"--output",dex,*sorted(classes.rglob("*.class"))])
    unaligned=out/"ui-observer-unaligned.apk"; unsigned=out/"ui-observer-unsigned.apk"
    run([bt/"aapt2","link","-I",android,"--manifest",HERE/"AndroidManifest.xml","-o",unaligned])
    with zipfile.ZipFile(unaligned,"a",compression=zipfile.ZIP_STORED) as archive:
        for file in sorted(dex.glob("classes*.dex")): archive.write(file,file.name)
    run([bt/"zipalign","-P","16","4",unaligned,unsigned])
    run([bt/"zipalign","-c","-P","16","4",unsigned])
    badging=run([bt/"aapt","dump","badging",unsigned])
    package=next((line for line in badging.splitlines() if line.startswith("package:")),"")
    if "name='"+PACKAGE+"'" not in package: raise SystemExit("Observer identity mismatch")
    record={"package":PACKAGE,"versionName":"0.1.0","versionCode":1,"unsignedApk":str(unsigned),
            "sha256":hashlib.sha256(unsigned.read_bytes()).hexdigest(),"signed":False,
            "deviceOperations":False,"targetPackage":PACKAGE,"sourceSha256":{
                str(path.relative_to(HERE)):hashlib.sha256(path.read_bytes()).hexdigest()
                for path in [HERE/"AndroidManifest.xml",*sources]}}
    (out/"build.json").write_text(json.dumps(record,indent=2)+"\n")
    print(json.dumps(record,indent=2))

if __name__=="__main__": main()
