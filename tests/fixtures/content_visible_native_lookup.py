# Synthetic metadata-query ABI only. No Apple implementation or private IDs.
def add_visible_native_lookup_fixtures(fixtures):
    fixtures["com/apple/android/medialibrary/library/MediaLibrary.java"] = """
package com.apple.android.medialibrary.library;
public final class MediaLibrary { public enum e { EntityTypeTrack } }
"""
    key = "G5/d.java"
    anchor = " public static d a(CollectionItemView item){"
    assert fixtures[key].count(anchor) == 1
    fixtures[key] = fixtures[key].replace(anchor, """
 public enum b { ID_TYPE_PID }
 public d(com.apple.android.medialibrary.library.MediaLibrary.e entity,b identity,long pid){
  this(pid,checked(entity,identity));
 }
 private static String checked(com.apple.android.medialibrary.library.MediaLibrary.e entity,b identity){
  if(entity!=com.apple.android.medialibrary.library.MediaLibrary.e.EntityTypeTrack||identity!=b.ID_TYPE_PID)
   throw new AssertionError("metadata lookup guessed an entity or ID kind");
  return "song";
 }
""" + anchor)
    key = "com/apple/android/medialibrary/library/a.java"
    anchor = " public static a W(){return new a();}public boolean isReady(){return fixture.NativeInventory.ready;}"
    assert fixtures[key].count(anchor) == 1
    fixtures[key] = fixtures[key].replace(anchor, anchor + """
 public Zf.o d(java.util.List<G5.d> filters,H5.g query){return new Zf.o(fixture.NativeVisibleLookup.read(filters,query));}
""")
    fixtures["fixture/NativeVisibleLookup.java"] = """
package fixture;
import java.util.*;
import com.apple.android.music.model.Song;
public final class NativeVisibleLookup {
 public static final Map<Long,List<Song>> records=new HashMap<>();
 public static int reads;public static long lastPid;public static G5.d lastFilter;
 public static Runnable beforeSnapshot,afterSnapshot;public static boolean deferNext,returnNull;
 public static void reset(){records.clear();reads=0;lastPid=0;lastFilter=null;beforeSnapshot=afterSnapshot=null;deferNext=returnNull=false;}
 public static Object read(List<G5.d> filters,H5.g query){
  if(filters==null||filters.size()!=1||query!=null)throw new AssertionError("expected the audited single-PID nullable metadata overload");
  G5.d filter=filters.get(0);
  if(filter==null||filter.released()||!filter.role().equals("song")||filter.pid()==0)
   throw new AssertionError("native metadata requires one live typed song PID");
  reads++;lastPid=filter.pid();lastFilter=filter;
  if(beforeSnapshot!=null){Runnable callback=beforeSnapshot;beforeSnapshot=null;callback.run();}
  if(returnNull)return null;
  List<Object> rows=new ArrayList<>();rows.addAll(records.getOrDefault(lastPid,Collections.emptyList()));
  NativeInventory.Results result=new NativeInventory.Results(rows);
  if(afterSnapshot!=null){Runnable callback=afterSnapshot;afterSnapshot=null;callback.run();}
  if(deferNext){deferNext=false;return new NativeInventory.Pending(result);}
  return result;
 }
}
"""
