package cn.cxits.amenhancer;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;
import static cn.cxits.amenhancer.ContentLanguageFieldResolver.*;

/** Production resolver/cache with fabricated official documents; no network or host UI. */
public final class ContentLanguageAlbumEditorialTests {
    private static int checks;
    private static final String ACCOUNT=ContentLanguageCache.digest("editorial-account"),RAW="<p>Original album &amp; notes</p>",TARGET="<p>官方专辑 &amp; 介绍</p>";
    private interface Attempt{void run()throws Exception;}
    private static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    private static void equal(Object expected,Object actual,String why){check(Objects.equals(expected,actual),why+" expected="+expected+" actual="+actual);}
    private static void reject(Attempt attempt,String why)throws Exception{boolean rejected=false;try{attempt.run();}catch(IllegalArgumentException expected){rejected=true;}check(rejected,why);}
    private static Set<String> proofs(){return new LinkedHashSet<>(Arrays.asList(ContentLanguageCache.digest(RAW),ContentLanguageCache.digest(TARGET)));}
    private static Resource album(String id,String notes){return new Resource("albums",id,"Album","Artist","","",Relation.MISSING,Relation.MISSING,notes);}
    private static Extra extra(boolean failed){return new Extra(Extra.VERSION,failed,"",Collections.emptySet(),"PRESERVED_OFFICIAL_CREDIT","NOT_APPLICABLE","NOT_APPLICABLE",
        failed?"":TARGET,failed?Collections.emptySet():proofs(),failed?"FAILED":"OFFICIAL_RESPONSE");}
    private static Result result(Item item,String title,Extra fields){return new Result(Outcome.SUPPORTED_RESPONSE,item.catalogId,"us","zh-Hans","",title,"Official Artist","","synthetic-editorial",item.resourceType,"us",fields);}
    private static Item item(String source,String title){return new Item(source,"97003","us",true,false,title,"Artist","","albums");}
    private static void resolver()throws Exception{
        List<String> audited=new ArrayList<>();int[] requests={0};
        Related noRelated=(type,id,target)->{requests[0]++;throw new AssertionError("unproven relationship must not fetch");};
        Failure noFailure=(field,failure)->{throw failure;};Current current=()->{};
        Selection selected=resolve(album("97003",RAW),album("97003",TARGET),noRelated,noFailure,current,(field,state,changed)->audited.add(field+":"+state+":"+changed));
        equal(TARGET,selected.editorial,"exact official HTML is retained without generating or stripping text");
        equal("OFFICIAL_RESPONSE",selected.editorialState,"official response remains separate from proven language");
        equal(proofs(),selected.editorialBaselines,"source and target document digests bind independent text baseline");
        equal("Artist",selected.artist,"unavailable artist relation leaves its official credit independent");
        equal(0,requests[0],"editorial uses its verified owner document without unrelated network reads");
        check(audited.contains("editorial:OFFICIAL_RESPONSE:true"),"editorial outcome has its own bounded field audit");
        Selection absent=resolve(album("97003",RAW),album("97003",""),noRelated,noFailure,current,(f,s,c)->{});
        equal("",absent.editorial,"missing official target text remains empty");equal("TARGET_NOT_PRESENT",absent.editorialState,"official absence is explicit");check(absent.editorialBaselines.isEmpty()&&!absent.retryable,"official absence is not invented or endlessly retried");
        Selection same=resolve(album("97003",RAW),album("97003",RAW),noRelated,noFailure,current,(f,s,c)->{});
        equal("SAME_OFFICIAL_TEXT",same.editorialState,"same returned English text is not claimed localized");equal(1,same.editorialBaselines.size(),"equal document proofs deduplicate");
        Selection noSource=resolve(album("97003",""),album("97003",TARGET),noRelated,noFailure,current,(f,s,c)->{});
        check(noSource.editorialBaselines.contains(ContentLanguageCache.digest("")),"official source absence is an explicit digest");
        reject(()->resolve(album("97003",RAW),album("97004",TARGET),noRelated,noFailure,current,(f,s,c)->{}),"another edition cannot donate editorial");
        reject(()->new Resource("songs","97003","Song","Artist","Album","",Relation.MISSING,Relation.MISSING,TARGET),"song cannot masquerade as album editorial owner");
        String tooLong=String.join("",Collections.nCopies(16385,"x"));reject(()->album("97003",tooLong),"oversized official editorial bounded before caching");
        reject(()->album("97003","bad\0text"),"invalid document NUL rejected");
        Resource compatible=new Resource("albums","97003","Album","Artist","","",Relation.MISSING,Relation.MISSING);
        equal("",compatible.editorial,"old Resource callers remain source compatible");check(album("97003",TARGET).bytes()>compatible.bytes(),"memory budget includes editorial payload");
        boolean[] alive={true};boolean cancelled=false;
        try{resolve(album("97003",RAW),album("97003",TARGET),noRelated,noFailure,()->{if(!alive[0])throw new SecurityException("cancelled");},(f,s,c)->alive[0]=false);}catch(SecurityException expected){cancelled=true;}
        check(cancelled,"generation cancellation cannot be swallowed as a successful field");
        Relation relation=new Relation(true,Collections.singletonList(new Link("artists","97004","")));
        Resource source=new Resource("albums","97003","Album","Artist","","",relation,Relation.MISSING,RAW),target=new Resource("albums","97003","Album","Artist","","",relation,Relation.MISSING,TARGET);
        List<String> failures=new ArrayList<>();Selection partial=resolve(source,target,(t,id,selectedLanguage)->{throw new java.io.IOException("synthetic individual failure");},(field,failure)->failures.add(field),current,(f,s,c)->{});
        check(partial.retryable&&partial.artistState.equals("FAILED")&&failures.equals(Collections.singletonList("artist")),"independent artist failure remains retryable and explicit");
        equal(TARGET,partial.editorial,"independent artist failure does not discard verified editorial");
    }
    private static void persistence()throws Exception{
        Extra current=extra(false);Properties properties=new Properties();current.write(properties);Extra read=Extra.read(properties,"albums");
        equal(Extra.VERSION,read.version,"current supplemental schema is explicit");equal(TARGET,read.projectEditorial(RAW),"roundtrip projects exact original document");
        equal(TARGET,read.projectEditorial(TARGET),"already selected official document remains stable");equal("<p>Manual</p>",read.projectEditorial("<p>Manual</p>"),"same owner name cannot bypass independent HTML proof");
        equal(null,read.projectEditorial(null),"unproven missing source text remains missing");
        reject(()->Extra.read(properties,"artists"),"artist record cannot carry album document");reject(()->Extra.read(properties,"songs"),"song record cannot carry album document");
        equal(TARGET,Extra.read(properties,"playlists").projectEditorial(RAW),"current cache accepts a verified playlist description");
        Properties v2=new Properties();v2.putAll(properties);v2.setProperty("fields.version","2");
        equal(TARGET,Extra.read(v2,"albums").projectEditorial(RAW),"older album descriptions remain available");
        reject(()->Extra.read(v2,"playlists"),"older schemas did not carry playlist descriptions");
        reject(()->new Extra(2,false,"",Collections.emptySet(),"NOT_APPLICABLE","NOT_APPLICABLE","NOT_APPLICABLE",TARGET,Collections.emptySet(),"OFFICIAL_RESPONSE"),"unproven nonempty editorial rejected");
        reject(()->new Extra(1,false,"",Collections.emptySet(),"NOT_APPLICABLE","NOT_APPLICABLE","NOT_APPLICABLE",TARGET,proofs(),"OFFICIAL_RESPONSE"),"v1 cannot be silently relabeled with new document fields");
        Properties corrupt=new Properties();corrupt.putAll(properties);corrupt.remove("fields.editorialProof.0");reject(()->Extra.read(corrupt,"albums"),"partial persisted proof rejected");
        Properties missingState=new Properties();missingState.putAll(properties);missingState.remove("fields.editorialState");reject(()->Extra.read(missingState,"albums"),"partial v2 schema rejected");
        Extra old=new Extra(1,false,"<p>Old biography</p>",Collections.singleton(ContentLanguageCache.digest("Old biography")),"NOT_APPLICABLE","NOT_APPLICABLE","OFFICIAL_RESPONSE");
        Properties legacy=new Properties();old.write(legacy);check(!legacy.containsKey("fields.editorial"),"v1 storage layout remains unchanged");Extra oldRead=Extra.read(legacy,"artists");
        equal(1,oldRead.version,"legacy schema remains honest until online refetch");equal("<p>Old biography</p>",oldRead.projectBiography("Old biography"),"legacy biography remains usable offline");equal("NOT_REQUESTED",oldRead.editorialState,"v1 clearly lacks new editorial material");
        legacy.setProperty("fields.editorial",TARGET);reject(()->Extra.read(legacy,"artists"),"mixed old/new schema cannot bypass migration");
        File root=Files.createTempDirectory("am-editorial-store-").toFile();Item original=item("library:9703","Album");
        try(Store store=new Store(root,DEFAULT_LIMIT)){
            Job job=store.begin(ACCOUNT,"zh-Hans",1,"library",false);store.activate(job,original,result(original,"Official Album",current),t->true);
            Item alias=item("cloud:i.album","Album");store.activate(job,alias,result(alias,"Official Album",current),t->true);
            equal("",store.load(ACCOUNT,"zh-Hans").get("albums:97003").actualLanguage,"unknown document fallback language is not falsely asserted verified");
        }
        try(Store cold=new Store(root,DEFAULT_LIMIT)){
            Entry entry=cold.load(ACCOUNT,"zh-Hans").get("albums:97003");equal(TARGET,entry.extra.projectEditorial(RAW),"cold disk reload supports offline HTML projection");
            check(entry.allowsSource("library:9703")&&entry.allowsSource("cloud:i.album")&&!entry.allowsSource("library:unverified"),"cold source aliases retain exact authorization");
            check(cold.load(ACCOUNT,"ja-JP").isEmpty()&&cold.load(ContentLanguageCache.digest("other-account"),"zh-Hans").isEmpty(),"editorial language/account namespaces remain independent");
            Job refresh=cold.begin(ACCOUNT,"zh-Hans",2,"library",true);cold.activate(refresh,original,result(original,"Updated Official Album",extra(true)),t->true);
            Entry retained=cold.load(ACCOUNT,"zh-Hans").get("albums:97003");equal("Updated Official Album",retained.title,"name can improve when editorial refresh fails");
            equal(TARGET,retained.extra.projectEditorial(RAW),"individual editorial failure retains prior proven document");check(retained.extra.retryable&&retained.extra.editorialState.equals("FAILED_RETAINED"),"retained editorial records explicit retryable failure");
            Item changed=item("library:9703","Different baseline");cold.activate(refresh,changed,result(changed,"Verified new name",extra(true)),t->true);
            equal("",cold.load(ACCOUNT,"zh-Hans").get("albums:97003").extra.editorial,"changed whole original group cannot inherit old editorial proof");
        }
        reject(()->new Result(Outcome.VERIFIED,"97003","us","zh-Hans","zh-Hans","Song","Artist","Album","synthetic","songs","us",current),"result resource type rejects album document on song");
    }
    public static void main(String[] args)throws Exception{resolver();persistence();System.out.println("Album editorial resolver/cache: "+checks+" assertions; synthetic only");}
}
