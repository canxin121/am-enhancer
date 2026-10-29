#!/usr/bin/env python3
"""Pinned 6.5.3 conversion-signature/call audit. No Apple implementation or account data output."""
from pathlib import Path
import argparse,hashlib,json,tempfile,zipfile
from audit_content_language_host_source import read_dex,descriptor
EXPECTED="94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733"
ENTITY="Lcom/apple/android/music/mediaapi/models/Song;"
ADAPTER="LA8/D;"
def audit(apk,dexdump):
    sha=hashlib.sha256(apk.read_bytes()).hexdigest()
    if sha!=EXPECTED:raise ValueError("Unsupported host APK digest")
    with tempfile.TemporaryDirectory(prefix="am-content-dex-") as temporary:
        dex=Path(temporary)/"classes2.dex"
        with zipfile.ZipFile(apk) as z:dex.write_bytes(z.read("classes2.dex"))
        classes=read_dex(dex,dexdump,{ENTITY,ADAPTER})
    conversion=next(m for m in classes[ENTITY].methods if m.name=="toCollectionItemView" and descriptor(m.signature)=="(Landroid/os/Bundle;Z)Lcom/apple/android/music/model/CollectionItemView;")
    adapter=next(m for m in classes[ADAPTER].methods if m.name=="b" and descriptor(m.signature)=="(Lcom/apple/android/music/mediaapi/models/Song;Landroid/os/Bundle;)Lcom/apple/android/music/model/Song;")
    conversion_body="".join(conversion.lines);body="".join(adapter.lines)
    checks={"conversion_public":bool(conversion.access&1),"adapter_public_static":adapter.access&9==9,
        "conversion_calls_exact_adapter":"LA8/D;.b:(Lcom/apple/android/music/mediaapi/models/Song;Landroid/os/Bundle;)Lcom/apple/android/music/model/Song;" in conversion_body}
    for method in ("getId","getLibraryAttributes","setTitle","setArtistName","setCollectionName","setPersistentId","setSubscriptionStoreId"):
        checks["adapter_calls_"+method]=(";."+method+":") in body
    if not all(checks.values()):raise ValueError("Pinned conversion DEX contract differs")
    return {"schema":1,"apkSha256":sha,"hostVersion":"6.5.3","dex":"classes2.dex",
        "entity":ENTITY,"conversionSignature":descriptor(conversion.signature),"adapter":ADAPTER,
        "adapterSignature":descriptor(adapter.signature),"checks":checks,"runtimeValidated":False,
        "scope":"Exact descriptors, access flags and call instructions only; no response, UI, branch-result or identity acceptance implied",
        "runtimeGuard":"Before/after source identity, exact Song result, same subscription catalog ID and all three original labels must match; no host field mutation"}
def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument("apk",type=Path);parser.add_argument("--dexdump",type=Path,required=True);parser.add_argument("--output",type=Path,required=True);args=parser.parse_args()
    result=audit(args.apk,args.dexdump);args.output.parent.mkdir(parents=True,exist_ok=True);args.output.write_text(json.dumps(result,ensure_ascii=False,indent=2)+"\n");print(json.dumps(result,ensure_ascii=False))
if __name__=="__main__":main()
