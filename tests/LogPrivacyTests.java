package org.research.amhifi;
public final class LogPrivacyTests {
 static int n;static void check(boolean b,String name){n++;if(!b)throw new AssertionError(name);}
 public static void main(String[] args){
  String[] secret={"me@example.com","https://music.example.test/file?token=secret12","Bearer abc.def.ghi","password=hunter2","access_token=ABC123SECRET","serial=123456789ABC","/data/user/0/example/private.bin","{\"password\":\"space containing secret\"}","Cookie: session=topsecret; account=do-not-log","{\"refresh_token\":\"token123456\"}"};
  String[] forbidden={"me@example.com","music.example.test","abc.def.ghi","hunter2","ABC123SECRET","123456789ABC","private.bin","space containing secret","topsecret","token123456"};
  for(int i=0;i<secret.length;i++){String value=LogPrivacy.clean(secret[i],4096);check(!value.contains(forbidden[i]),"redacted "+i);}
  check(LogPrivacy.clean("rate=44100 host_gain=0.5 stage=configure",400).equals("rate=44100 host_gain=0.5 stage=configure"),"technical data retained");
  check(LogPrivacy.clean(null,10).isEmpty(),"null safe");check(LogPrivacy.clean(new String(new char[20000]).replace('\0','x'),100).length()<130,"bounded output");
  check(!LogPrivacy.clean("abc\u0001def",100).contains("\u0001"),"control char cleaned");
  for(int i=0;i<100;i++)check(!LogPrivacy.clean("{\"api_key\":\"secret"+i+"\"} token="+i,500).contains("secret"+i),"JSON key redact "+i);
  check(LogPrivacy.event("A/B\nC").equals("A_B_C"),"event identifier sanitized");
  System.out.println("Log privacy: "+n+" assertions passed");
 }
}
