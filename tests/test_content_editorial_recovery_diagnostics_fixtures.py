#!/usr/bin/env python3
"""Exercise production Radio decision diagnostics against synthetic Android ABI.

This compiles the real Recovery class, not RequestHooks; its integration remains
covered by test_content_editorial_recovery_fixtures.py. No host implementation,
network, device, playback, private error text or authentication data is used.
"""
from pathlib import Path
import argparse
import ast
import shutil
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--recovery', default='app/src/main/java/cn/cxits/amenhancer/ContentLanguageEditorialRecovery.java')
parser.add_argument('--fixture-source', default='tests/test_content_editorial_recovery_fixtures.py')
parser.add_argument('--request-fixtures', default='tests/test_content_request_fixtures.py')
parser.add_argument('--build-dir', default='build/content-editorial-recovery-diagnostics-fixtures')
args = parser.parse_args()

# Read only literal Java fixture dictionaries; do not execute either fixture
# generator, its argument parsing, or its production compilation commands.
def literal_fixtures(path):
    result = {}
    tree = ast.parse(Path(path).read_text(encoding='utf-8'), filename=str(path))
    for node in tree.body:
        if isinstance(node, ast.Assign) and isinstance(node.value, ast.Dict):
            if any(isinstance(target, ast.Name) and target.id == 'fixtures' for target in node.targets):
                result.update(ast.literal_eval(node.value))
        if isinstance(node, ast.Expr) and isinstance(node.value, ast.Call):
            call = node.value
            if isinstance(call.func, ast.Attribute) and isinstance(call.func.value, ast.Name):
                if call.func.value.id == 'fixtures' and call.func.attr == 'update' and len(call.args) == 1:
                    result.update(ast.literal_eval(call.args[0]))
    return result

fixtures = literal_fixtures(args.fixture_source)
fixtures.pop('cn/cxits/amenhancer/ContentLanguageEditorialRecoveryTests.java', None)
request = literal_fixtures(args.request_fixtures)
for name in ('de/robv/android/xposed/XC_MethodHook.java', 'de/robv/android/xposed/XposedBridge.java'):
    fixtures[name] = request[name]
error_name = 'com/apple/android/music/mediaapi/models/Error.java'
fixtures[error_name] = fixtures[error_name].replace('return "synthetic";', 'throw new AssertionError("Error code must never be read");')
flow_name = 'com/apple/android/music/radio3/RadioViewModel.java'
fixtures[flow_name] = fixtures[flow_name].replace('public Runnable onRead;', 'public Runnable onRead;public int reads;')
fixtures[flow_name] = fixtures[flow_name].replace('public Object getValue(){Object current=value;', 'public Object getValue(){reads++;Object current=value;')
fixtures['cn/cxits/amenhancer/ContentLanguageTrace.java'] = r'''
package cn.cxits.amenhancer;
import java.util.*;
final class ContentLanguageTrace {
 static final List<Map<String,String>> events=new ArrayList<>();static int failures;static boolean failDecision;
 static void event(String event,String...pairs){
  Map<String,String> values=new LinkedHashMap<>();values.put("event",event);
  if(pairs.length%2!=0)throw new AssertionError("odd trace pairs");
  Set<String> allowed=new HashSet<>(Arrays.asList("stage","reason","profile","count","changed_mask","visual_verified"));
  for(int i=0;i<pairs.length;i+=2){if(!allowed.contains(pairs[i]))throw new AssertionError("unexpected diagnostic key "+pairs[i]);values.put(pairs[i],pairs[i+1]);}
  if(failDecision&&values.get("stage").contains("decision")){failDecision=false;throw new IllegalStateException("synthetic logging failure");}
  events.add(values);
 }
 static void failure(String stage,Throwable failure){failures++;}
}
'''
fixtures['cn/cxits/amenhancer/ContentLanguageEditorialRecoveryDiagnosticTests.java'] = r'''
package cn.cxits.amenhancer;
import android.content.Context;import android.net.*;import android.os.Handler;import android.view.View;
import com.apple.android.music.radio3.*;import de.robv.android.xposed.XposedBridge;import java.util.*;
public final class ContentLanguageEditorialRecoveryDiagnosticTests {
 static int checks,networkId=1;static boolean selected=true;
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static void equal(Object expected,Object actual,String message){check(Objects.equals(expected,actual),message+" expected="+expected+" actual="+actual);}
 static void call(RadioFragment owner,String name)throws Exception{XposedBridge.invoke(RadioFragment.class.getMethod(name),owner);}
 static void render(RadioFragment owner)throws Exception{XposedBridge.invoke(RadioFragment.class.getMethod("w1",z0.m.class),owner,new z0.m());}
 static c.a error(Integer status){return new c.a(new ArrayList<>(Arrays.asList(new com.apple.android.music.mediaapi.models.Error(status))));}
 static void online(){Context.NETWORK.online(networkId++);Handler.drain();}
 static void offline(){Context.NETWORK.offline();Handler.drain();}
 static void retire(RadioFragment f)throws Exception{call(f,"onStop");call(f,"onDestroyView");}
 static int decisions(){int count=0;for(Map<String,String> e:ContentLanguageTrace.events)if(e.get("stage").startsWith("decision"))count++;return count;}
 static int captures(){int count=0;for(Map<String,String> e:ContentLanguageTrace.events)if(e.get("stage").startsWith("capture_decision"))count++;return count;}
 static int reasonCount(String reason){int count=0;for(Map<String,String> e:ContentLanguageTrace.events)if(reason.equals(e.get("reason")))count++;return count;}
 static Map<String,String> latest(String reason){List<Map<String,String>> all=ContentLanguageTrace.events;for(int i=all.size()-1;i>=0;i--)if(reason.equals(all.get(i).get("reason")))return all.get(i);throw new AssertionError("missing decision "+reason);}
 static int mask(String reason){return Integer.parseInt(latest(reason).get("changed_mask"));}
 static RadioFragment pending(Integer status)throws Exception{
  offline();RadioFragment f=new RadioFragment();call(f,"onStart");f.model.flow.value=error(status);f.view.observer.draw();return f;
 }
 static void startsBeforeResume()throws Exception{
  offline();RadioFragment f=new RadioFragment();f.resumed=false;call(f,"onStart");
  check(reasonCount("BOUND_CAPTURED_START")>0,"start capture is observable");
  check(reasonCount("OWNER_NOT_RESUMED")>0,"not-resumed gate is explicit");
  equal(1,f.view.observer.listeners.size(),"pre-draw is registered before resumed");
  f.resumed=true;f.model.flow.value=error(500);int reads=f.model.flow.reads;f.view.observer.draw();
  equal(reads+1,f.model.flow.reads,"diagnostic adds no flow read to offline inspection");
  equal("1",latest("WAITING_NETWORK").get("count"),"safe error count");
  equal(8|256|1024|2048,mask("WAITING_NETWORK"),"server, known, pending, matching epoch flags");
  int before=f.model.reloads;reads=f.model.flow.reads;online();
  equal(before+1,f.model.reloads,"unchanged qualified retry still happens");
  equal(reads+2,f.model.flow.reads,"online inspection retains initial plus final flow reads");
  check(reasonCount("RELOAD_REQUESTED")>0,"reload is observable");equal(91,f.view.scrollY,"diagnostic does not scroll");retire(f);
 }
 static void deduplicatedAndBounded()throws Exception{
  RadioFragment f=pending(500);int before=decisions(),reloads=f.model.reloads;
  for(int i=0;i<100;i++)f.view.observer.draw();
  equal(before,decisions(),"unchanged pre-draw emits no further decisions");equal(reloads,f.model.reloads,"diagnostic cannot trigger offline reload");
  int totalBefore=decisions();
  for(int i=0;i<100;i++){ContentLanguageRuntime.audited=(i%2)==0;f.view.observer.draw();}
  int added=decisions()-totalBefore;check(added>0&&added<=32,"changing decisions remain within the per-bound budget");
  check(ContentLanguageTrace.events.stream().anyMatch(e->"decision_limit".equals(e.get("stage"))),"last allowed decision announces exhausted budget");
  before=decisions();for(int i=0;i<20;i++){ContentLanguageRuntime.audited=(i%2)==0;f.view.observer.draw();}
  equal(before,decisions(),"exhausted bound does not emit again");ContentLanguageRuntime.audited=true;retire(f);
 }
 static void rejectedStatuses()throws Exception{
  for(Integer status:Arrays.asList(-1,401,429,200)){
   RadioFragment f=pending(status);Map<String,String> event=latest("STATUS_REJECTED");
   equal("1",event.get("count"),"rejected status count");int expected=status<0?16:status==401?32:status==429?64:128;
   equal(expected|256,mask("STATUS_REJECTED"),"status category without error text");int before=f.model.reloads;online();
   equal(before,f.model.reloads,"status exclusion remains unchanged");retire(f);
  }
  RadioFragment f=pending(500);f.model.flow.value=new c.a(Collections.emptyList());f.view.observer.draw();
  equal("0",latest("ERRORS_EMPTY").get("count"),"empty errors are explicit");int before=f.model.reloads;online();
  equal(before,f.model.reloads,"empty errors do not become retryable");retire(f);
 }
 static void pendingWithdrawal()throws Exception{
  RadioFragment f=pending(500);int before=f.model.reloads;ContentLanguageRuntime.epoch++;online();
  check(reasonCount("PENDING_EPOCH_CHANGED")>0,"epoch withdrawal observable");check(reasonCount("ONLINE_NO_PENDING")>0,"no pending is explicit");
  equal(before,f.model.reloads,"changed epoch still blocks reload");retire(f);
  f=pending(500);before=f.model.reloads;f.model.flow.value=error(500);online();
  check(reasonCount("PENDING_STATE_CHANGED")>0,"state withdrawal observable");equal(before,f.model.reloads,"changed state still blocks reload");retire(f);
 }
 static void gatedOfflineObservation()throws Exception{
  offline();ContentLanguageRuntime.audited=false;RadioFragment f=new RadioFragment();call(f,"onStart");f.model.flow.value=error(500);f.view.observer.draw();
  check(reasonCount("AUDIT_DISABLED")>0,"audit gate observable");int before=f.model.reloads;online();ContentLanguageRuntime.audited=true;f.view.observer.draw();
  check(reasonCount("ONLINE_NO_PENDING")>0,"missed offline observation is visible");equal(before,f.model.reloads,"diagnostics do not broaden offline qualification");
  selected=false;f.view.observer.draw();check(reasonCount("SELECTION_DISABLED")>0,"selection gate observable");selected=true;retire(f);
 }
 static void networkUnknown()throws Exception{
  RadioFragment f=pending(500);int before=f.model.reloads;Context.NETWORK.available(new Network(networkId++));Handler.drain();
  check(reasonCount("NETWORK_UNKNOWN")>0,"unknown capabilities are explicit");equal(before,f.model.reloads,"unknown network cannot reload");
  Context.NETWORK.capabilities(true,true);Handler.drain();equal(before+1,f.model.reloads,"validated callback still retries");retire(f);
 }
 static void diagnosticFailureIsOptional()throws Exception{
  offline();ContentLanguageTrace.failDecision=true;RadioFragment f=new RadioFragment();call(f,"onStart");
  equal(1,f.view.observer.listeners.size(),"trace failure cannot prevent pre-draw capture");f.model.flow.value=error(500);f.view.observer.draw();
  int before=f.model.reloads;online();equal(before+1,f.model.reloads,"trace failure cannot prevent qualified retry");retire(f);
 }
 static void captureBudget()throws Exception{
  RadioFragment f=new RadioFragment();View view=f.view;RadioViewModel model=f.model;int before=captures();
  for(int i=0;i<100;i++){f.model=i%2==0?model:null;f.view=null;render(f);}
  equal(16,captures()-before,"capture failures have a process budget");
  check(ContentLanguageTrace.events.stream().anyMatch(e->"capture_decision_limit".equals(e.get("stage"))),"capture budget exhaustion is visible");
  f.model=model;f.view=view;call(f,"onStart");check(reasonCount("BOUND_CAPTURED_START")>0,"exhausted diagnostics cannot prevent valid capture");retire(f);
 }
 static void privacy(){
  for(Map<String,String> event:ContentLanguageTrace.events){
   if(!event.get("stage").contains("decision"))continue;
   check(event.get("reason").matches("[A-Z_]+"),"decision reason is a fixed enum");
   check(event.get("count").matches("[0-9]+"),"count is a bounded number");
   int count=Integer.parseInt(event.get("count")),mask=Integer.parseInt(event.get("changed_mask"));
   check(count<=33&&mask>=0&&mask<4096,"public counters are bounded");
   equal(new HashSet<>(Arrays.asList("event","stage","reason","profile","count","changed_mask","visual_verified")),event.keySet(),"no new diagnostic fields or private text");
  }
 }
 public static void main(String[] args)throws Exception{
  ContentLanguageEditorialRecovery.install(ContentLanguageEditorialRecoveryDiagnosticTests.class.getClassLoader(),()->selected);Handler.drain();
  startsBeforeResume();deduplicatedAndBounded();rejectedStatuses();pendingWithdrawal();gatedOfflineObservation();networkUnknown();diagnosticFailureIsOptional();captureBudget();privacy();
  equal(0,ContentLanguageTrace.failures,"no recovery contract failure");
  System.out.println("Editorial recovery diagnostic fixtures: "+checks+" assertions; synthetic only, real Radio recovery NOT established");
 }
}
'''

root = Path(args.build_dir)
src, classes = root / 'src', root / 'classes'
classes.mkdir(parents=True, exist_ok=True)
files = []
for name, body in fixtures.items():
    path = src / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(body, encoding='utf-8')
    files.append(str(path))
javac = shutil.which('javac')
compiler = [javac] if javac else ['java', '-m', 'jdk.compiler/com.sun.tools.javac.Main']
subprocess.run([*compiler, '--release', '8', '-encoding', 'UTF-8', '-d', str(classes), args.recovery, *files], check=True)
subprocess.run(['java', '-cp', str(classes), 'cn.cxits.amenhancer.ContentLanguageEditorialRecoveryDiagnosticTests'], check=True)
