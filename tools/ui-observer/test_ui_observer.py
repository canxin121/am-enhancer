#!/usr/bin/env python3
"""Privacy and package boundary tests; these are not real-device UI acceptance."""
import pathlib
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT=pathlib.Path(__file__).resolve().parent
NS="{http://schemas.android.com/apk/res/android}"

class ObserverTests(unittest.TestCase):
    def test_manifest_has_only_self_targeted_instrumentation(self):
        manifest=ET.parse(ROOT/"AndroidManifest.xml").getroot()
        self.assertEqual("cn.cxits.amenhancer.uiprobe",manifest.get("package"))
        self.assertEqual([],manifest.findall("uses-permission"))
        app=manifest.find("application")
        self.assertEqual([],list(app))
        self.assertEqual("true",app.get(NS+"testOnly"))
        self.assertEqual(manifest.get("package"),manifest.find("instrumentation").get(NS+"targetPackage"))

    def test_actual_text_boundary(self):
        java=r'''package cn.cxits.amenhancer.uiprobe;
public class ProbeTextFixture {
 static int n;static void check(boolean b,String m){n++;if(!b)throw new AssertionError(m);}
 public static void main(String[] args){
  ProbeText first=new ProbeText(),second=new ProbeText();
  String secret="PRIVATE_TITLE_李荣浩";
  ProbeText.Value a=first.measure(secret),b=first.measure(secret),c=second.measure(secret);
  check(a.cjk==3,"Han code-point count");
  check(a.chars==17,"Unicode character count");
  check(a.hash.equals(b.hash),"Same-run stable salted hash");
  check(!a.hash.equals(c.hash),"Separate-run unlinkability");
  check(a.hash.matches("[a-f0-9]{24}")&&!a.hash.contains("PRIVATE"),"Bounded digest only");
  ProbeText.Value astral=first.measure("\uD840\uDC00");
  check(astral.cjk==1&&astral.chars==1,"Supplementary Han counted as one code point");
  StringBuilder huge=new StringBuilder();for(int i=0;i<5000;i++)huge.append('x');
  ProbeText.Value truncated=first.measure(huge);
  check(truncated.truncated&&truncated.chars==4096,"Long text is explicit bounded partial");
  check(first.measure(null).chars==0,"Null text");
  check(ProbeText.validId("com.apple.android.music:id/title"),"Observed title id");
  check(!ProbeText.validId("private-account@example.invalid"),"Arbitrary identity rejected");
  check(ProbeText.excluded("com.apple.android.music:id/mini_player"),"Mini player excluded");
  check(ProbeText.excluded("com.apple.android.music:id/player_sheet"),"Current player excluded");
  check(!ProbeText.excluded("com.apple.android.music:id/search_results_recyclerview"),"Main results allowed");
  check(ProbeText.canTraverse("com.apple.android.music:id/player_sheet",true),"Discovery reaches explicit queue list below player ancestor without reading text");
  check(!ProbeText.canTraverse("com.apple.android.music:id/player_sheet",false),"Player fields remain excluded during text collection");
  check(!ProbeText.canTraverse("com.apple.android.music:id/mini_player",false),"Nested mini-player fields remain excluded");
  check(ProbeText.canTraverse("com.apple.android.music:id/queue_main_content",false),"Explicit queue contents can be measured");
  check(ProbeText.safeId("com.apple.android.music:id/recently_added_12345678").equals("com.apple.android.music:id/recently_added"),"Dynamic private ids normalized");
  check(ProbeText.safeId("com.apple.android.music:id/item_12345678").equals("redacted_resource"),"Long resource-number suffix excluded");
  System.out.println("UI_OBSERVER_PRIVACY_CHECKS="+n);
 }
}'''
        with tempfile.TemporaryDirectory(prefix="ame-ui-observer-test-") as work:
            path=pathlib.Path(work)/"ProbeTextFixture.java";path.write_text(java)
            compiled=subprocess.run(["javac","--release","8","-encoding","UTF-8","-d",work,str(ROOT/"src/cn/cxits/amenhancer/uiprobe/ProbeText.java"),str(path)],capture_output=True,text=True)
            self.assertEqual(0,compiled.returncode,compiled.stderr)
            result=subprocess.run(["java","-cp",work,"cn.cxits.amenhancer.uiprobe.ProbeTextFixture"],capture_output=True,text=True)
            self.assertEqual(0,result.returncode,result.stdout+result.stderr)
            print(result.stdout.strip())

if __name__=="__main__":unittest.main()
