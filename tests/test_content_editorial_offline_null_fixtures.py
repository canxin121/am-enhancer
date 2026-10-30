#!/usr/bin/env python3
"""Exercise the audited nullable Radio Error payload against synthetic Android ABI.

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
parser.add_argument('--build-dir', default='build/content-editorial-offline-null-fixtures')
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
fixtures['cn/cxits/amenhancer/ContentLanguageEditorialOfflineNullTests.java'] = r'''
package cn.cxits.amenhancer;
import android.content.Context;import android.net.*;import android.os.Handler;import android.view.View;
import com.apple.android.music.radio3.*;import de.robv.android.xposed.XposedBridge;import java.util.*;
public final class ContentLanguageEditorialOfflineNullTests {
 static int checks,networkId=1;static boolean selected=true;
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static void equal(Object expected,Object actual,String message){check(Objects.equals(expected,actual),message+" expected="+expected+" actual="+actual);}
 static void call(RadioFragment f,String name)throws Exception{XposedBridge.invoke(RadioFragment.class.getMethod(name),f);}
 static void render(RadioFragment f)throws Exception{XposedBridge.invoke(RadioFragment.class.getMethod("w1",z0.m.class),f,new z0.m());}
 static c.a missing(){return new c.a(null);}
 static c.a error(Integer status){return new c.a(new ArrayList<>(Arrays.asList(new com.apple.android.music.mediaapi.models.Error(status))));}
 static void online(){Context.NETWORK.online(networkId++);Handler.drain();}
 static void offline(){Context.NETWORK.offline();Handler.drain();}
 static void retire(RadioFragment f)throws Exception{call(f,"onStop");call(f,"onDestroyView");}
 static RadioFragment show(Object state,boolean retain)throws Exception{
  RadioFragment f=new RadioFragment();f.model.retainError=retain;call(f,"onStart");f.model.flow.value=state;render(f);f.view.observer.draw();return f;
 }
 static RadioFragment pendingNull(boolean retain)throws Exception{offline();return show(missing(),retain);}
 static void offlineValidatedExactlyOnce()throws Exception{
  RadioFragment f=pendingNull(true);Object original=f.model.flow.value;int before=f.model.reloads;
  for(int i=0;i<20;i++)f.view.observer.draw();equal(before,f.model.reloads,"offline cannot itself invoke reload");
  Context.NETWORK.available(new Network(networkId++));Handler.drain();equal(before,f.model.reloads,"available without capabilities cannot reload");
  Context.NETWORK.capabilities(true,false);Handler.drain();equal(before,f.model.reloads,"Internet without validation cannot reload");
  Context.NETWORK.capabilities(false,true);Handler.drain();equal(before,f.model.reloads,"validation without Internet cannot reload");
  Context.NETWORK.capabilities(true,true);Handler.drain();
  equal(before+1,f.model.reloads,"offline null-details Error must reload exactly once after validated return");
  check(f.model.flow.value==original,"synthetic host retains the same Error to test retry-loop prevention");
  for(int i=0;i<20;i++){Context.NETWORK.capabilities(true,true);Handler.drain();f.view.observer.draw();}
  equal(before+1,f.model.reloads,"same Error cannot loop on repeated callbacks or pre-draw");
  offline();f.view.observer.draw();online();equal(before+1,f.model.reloads,"same Bound/state/epoch cannot retry on another network cycle");
  equal(91,f.view.scrollY,"recovery does not change scroll position");retire(f);
 }
 static void realHostReloadCanLeaveError()throws Exception{
  RadioFragment f=pendingNull(false);int before=f.model.reloads;online();equal(before+1,f.model.reloads,"null payload reaches normal host reload");
  check(f.model.flow.value instanceof c.cSuccess,"synthetic normal host reload can recover its own state");retire(f);
 }
 static void onlineDoesNotArm()throws Exception{
  online();RadioFragment f=show(missing(),true);int before=f.model.reloads;
  for(int i=0;i<20;i++){f.view.observer.draw();Context.NETWORK.capabilities(true,true);Handler.drain();}
  equal(before,f.model.reloads,"online null-details Error without offline evidence cannot reload");retire(f);
 }
 static void unknownDoesNotArm()throws Exception{
  online();Context.NETWORK.available(new Network(networkId++));Handler.drain();RadioFragment f=show(missing(),true);int before=f.model.reloads;
  for(int i=0;i<10;i++)f.view.observer.draw();Context.NETWORK.capabilities(true,true);Handler.drain();
  equal(before,f.model.reloads,"unknown capabilities are not offline evidence for null details");retire(f);
 }
 static void pendingChangedBeforeOnline()throws Exception{
  List<Object> replacements=Arrays.asList(error(401),error(403),error(400),error(404),error(429),error(-1),new c.a(Collections.emptyList()),new c.a(Arrays.asList(new com.apple.android.music.mediaapi.models.Error(500),new com.apple.android.music.mediaapi.models.Error(401))),new c.a(Arrays.asList((com.apple.android.music.mediaapi.models.Error)null)),missing(),c.b.INSTANCE,new c.cSuccess());
  for(int i=0;i<replacements.size();i++){
   RadioFragment f=pendingNull(true);int before=f.model.reloads;f.model.flow.value=replacements.get(i);
   online();equal(before,f.model.reloads,"changed/null-to-disallowed state before online withdraws pending case="+i);retire(f);
  }
 }
 static void disallowedStateNeverArms()throws Exception{
  List<Object> states=Arrays.asList(error(401),error(403),error(400),error(429),new c.a(Collections.emptyList()),new c.a(Arrays.asList(new com.apple.android.music.mediaapi.models.Error(500),new com.apple.android.music.mediaapi.models.Error(401))),new c.a(Arrays.asList((com.apple.android.music.mediaapi.models.Error)null)));
  for(int i=0;i<states.size();i++){
   offline();RadioFragment f=show(states.get(i),true);int before=f.model.reloads;online();
   equal(before,f.model.reloads,"null-only change does not broaden other state qualification case="+i);retire(f);
  }
 }
 static void staleOwnerOrEpoch()throws Exception{
  for(String mode:Arrays.asList("epoch","hidden","view","model","flow","not_resumed","not_added","offscreen","detached","stop","destroy","selection","audit")){
   RadioFragment f=pendingNull(true);RadioViewModel original=f.model;View view=f.view;int before=original.reloads;
   if(mode.equals("epoch"))ContentLanguageRuntime.epoch++;
   else if(mode.equals("hidden"))f.visible=false;
   else if(mode.equals("view"))f.view=new View();
   else if(mode.equals("model"))f.model=new RadioViewModel();
   else if(mode.equals("flow"))f.model.flow=new RadioViewModel.Flow();
   else if(mode.equals("not_resumed"))f.resumed=false;
   else if(mode.equals("not_added"))f.added=false;
   else if(mode.equals("offscreen"))view.onscreen=false;
   else if(mode.equals("detached"))view.detach();
   else if(mode.equals("stop"))call(f,"onStop");
   else if(mode.equals("destroy"))call(f,"onDestroyView");
   else if(mode.equals("selection"))selected=false;
   else if(mode.equals("audit"))ContentLanguageRuntime.audited=false;
   online();equal(before,original.reloads,"null-details pending is withdrawn for "+mode);
   selected=true;ContentLanguageRuntime.audited=true;if(!mode.equals("destroy"))retire(f);
   equal(0,view.observer.listeners.size(),"retirement removes pre-draw after "+mode);
   equal(0,view.listeners.size(),"retirement removes attach listener after "+mode);
  }
 }
 static void finalGuardRaces()throws Exception{
  for(String mode:Arrays.asList("epoch","state","hidden","view","selection","audit")){
   RadioFragment f=pendingNull(true);int before=f.model.reloads;
   f.model.flow.onRead=()->{
    if(mode.equals("epoch"))ContentLanguageRuntime.epoch++;
    else if(mode.equals("state"))f.model.flow.value=error(401);
    else if(mode.equals("hidden"))f.visible=false;
    else if(mode.equals("view"))f.view=new View();
    else if(mode.equals("selection"))selected=false;
    else if(mode.equals("audit"))ContentLanguageRuntime.audited=false;
   };
   online();equal(before,f.model.reloads,"final guard rejects an online inspection race for "+mode);
   selected=true;ContentLanguageRuntime.audited=true;retire(f);
  }
 }
 static void aNewOfflineObservationCanQualify()throws Exception{
  for(String mode:Arrays.asList("state","epoch")){
   RadioFragment f=pendingNull(true);int before=f.model.reloads;
   if(mode.equals("state"))f.model.flow.value=missing();else ContentLanguageRuntime.epoch++;
   f.view.observer.draw();online();equal(before+1,f.model.reloads,"new legal offline observation can qualify current "+mode);retire(f);
  }
 }
 public static void main(String[] args)throws Exception{
  ContentLanguageEditorialRecovery.install(ContentLanguageEditorialOfflineNullTests.class.getClassLoader(),()->selected);Handler.drain();
  offlineValidatedExactlyOnce();realHostReloadCanLeaveError();onlineDoesNotArm();unknownDoesNotArm();pendingChangedBeforeOnline();disallowedStateNeverArms();staleOwnerOrEpoch();finalGuardRaces();aNewOfflineObservationCanQualify();
  equal(0,ContentLanguageTrace.failures,"no recovery contract or reflection failure");
  System.out.println("Editorial offline-null production fixtures: "+checks+" assertions; synthetic only, real Radio recovery NOT established");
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
subprocess.run(['java', '-cp', str(classes), 'cn.cxits.amenhancer.ContentLanguageEditorialOfflineNullTests'], check=True)
