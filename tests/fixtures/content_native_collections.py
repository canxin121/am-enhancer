# Synthetic ABI contracts only. No Apple implementation or device execution.
def add_native_collection_fixtures(fixtures):
    fixtures["com/apple/android/music/model/CollectionItemView.java"] = """
package com.apple.android.music.model;
public interface CollectionItemView { long getPersistentId(); int getContentType(); }
"""
    fixtures["com/apple/android/music/model/Song.java"] = """
package com.apple.android.music.model;
public final class Song implements CollectionItemView {
 public long persistent,rawCatalog; public String catalog,title,artist,album,cloud;
 public int endpoint=3,contentType=1; public boolean downloaded,downloadIndexed,custom,uploaded;
 public Song(long p,String c,String t,String a,String b,String cloud,boolean d){persistent=p;catalog=c;title=t;artist=a;album=b;this.cloud=cloud;downloaded=downloadIndexed=d;try{rawCatalog=Long.parseLong(c);}catch(Exception ignored){}}
 public long getPersistentId(){return persistent;}public int getContentType(){return contentType;}
 public String getSubscriptionStoreId(){return catalog;}public String getTitle(){return title;}
 public String getArtistName(){return artist;}public String getCollectionName(){return album;}
 public String getCloudLibraryUniversalId(){return cloud;}public boolean isDownloaded(){return downloaded;}
 public boolean hasCustomLyrics(){return custom;}public boolean isArtistUploadedContent(){return uploaded;}
}
"""
    for kind,number in [("Album",3),("Artist",6)]:
        fixtures["com/apple/android/music/model/"+kind+"CollectionItem.java"] = """
package com.apple.android.music.model;
public class %sCollectionItem implements CollectionItemView {
 public long persistent;public String catalog,cloud,title,artist;public int contentType=%d,mediaType=1;public boolean downloaded;
 public %sCollectionItem(long p,String c,String cloud,String t,String a,boolean d){persistent=p;catalog=c;this.cloud=cloud;title=t;artist=a;downloaded=d;}
 public fixture.NativeInventory.Results owner;
 private void alive(){if(owner!=null&&owner.g()){fixture.NativeInventory.borrowedModelReads++;throw new AssertionError("collection DTO accessed after result release");}}
 public long getPersistentId(){alive();return persistent;}public int getContentType(){alive();return contentType;}
 public String getId(){alive();return catalog;}public String getCloudId(){alive();return cloud;}public String getTitle(){alive();return title;}
 public String getArtistName(){alive();return artist;}public boolean isDownloaded(){alive();return downloaded;}
 public int getAlbumMediaType(){alive();return mediaType;}
 %s
}
""" % (kind,number,kind,"""public String nonRepresentativeTitle="";public long representative;public int libraryCount=-1;
 public String getNonRepresentativeAlbumTitle(){alive();return nonRepresentativeTitle;}
 public long getRepresentativeItemPersistentID(){alive();return representative;}
 public int getItemCount(){alive();return libraryCount;}""" if kind=="Album" else "")
    fixtures["com/apple/android/music/model/Album.java"] = """
package com.apple.android.music.model;
public final class Album extends AlbumCollectionItem {
 public Album(long p,String c,String cloud,String t,String a,boolean d){super(p,c,cloud,t,a,d);}
}
"""
    fixtures["fixture/NativeInventory.java"] = """
package fixture;
import java.util.*;import java.util.concurrent.*;import com.apple.android.music.model.*;
public final class NativeInventory {
 public static int cloud=7,downloads=8,reads,lastLimit,lastOffset,memberReads,filterCreates,filterReleases,resultReleases,referenceReleases,borrowedModelReads,resultReleaseAfterFilter;
 public static boolean ready=true,deferNextMember,invalidMemberResult,fullMemberResults;public static Integer memberCountOverride;public static Runnable onRead,onMemberRead;public static java.util.function.IntConsumer onMemberItem;
 public static final List<Song> songs=new ArrayList<>();
 public static final List<AlbumCollectionItem> albums=new ArrayList<>();
 public static final List<ArtistCollectionItem> artists=new ArrayList<>();
 public static final Map<Long,List<Song>> albumMembers=new HashMap<>(),artistMembers=new HashMap<>();
 public static final List<String> operations=new ArrayList<>();
 public static final List<Filter> filters=new ArrayList<>();
 public static CountDownLatch subscribed;public static Runnable lateSuccess;
 public interface Filter {long pid();String role();boolean released();}
 public static final class Pending {public final Results result;Pending(Results r){result=r;}}
 public static void reset(){songs.clear();albums.clear();artists.clear();albumMembers.clear();artistMembers.clear();operations.clear();filters.clear();cloud=7;downloads=8;ready=true;onRead=onMemberRead=null;onMemberItem=null;deferNextMember=invalidMemberResult=fullMemberResults=false;memberCountOverride=null;lateSuccess=null;subscribed=null;reads=lastLimit=lastOffset=memberReads=filterCreates=filterReleases=resultReleases=referenceReleases=borrowedModelReads=resultReleaseAfterFilter=0;}
 public static Object read(String op,boolean downloaded,int offset,int limit,Filter filter,int albumMask){
  reads++;lastLimit=limit;lastOffset=offset;operations.add(op+":"+offset+":"+limit+":"+downloaded);
  if(onRead!=null){Runnable r=onRead;onRead=null;r.run();}
  List<?> source;
  if(op.equals("songs"))source=songs;
  else if(op.equals("albums"))source=albums;
  else if(op.equals("artists"))source=artists;
  else{
   if(filter==null||filter.released())throw new AssertionError("missing/live host filter");
   if(op.equals("album-members")&&!filter.role().equals("album"))throw new AssertionError("album filter role changed");
   if(op.equals("artist-members")&&!(filter.role().equals("artist")||filter.role().equals("album_artist")))throw new AssertionError("artist role guessed");
   memberReads++;if(onMemberRead!=null){Runnable r=onMemberRead;onMemberRead=null;r.run();}
   Map<Long,List<Song>> groups=op.equals("album-members")?albumMembers:artistMembers;
   source=groups.getOrDefault(filter.pid(),Collections.emptyList());
  }
  List<Object> selected=new ArrayList<>();
  for(Object value:source){
   if(op.equals("albums")&&(albumMask&(((AlbumCollectionItem)value).getContentType()==5?2:1))==0)continue;
   if(!downloaded||downloaded(value))selected.add(value);
  }
  List<Object> page=new ArrayList<>();
  if(filter!=null&&fullMemberResults)page.addAll(selected);else for(int i=offset;i<selected.size()&&page.size()<limit;i++)page.add(selected.get(i));
  Results result=new Results(page,filter!=null&&invalidMemberResult,filter==null?null:memberCountOverride,filter);
  if(filter!=null&&deferNextMember){deferNextMember=false;return new Pending(result);}
  return result;
 }
 private static boolean downloaded(Object value){return value instanceof Song?((Song)value).downloadIndexed:value instanceof AlbumCollectionItem?((AlbumCollectionItem)value).downloaded:((ArtistCollectionItem)value).downloaded;}
 public static final class Results{
  private boolean released;private final boolean invalid;private final Integer countOverride;private final Filter filter;private final int cloudVersion=cloud,downloadVersion=downloads;private final List<Object> items;
  public Results(){this(Collections.emptyList());}public Results(List<Object> values){this(values,false,null,null);}public Results(List<Object> values,boolean invalid,Integer countOverride,Filter filter){items=new ArrayList<>(values);this.invalid=invalid;this.countOverride=countOverride;this.filter=filter;}
  public boolean g(){return released||invalid||filter!=null&&invalidMemberResult;}public int getItemCount(){Integer count=filter==null?countOverride:memberCountOverride;return released?0:count==null?items.size():count;}
  public int l(){return cloudVersion;}public int k(){return downloadVersion;}
  public Object getItemAtIndex(int n){
   if(released)throw new AssertionError("released result used");if(filter!=null){if(filter.released())throw new AssertionError("member filter released during result use");if(onMemberItem!=null)onMemberItem.accept(n);}Object value=items.get(n);
   if(value instanceof AlbumCollectionItem){AlbumCollectionItem v=(AlbumCollectionItem)value;Album copy=new Album(v.persistent,v.catalog,v.cloud,v.title,v.artist,v.downloaded);copy.contentType=v.contentType;copy.mediaType=v.mediaType;copy.nonRepresentativeTitle=v.nonRepresentativeTitle;copy.representative=v.representative;copy.libraryCount=v.libraryCount;copy.owner=this;return copy;}
   if(value instanceof ArtistCollectionItem){ArtistCollectionItem v=(ArtistCollectionItem)value;ArtistCollectionItem copy=new ArtistCollectionItem(v.persistent,v.catalog,v.cloud,v.title,v.artist,v.downloaded);copy.contentType=v.contentType;copy.mediaType=v.mediaType;copy.owner=this;return copy;}
   return value;
  }
  public Pointer m(){if(released)throw new AssertionError("released native pointer used");return new Pointer(items);}
  public void release(){if(released)throw new AssertionError("result released twice");if(filter!=null&&filter.released()){resultReleaseAfterFilter++;throw new AssertionError("native result released after filter");}released=true;resultReleases++;}
 }
 public static final class Pointer{private final List<Object> rows;Pointer(List<Object> rows){this.rows=rows;}public NativeResults get(){return new NativeResults(rows);}}
 public static final class NativeResults{private final List<Object> rows;NativeResults(List<Object> rows){this.rows=rows;}public Reference getItemAtIdx(int i){return new Reference((Song)rows.get(i));}}
 public static final class Reference{private final Song song;private boolean released;Reference(Song s){song=s;}public Entity get(){if(released)throw new AssertionError();return new Entity(song);}public void deallocate(){if(released)throw new AssertionError("reference double release");released=true;referenceReleases++;}}
 public static final class Entity{private final Song song;Entity(Song s){song=s;}public long persistentID(){return song.persistent;}public int get32BitNumericProperty(int p){if(p!=200)throw new AssertionError();return song.endpoint;}public long get64BitNumericProperty(int p){if(p!=1)throw new AssertionError();return song.rawCatalog;}}
}
"""
    for query,filter_package,rx,consumer,dispose in [("G5","F5","Sf","Wf","f"),("H5","G5","Zf","dg","e")]:
        setter="c" if query=="G5" else "d"
        fixtures[query+"/g.java"] = "package %s;public class g{public enum a{Downloaded,None}public enum c{MediaTypeSong,MediaTypeMusicVideo}public boolean downloaded;public int mediaMask=1;private final h range=new h();public void %s(a f){downloaded=f==a.Downloaded;}public h h(){return range;}}" % (query,setter)
        fixtures[query+"/f.java"] = "package %s;public final class f extends g{public static final class a{private int mask=1;public void c(g.c t){mask=t==g.c.MediaTypeSong?1:2;}public g a(){f q=new f();q.mediaMask=mask;return q;}}}" % query
        fixtures[query+"/a$a.java"] = "package %s;public enum a$a{ALBUM(1),COMPILATION(2);public final int mask;a$a(int value){mask=value;}}" % query
        fixtures[query+"/a.java"] = "package %s;public final class a extends g{public int albumMask=1;public static final class b{private int mask=3,albumMask=1;public void b(a$a kind){albumMask|=kind.mask;}public void c(g.c t){mask|=t==g.c.MediaTypeSong?1:2;}public void e(g.c t){mask=t==g.c.MediaTypeSong?1:2;}public g a(){%s.a q=new %s.a();q.mediaMask=mask;q.albumMask=albumMask;return q;}}}" % (query,query,query)
        fixtures[query+"/b.java"] = "package %s;public final class b extends g{public static final class a{public g a(){return new b();}}}" % query
        fixtures[query+"/h.java"] = "package %s;public final class h{public com.apple.android.medialibrary.javanative.medialibrary.query.params.SVQueryRange b=new com.apple.android.medialibrary.javanative.medialibrary.query.params.SVQueryRange(0,100);}" % query
        fixtures[consumer+"/e.java"] = "package %s;public interface e{void accept(Object value)throws Exception;}" % consumer
        fixtures[rx+"/o.java"] = """
package %s;public final class o{
 private final Object value;public o(Object value){this.value=value;}
 public Disposable k(%s.e success,%s.e failure)throws Exception{
  if(value instanceof fixture.NativeInventory.Pending){
   fixture.NativeInventory.Pending pending=(fixture.NativeInventory.Pending)value;
   fixture.NativeInventory.lateSuccess=()->{try{success.accept(pending.result);}catch(Exception e){throw new RuntimeException(e);}};
   if(fixture.NativeInventory.subscribed!=null)fixture.NativeInventory.subscribed.countDown();
  }else success.accept(value);
  return new Disposable();
 }
 public static final class Disposable{public void %s(){}}
}
""" % (rx,consumer,consumer,dispose)
        fixtures[filter_package+"/d.java"] = """
package %s;import com.apple.android.music.model.CollectionItemView;
public final class d implements fixture.NativeInventory.Filter{
 private final long pid;private final String role;private boolean released;
 private d(long pid,String role){this.pid=pid;this.role=role;fixture.NativeInventory.filterCreates++;fixture.NativeInventory.filters.add(this);}
 public static d a(CollectionItemView item){
  int t=item.getContentType();String role=t==3||t==5||t==26?"album":t==6?"album_artist":t==33?"artist":null;
  return role==null?null:new d(item.getPersistentId(),role);
 }
 public long pid(){return pid;}public String role(){return role;}public boolean released(){return released;}
 public void d(){if(released)throw new AssertionError("filter released twice");released=true;fixture.NativeInventory.filterReleases++;}
 protected void finalize()throws Throwable{try{if(!released)d();}finally{super.finalize();}}
}
""" % filter_package
    fixtures["com/apple/android/medialibrary/library/a.java"] = """
package com.apple.android.medialibrary.library;
public final class a {
 public static a W(){return new a();}public boolean isReady(){return fixture.NativeInventory.ready;}
 private static void requireQuery(String op,Object query,int mask,Class<?> song,Class<?> album,Class<?> artist){Class<?> expected=op.equals("albums")?album:op.equals("artists")?artist:song;if(query.getClass()!=expected)throw new NullPointerException("native result pointer absent for incompatible query params: "+op);if(mask!=1)throw new AssertionError("collection inventory must request songs only");}
 private static Object old(String op,G5.g q,fixture.NativeInventory.Filter f){requireQuery(op,q,q.mediaMask,G5.f.class,G5.a.class,G5.b.class);return fixture.NativeInventory.read(op,q.downloaded,q.h().b.offset,q.h().b.limit,f,q instanceof G5.a?((G5.a)q).albumMask:3);}
 private static Object newer(String op,H5.g q,fixture.NativeInventory.Filter f){requireQuery(op,q,q.mediaMask,H5.f.class,H5.a.class,H5.b.class);return fixture.NativeInventory.read(op,q.downloaded,q.h().b.offset,q.h().b.limit,f,q instanceof H5.a?((H5.a)q).albumMask:3);}
 public Sf.o g(G5.g q){return new Sf.o(old("songs",q,null));}
 public Sf.o y(G5.g q){return new Sf.o(old("albums",q,null));}
 public Sf.o n(G5.g q){return new Sf.o(old("artists",q,null));}
 public Sf.o s(F5.d f,G5.g q){return new Sf.o(old("album-members",q,f));}
 public Sf.o D(F5.d f,G5.g q){return new Sf.o(old("artist-members",q,f));}
 public Zf.o v(H5.g q){return new Zf.o(newer("songs",q,null));}
 public Zf.o L(H5.g q){return new Zf.o(newer("albums",q,null));}
 public Zf.o B(H5.g q){return new Zf.o(newer("artists",q,null));}
 public Zf.o E(G5.d f,H5.g q){return new Zf.o(newer("album-members",q,f));}
 public Zf.o z(G5.d f,H5.g q){return new Zf.o(newer("artist-members",q,f));}
}
"""
    fixtures["Fg/i.java"]="package Fg;public final class i{public static final i a=new i();}"
    fixtures["Gg/a.java"]="package Gg;public enum a{COROUTINE_SUSPENDED}"
    fixtures["Bg/s.java"]="package Bg;public final class s{public static void b(Object o)throws Throwable{if(o instanceof Throwable)throw (Throwable)o;}}"
    fixtures["A0/h.java"]="package A0;public final class h{public static da.c singleton=new da.c();}"
    fixtures["da/c.java"]="package da;public final class c{public com.apple.android.music.storeapi.stores.AccountStore a(){return new com.apple.android.music.storeapi.stores.AccountStore();}}"
    fixtures["u8/E.java"]="package u8;import java.util.*;public final class E{public Object Q(kotlin.coroutines.Continuation c){return com.apple.android.music.storeapi.model.Account.sf;}public Object v(String path,Map params,kotlin.coroutines.Continuation c)throws Exception{return fixture.Server.readTyped(path+\":\"+params.get(\"l\"));}}"
    fixtures["u8/o1.java"]="package u8;public final class o1{final String url;public o1(String u,kotlin.coroutines.Continuation c,E f){url=u;}public Object invoke(Object c){return fixture.Server.read(url);}}"
