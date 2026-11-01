package cn.cxits.amenhancer;

import java.util.*;

/** Offline policy fixtures. These do not execute Apple native code or LSPosed. */
public final class ContentLanguageSourcePolicyTests {
    private static int checks;
    private static void check(boolean value,String name) { checks++; if(!value)throw new AssertionError(name); }
    public static void main(String[] args) {
        for(String type:Arrays.asList("albums","artists")){
            String path="/v1/me/library/"+type+"?ids=l.synthetic1,l.synthetic2&include=catalog";
            check(ContentLanguageSourcePolicy.rawReadUrl(path).endsWith(path),"exact bounded native association batch "+type);
            for(String query:Arrays.asList("ids=l.synthetic1","ids=l.synthetic1,l.synthetic1&include=catalog","ids=l.synthetic1&include=catalog&limit=8",
                    "ids=l.a,l.b,l.c,l.d,l.e,l.f,l.g,l.h,l.i&include=catalog","ids=l.a,,l.b&include=catalog","ids=l.a/unsafe&include=catalog","ids=l.a&include=tracks")){
                boolean refused=false;try{ContentLanguageSourcePolicy.rawReadUrl("/v1/me/library/"+type+"?"+query);}catch(IllegalArgumentException expected){refused=true;}
                check(refused,"native association batch requires only unique bounded identities and catalog include");
            }
        }
        for(String type:Arrays.asList("songs","playlists")){
            boolean refused=false;try{ContentLanguageSourcePolicy.rawReadUrl("/v1/me/library/"+type+"?ids=l.a&include=catalog");}catch(IllegalArgumentException expected){refused=true;}
            check(refused,"association batch does not widen unrelated library endpoints");
        }
        check("ja".equals(ContentLanguageSourcePolicy.negotiate("ja-JP",Arrays.asList("ja","en-US"))),"Japan supported bare language");
        check("en-US".equals(ContentLanguageSourcePolicy.negotiate("en-US",Arrays.asList("ja","en-US"))),"exact before reduction");
        check("".equals(ContentLanguageSourcePolicy.negotiate("en-GB",Arrays.asList("en-US"))),"do not invent a supported region");
        check("".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh-Hant"))),"do not conflate Chinese scripts");
        check("".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh"))),"do not discard explicit script");
        check("zh-Hans-CN".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh-Hans-CN","en-US"))),"unique supported script region");
        check("".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh-Hans-CN","zh-Hans-SG"))),"ambiguous script regions refused");
        check("zh-Hans".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans-CN",Arrays.asList("zh-Hans"))),"script preserving reduction");
        check("".equals(ContentLanguageSourcePolicy.negotiate("ja-JP",Collections.emptyList())),"no fabricated capability");
        check("".equals(ContentLanguageSourcePolicy.negotiate("ja-JP",null)),"absent capability fails closed");
        check("".equals(ContentLanguageSourcePolicy.tag("ja_JP")),"invalid underscore rejected");
        check("".equals(ContentLanguageSourcePolicy.tag("ja-JP\n")),"control chars rejected");
        check("".equals(ContentLanguageSourcePolicy.tag("https://example.com")),"URL is not a language");
        check("ja-JP".equals(ContentLanguageSourcePolicy.tag("JA-jp")),"canonical casing");
        check(ContentLanguageSourcePolicy.baselineMatches("Original","Artist","Album","Original","Artist","Album"),"exact official baseline");
        check(!ContentLanguageSourcePolicy.baselineMatches("My edit","Artist","Album","Original","Artist","Album"),"custom title preserved");
        check(!ContentLanguageSourcePolicy.baselineMatches("Original","Personal artist","Album","Original","Artist","Album"),"custom artist preserved");
        check(!ContentLanguageSourcePolicy.baselineMatches("Original","Artist","Personal album","Original","Artist","Album"),"custom album preserved");
        check(!ContentLanguageSourcePolicy.baselineMatches("","Artist","Album","Original","Artist","Album"),"missing baseline not proof");
        check(!ContentLanguageSourcePolicy.baselineMatches("Original","","","Original","Artist","Album"),"missing original fields cannot authorize a different full group");
        check(ContentLanguageSourcePolicy.baselineMatches("Artist",null,"","Artist","",null),"absent optional fields match only an equally absent official field");
        check(ContentLanguageSourcePolicy.catalogId("1234567890"),"numeric official catalog identity");
        check(!ContentLanguageSourcePolicy.catalogId("i.123456"),"library id is not catalog id");
        check(!ContentLanguageSourcePolicy.catalogId("0"),"zero id refused");
        check(!ContentLanguageSourcePolicy.catalogId("123/lyrics"),"path injection refused");
        check(!ContentLanguageSourcePolicy.catalogId("-10"),"local persistent id is not catalog id");
        check(ContentLanguageSourcePolicy.visibleLibraryAlias("playlists","cloud:p.synthetic"),"exact cloud playlist may request independent source proof");
        for(String alias:Arrays.asList("library:123","cloud:pl.synthetic","cloud:p.","cloud:p.unsafe/path","catalog:playlists:pl.synthetic"))
            check(!ContentLanguageSourcePolicy.visibleLibraryAlias("playlists",alias),"playlist alias does not guess native or catalog ownership "+alias);
        check(ContentLanguageSourcePolicy.explicitSubscription(3,123,"123"),"explicit native subscription identity");
        check(!ContentLanguageSourcePolicy.explicitSubscription(0,123,"123"),"unknown native source stays original despite subscription id");
        check(!ContentLanguageSourcePolicy.explicitSubscription(2,123,"123"),"matched imported song stays original despite catalog association");
        check(!ContentLanguageSourcePolicy.explicitSubscription(1,123,"123"),"purchased source stays original");
        check(!ContentLanguageSourcePolicy.explicitSubscription(3,123,"124"),"native and model identity mismatch");
        check(!ContentLanguageSourcePolicy.explicitSubscription(3,0,"0"),"subscription zero identity rejected");
        ContentLanguageSourcePolicy.Cursor first=new ContentLanguageSourcePolicy.Cursor("");
        check(first.fresh && first.offset==0,"first page");
        ContentLanguageSourcePolicy.Cursor page2=new ContentLanguageSourcePolicy.Cursor(ContentLanguageSourcePolicy.Cursor.next(100,7,8));
        check(page2.offset==100 && page2.matches(7,8),"persistent second-page cursor");
        check(!page2.matches(8,8),"cloud changes break snapshot");
        check(!page2.matches(7,9),"download changes break snapshot");
        ContentLanguageSourcePolicy.Cursor recovered=new ContentLanguageSourcePolicy.Cursor("200:7:8");
        check(!recovered.fresh && recovered.offset==200 && recovered.matches(7,8),"restart checkpoint");
        boolean invalid=false;try{new ContentLanguageSourcePolicy.Cursor("-1:7:8");}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"negative offset rejected");
        invalid=false;try{new ContentLanguageSourcePolicy.Cursor("100:7:8:extra");}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"ambiguous checkpoint rejected");
        for(String scope:Arrays.asList("library","downloads","cloud","cache","selected:songs:123","selected:albums:456","selected:artists:789","selected:playlists:pl.u-ABC","selected:library-playlists:p.ABC","selected:library-albums:l.Album"))
            check(ContentLanguageSourcePolicy.validScope(scope),"explicit resource scope "+scope);
        for(String scope:Arrays.asList("","all","selected:songs:0","selected:songs:123/lyrics","selected:playlists:123","selected:library-songs:../../me","selected:songs:1:2","selected:stations:123"))
            check(!ContentLanguageSourcePolicy.validScope(scope),"unsafe scope refused "+scope);
        ContentLanguageSourcePolicy.ScanCursor nativeResume=new ContentLanguageSourcePolicy.ScanCursor("100:7:8");
        check(nativeResume.phase==0 && nativeResume.inner.equals("100:7:8"),"legacy native cursor resumes");
        ContentLanguageSourcePolicy.ScanCursor nativePhase=new ContentLanguageSourcePolicy.ScanCursor(ContentLanguageSourcePolicy.ScanCursor.nextNative(2,"cloud-page",7,8));
        check(nativePhase.phase==2 && nativePhase.nativeKnown && nativePhase.nativeCloud==7 && nativePhase.nativeDownloads==8 && nativePhase.inner.equals("cloud-page"),"native revisions persist across phase and cold restart");
        String phase=ContentLanguageSourcePolicy.ScanCursor.next(2,"page-checkpoint");
        check(new ContentLanguageSourcePolicy.ScanCursor(phase).inner.equals("page-checkpoint"),"versioned phase survives process restart");
        check(!ContentLanguageSourcePolicy.requiresNetworkScan("library",""),"native inventory available offline");
        check(ContentLanguageSourcePolicy.requiresNetworkScan("library",phase),"cloud phase observes network policy");
        check(!ContentLanguageSourcePolicy.requiresNetworkScan("cache",""),"existing cache scan does not need HTTP");
        check(ContentLanguageSourcePolicy.requiresNetworkScan("selected:albums:123",""),"selected catalog inventory requires HTTP");
        String library="https://amp-api.music.apple.com/v1/me/library/songs?limit=100&include=catalog";
        check(library.equals(ContentLanguageSourcePolicy.rawReadUrl(library)),"authorized library read accepted");
        for(String single:Arrays.asList("/v1/me/library/songs/i.one","/v1/me/library/albums/l.one",
            "/v1/me/library/artists/r.one","/v1/me/library/playlists/p.one","/v1/catalog/us/songs/1",
            "/v1/catalog/us/albums/1","/v1/catalog/us/artists/1","/v1/catalog/us/playlists/pl.one")) {
            check(ContentLanguageSourcePolicy.rawReadUrl(single).endsWith(single),"single exact resource accepted without pagination");
            for(String parameter:Arrays.asList("limit=1","offset=1")) {
                invalid=false;try{ContentLanguageSourcePolicy.rawReadUrl(single+"?"+parameter);}catch(IllegalArgumentException expected){invalid=true;}
                check(invalid,"single resource refuses collection pagination parameter "+parameter);
            }
        }
        for(String relationship:Arrays.asList("/v1/me/library/albums/l.one/tracks?limit=100&offset=100",
            "/v1/me/library/artists/r.one/catalog?limit=1","/v1/catalog/us/albums/1/tracks?limit=100&offset=100")) {
            check(ContentLanguageSourcePolicy.rawReadUrl(relationship).endsWith(relationship),"relationship pagination stays bounded and available");
        }
        check(ContentLanguageSourcePolicy.rawReadUrl("/v1/me/library/albums/l.one?include=catalog").endsWith("?include=catalog"),
            "single library resource retains explicit official catalog relationship");
        check(ContentLanguageSourcePolicy.rawReadUrl("/v1/catalog/us/artists/1?l=zh-Hans&extend=artistBio").endsWith("extend=artistBio"),"biography extension restricted to exact artist resources");
        for(String ids:Arrays.asList("1","1,2,3,4,5,6,7,8")){
            String batch="/v1/catalog/us/artists?ids="+ids+"&l=zh-Hans";
            check(ContentLanguageSourcePolicy.rawReadUrl(batch).endsWith(batch),"related artist batch accepts only bounded exact numeric identities");
        }
        for(String query:Arrays.asList("ids=1,2,3,4,5,6,7,8,9&l=zh-Hans","ids=1,1&l=zh-Hans","ids=1,0&l=zh-Hans",
                "ids=1,i.local&l=zh-Hans","ids=1,2,&l=zh-Hans","ids=1%2f2&l=zh-Hans","ids=1&l=zh_Hans","ids=1","l=zh-Hans",
                "ids=1&l=zh-Hans&include=artists,albums","ids=1&l=zh-Hans&extend=artistBio","ids=1&l=zh-Hans&limit=8",
                "ids=1&l=zh-Hans&offset=1","ids=1&l=zh-Hans&token=unsafe","ids=1&l=zh-Hans&%69ds=2")){
            invalid=false;try{ContentLanguageSourcePolicy.rawReadUrl("/v1/catalog/us/artists?"+query);}catch(IllegalArgumentException expected){invalid=true;}
            check(invalid,"artist batching cannot widen identity, pagination, capability, or authorization query scope");
        }

        for(String path:Arrays.asList("/v1/catalog/us/songs/1?extend=artistBio","/v1/catalog/us/albums/1?extend=artistBio",
            "/v1/me/library/artists/i.one?extend=artistBio","/v1/catalog/us/artists/1?extend=artistBio,other",
            "/v1/catalog/us/artists/1?extend=artistBio&%65xtend=artistBio","/v1/me/storefront?extend=artistBio",
            "/v1/catalog/us/artists/1/tracks?extend=artistBio")){
            invalid=false;try{ContentLanguageSourcePolicy.rawReadUrl(path);}catch(IllegalArgumentException expected){invalid=true;}
            check(invalid,"biography extension cannot escape its approved resource");
        }
        check(ContentLanguageSourcePolicy.rawReadUrl("/v1/catalog/jp/songs/123/syllable-lyrics?l%5Blyrics%5D=zh-Hans&l%5Bscript%5D=ja-Jpan&extend=ttmlLocalizations").contains("syllable-lyrics"),"independent lyric query allowlist");
        for(String path:Arrays.asList("http://amp-api.music.apple.com/v1/me/library/songs","https://amp-api.music.apple.com.evil.test/v1/me/library/songs","https://amp-api.music.apple.com:443/v1/me/library/songs","https://u@amp-api.music.apple.com/v1/me/library/songs","/v1/me/library/songs#fragment","/v1/me/library/songs?limit=1000","/v1/me/library/songs?l=ja","/v1/me/library/songs?include=catalog&%69nclude=artists","/v1/me/library/songs?offset=%252F","/v1/me/library/songs/i.x/play","/v1/catalog/us/songs/123/playback","/v1/me/storefront","/v1/catalog/us/songs/%31","/v1/me/library/../songs","/v1/catalog/us/songs/123?token=x")) {
            invalid=false;try{ContentLanguageSourcePolicy.rawReadUrl(path);}catch(IllegalArgumentException expected){invalid=true;}
            check(invalid,"read escape refused "+path);
        }
        String next=ContentLanguageSourcePolicy.nextPage(library,"/v1/me/library/songs?offset=100",100);
        check(next.contains("include=catalog") && next.contains("offset=100") && next.contains("limit=100"),"server pagination preserves relationship and bound");
        for(String escaped:Arrays.asList("/v1/me/library/albums?offset=100","/v1/me/library/songs?offset=0","/v1/me/library/songs?offset=100&include=tracks","https://evil.test/v1/me/library/songs?offset=100")) {
            invalid=false;try{ContentLanguageSourcePolicy.nextPage(library,escaped,100);}catch(IllegalArgumentException expected){invalid=true;}
            check(invalid,"pagination path injection refused");
        }
        ContentLanguageSourcePolicy.RemoteCursor remote=new ContentLanguageSourcePolicy.RemoteCursor("",library);
        String second=remote.advance("/v1/me/library/songs?offset=100",100,201,100);
        ContentLanguageSourcePolicy.RemoteCursor restored=new ContentLanguageSourcePolicy.RemoteCursor(second,library);
        check(restored.received==100 && restored.page==1 && restored.total==201 && restored.token.equals(remote.token),"remote cursor persists counts and scan identity");
        String third=restored.advance("/v1/me/library/songs?offset=200",100,201,100);
        check(new ContentLanguageSourcePolicy.RemoteCursor(third,library).advance("",1,201,100).isEmpty(),"final short page counted");
        invalid=false;try{restored.advance("",1,201,100);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"incomplete remote result is not completion");
        invalid=false;try{restored.advance("/v1/me/library/songs?offset=200",100,202,100);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"changed remote total rejects snapshot");
        invalid=false;try{restored.advance("/v1/me/library/songs?offset=200",0,201,100);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"empty intermediate page cannot loop");
        String opaqueFirst=library+"&offset=tokenA";
        ContentLanguageSourcePolicy.RemoteCursor opaque=new ContentLanguageSourcePolicy.RemoteCursor("",opaqueFirst);
        ContentLanguageSourcePolicy.RemoteCursor opaqueB=new ContentLanguageSourcePolicy.RemoteCursor(opaque.advance("/v1/me/library/songs?offset=tokenB",100,-1,100),opaqueFirst);
        invalid=false;try{opaqueB.advance("/v1/me/library/songs?offset=tokenA",100,-1,100);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"opaque A B A loop detected across saved checkpoints");
        check(ContentLanguageSourcePolicy.readStorefrontCandidates("zh-Hans","us").equals(Arrays.asList("us","cn","sg")),"Chinese read candidates keep source storefront first");
        check(ContentLanguageSourcePolicy.readStorefrontCandidates("ja-JP","us").equals(Arrays.asList("us","jp")),"language-region read candidate is separate from actual capabilities");
        check(ContentLanguageSourcePolicy.readStorefrontCandidates("ja-JP","jp").equals(Collections.singletonList("jp")),"read candidates deduplicate account region");
        check(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("en-US")).isEmpty(),"candidate preference never fabricates supported capability");
        String[] completedScopes={"downloads","cloud","library","selected:library-songs:i.one","selected:library-albums:l.one","selected:library-playlists:p.one"};
        int[] completedPhases={3,5,7,1,2,2};
        for(int i=0;i<completedScopes.length;i++) {
            String completed=ContentLanguageSourcePolicy.ScanCursor.nextNative(completedPhases[i],"",7,8);
            check(ContentLanguageSourcePolicy.completedNativeCursor(completedScopes[i],completed).nativeDownloads==8,"complete native revision retained for "+completedScopes[i]);
            invalid=false;try{ContentLanguageSourcePolicy.completedNativeCursor(completedScopes[i],"");}catch(IllegalArgumentException expected){invalid=true;}
            check(invalid,"missing complete native evidence rejected for "+completedScopes[i]);
        }
        invalid=false;try{ContentLanguageSourcePolicy.completedNativeCursor("library",ContentLanguageSourcePolicy.ScanCursor.nextNative(7,"unfinished-page",7,8));}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"unfinished native cursor cannot authorize completion");
        check(ContentLanguageSourcePolicy.completedNativeCursor("cache","")==null&&ContentLanguageSourcePolicy.completedNativeCursor("selected:songs:123","")==null,"non-native snapshots do not fabricate native revision requirements");
        int[] oldTerminals={1,3,5};String[] expanded={"downloads","cloud","library"};
        for(int i=0;i<expanded.length;i++){
            invalid=false;try{ContentLanguageSourcePolicy.completedNativeCursor(expanded[i],ContentLanguageSourcePolicy.ScanCursor.nextNative(oldTerminals[i],"",7,8));}catch(IllegalArgumentException expected){invalid=true;}
            check(invalid,"old complete cursor cannot certify new collection sources "+expanded[i]);
        }
        check(ContentLanguageSourcePolicy.requiresNetworkScan("downloads",ContentLanguageSourcePolicy.ScanCursor.nextNative(1,"",7,8)),"download collection cloud mapping follows network policy");
        String nativeNext=ContentLanguageSourcePolicy.Cursor.next(50,7,8),snapshot=UUID.randomUUID().toString()+":1";
        String encoded=ContentLanguageSourcePolicy.CollectionCursor.snapshot(nativeNext,snapshot,false);
        ContentLanguageSourcePolicy.CollectionCursor recoveredCollection=new ContentLanguageSourcePolicy.CollectionCursor(encoded);
        check(recoveredCollection.nativeCursor.equals(nativeNext)&&recoveredCollection.snapshotCursor.equals(snapshot)&&!recoveredCollection.lastNativePage,"collection alias tail retains next native page");
        check(new ContentLanguageSourcePolicy.CollectionCursor(ContentLanguageSourcePolicy.CollectionCursor.snapshot("",snapshot,true)).lastNativePage,"final native page can retain a pending cloud alias");
        check(new ContentLanguageSourcePolicy.CollectionCursor(ContentLanguageSourcePolicy.CollectionCursor.nativePage(nativeNext)).snapshotCursor.isEmpty(),"native continuation does not fabricate snapshot evidence");
        invalid=false;try{ContentLanguageSourcePolicy.CollectionCursor.snapshot("",snapshot,false);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"unfinished native collection cannot have no continuation");
        invalid=false;try{new ContentLanguageSourcePolicy.CollectionCursor("c1:1::"+Base64.getUrlEncoder().encodeToString("../foreign:0".getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"collection snapshot cursor cannot escape private namespace");
        System.out.println("ContentLanguageSourcePolicyTests: "+checks+" offline checks passed; no host validation");
    }
}
