# Concurrency-aware synthetic request/continuation contracts. No real HTTP or Apple implementation.
def add_material_read_fixtures(fixtures):
    fixtures["fixture/Server.java"] = r'''
package fixture;
import java.util.*;
import java.util.concurrent.*;
public final class Server {
 public static final Map<String,String> raw=new ConcurrentHashMap<>();
 public static final Map<String,Object> typed=new ConcurrentHashMap<>();
 public static volatile int requests,typedRequests;
 public static volatile Runnable onRead;
 public static volatile java.util.function.Consumer<String> onTyped,onRaw;
 public interface RawInvoke {Object call(String url,Object callback,String response);}
 public static volatile RawInvoke onRawInvoke;
 public static Object readTyped(String key)throws Exception {
  synchronized(Server.class){typedRequests++;}
  java.util.function.Consumer<String> hook=onTyped;if(hook!=null)hook.accept(key);
  Object value=typed.get(key);if(value instanceof Exception)throw (Exception)value;
  if(value==null)throw new IllegalStateException("No typed fixture "+key);return value;
 }
 public static String read(String url) {
  Runnable action;
  synchronized(Server.class){requests++;action=onRead;onRead=null;}
  if(action!=null)action.run();java.util.function.Consumer<String> hook=onRaw;if(hook!=null)hook.accept(url);
  String value=raw.get(url);if(value==null)throw new IllegalStateException("No raw fixture "+url);return value;
 }
 public static Object invokeRaw(String url,Object callback) {
  String value=read(url);RawInvoke hook=onRawInvoke;return hook==null?value:hook.call(url,callback,value);
 }
}
'''
    for name in ["s8/p1.java", "u8/o1.java"]:
        assert "fixture.Server.read(url)" in fixtures[name]
        fixtures[name] = fixtures[name].replace("fixture.Server.read(url)", "fixture.Server.invokeRaw(url,c)")
    key = "cn/cxits/amenhancer/ContentLanguageRequestHooks.java"
    text = fixtures[key]
    text = text.replace("static long epoch=1;", "static volatile long epoch=1;")
    text = text.replace("static Scope beginReadOnly(String p){return new Scope(\"\",p);}",
        'static final ThreadLocal<Scope> activeMaterialScope=new ThreadLocal<>();\n'
        '    static Scope beginReadOnly(String p){Scope scope=new Scope("",p);activeMaterialScope.set(scope);return scope;}')
    text = text.replace("final String l,p;Scope(String l,String p)",
        "final Thread owner=Thread.currentThread();volatile boolean closed;final String l,p;Scope(String l,String p)")
    text = text.replace("boolean finalObserved(){return observed;}public void close(){}",
        "boolean finalObserved(){return observed&&!closed&&owner==Thread.currentThread();}public void close(){closed=true;if(activeMaterialScope.get()==this)activeMaterialScope.remove();}")
    assert "activeMaterialScope" in text and "volatile boolean closed" in text
    fixtures[key] = text
    key = "cn/cxits/amenhancer/ContentLanguageRuntime.java"
    fixtures[key] = fixtures[key].replace("static boolean current=true;", "static volatile boolean current=true;").replace("static long generation=1;", "static volatile long generation=1;")
    key = "com/apple/android/music/storeapi/model/Account.java"
    fixtures[key] = fixtures[key].replace("static long dsid=", "static volatile long dsid=").replace("static String sf=", "static volatile String sf=")
