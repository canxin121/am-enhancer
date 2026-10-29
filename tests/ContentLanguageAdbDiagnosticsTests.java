package cn.cxits.amenhancer;
import java.util.*;
public final class ContentLanguageAdbDiagnosticsTests {
 static int n;static void check(boolean v,String m){n++;if(!v)throw new AssertionError(m);}
 public static void main(String[]args){
  check(ContentLanguageAdbDiagnostics.allowedCaller(2000,12345),"authorized ADB shell");
  check(ContentLanguageAdbDiagnostics.allowedCaller(0,12345),"root");
  check(ContentLanguageAdbDiagnostics.allowedCaller(12345,12345),"own app");
  check(!ContentLanguageAdbDiagnostics.allowedCaller(12346,12345),"unrelated apps denied");
  check(!ContentLanguageAdbDiagnostics.allowedCaller(1000,12345),"not a global system diagnostic API");
  check(ContentLanguageAdbDiagnostics.allowedEvent("CONTENT_TRACE_FAILURE"),"content event allowed");
  check(ContentLanguageAdbDiagnostics.allowedEvent("RUNTIME_BOUND"),"actual injected identity allowed");
  check(!ContentLanguageAdbDiagnostics.allowedEvent("USB_PRIVATE_EVENT"),"unrelated events excluded");
  String raw="language=zh-Hans path=/v1/catalog/{storefront}/songs/{resource} resource=abcdefabcdefabcdefabcdef stage=FETCH cause=IllegalStateException at=p.A.m:68 title=synthetic-private-title authorization=BearerSecret lyrics=synthetic-private-lyrics account=private-account uri=https://private.invalid";
  String clean=ContentLanguageAdbDiagnostics.cleanDetail(raw,"CONTENT_TRACE_FAILURE");
  check(!clean.contains("private")&&!clean.contains("BearerSecret"),"unknown content/credential fields not exported");
  check(clean.contains("path=/v1/catalog/{storefront}/songs/{resource}"),"only route template retained");
  check(clean.contains("resource=abcdefabcdefabcdefabcdef"),"process-HMAC resource link retained");
  check(clean.contains("cause=IllegalStateException")&&clean.contains("at=p.A.m:68"),"actionable sanitized stack retained");
  check(ContentLanguageAdbDiagnostics.cleanDetail("resource=123456789 path=/v1/catalog/us/songs/123456789","CONTENT_X").equals("resource=redacted path=redacted"),"raw resource identity rejected");
  check(ContentLanguageAdbDiagnostics.cleanDetail("module=0.1.0 process=com.apple.android.music","SESSION_START").equals("module=0.1.0 process=com.apple.android.music"),"public version and host process readable");
  check(ContentLanguageAdbDiagnostics.cleanDetail("stage=FIRST stage=SECOND","CONTENT_X").equals("stage=FIRST"),"ambiguous duplicate field not merged");
  check(ContentLanguageAdbDiagnostics.cleanDetail("cause_class=A8.b root_cause_class=p.Outer$Inner","CONTENT_TRACE_FAILURE").equals("cause_class=A8.b root_cause_class=p.Outer$Inner"),"bounded original JVM class names retained");
  check(ContentLanguageAdbDiagnostics.cleanDetail("cause_class=bad/name root_cause_class=BearerFixture","CONTENT_TRACE_FAILURE").equals("cause_class=redacted root_cause_class=redacted"),"invalid and credential-shaped names rejected");
  check(ContentLanguageAdbDiagnostics.cleanDetail("cause_class="+String.join(".",Collections.nCopies(17,"p")),"CONTENT_TRACE_FAILURE").equals("cause_class=redacted"),"class segment bound");
  ContentLanguageAdbDiagnostics.Window window=new ContentLanguageAdbDiagnostics.Window();
  for(int i=0;i<10000;i++)window.add("record-"+i);
  check(window.rows.size()==ContentLanguageAdbDiagnostics.MAX_RECORDS,"bounded history line count");
  check(window.chars<=ContentLanguageAdbDiagnostics.MAX_CHARS,"bounded Binder payload");
  check(window.rows.peekLast().equals("record-9999"),"newest history retained");
  check(window.render().startsWith(ContentLanguageAdbDiagnostics.BEGIN+"\n")&&window.render().endsWith("\n"+ContentLanguageAdbDiagnostics.END),"snapshot framing");
  String[] chars=new String[1000];Arrays.fill(chars,"1234567890");String large=String.join("",chars);
  for(int i=0;i<1000;i++)window.add(large);
  check(window.chars<=ContentLanguageAdbDiagnostics.MAX_CHARS,"byte-sized window trims independently of line limit");
  check(ContentLanguageAdbDiagnostics.cleanDetail(large+large,"CONTENT_X").equals("reason=OVERSIZED_DETAIL_REJECTED"),"oversized private payload never parsed");
  System.out.println("ADB diagnostic privacy and bounds: "+n+" assertions");
 }
}
