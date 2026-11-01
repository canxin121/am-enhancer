package cn.cxits.amenhancer;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Uses the production disk store/runner, synthetic catalog responses, and no Android runtime. */
public final class ContentLanguageCacheTests {
    private static int checks;
    private static final String A = digest("test account A"), B = digest("test account B");
    private static void ok(boolean v, String why) { checks++; if (!v) throw new AssertionError(why); }
    private static final class Fixture implements Source {
        String account = A; final List<Item> inventory = new ArrayList<>(); int scans, fetches;
        Outcome outcome = Outcome.VERIFIED; Runnable afterFetch;
        public String accountNamespace() { return account; }
        public Page scan(String scope, String cursor, int limit) {
            scans++; int start = cursor.isEmpty() ? 0 : Integer.parseInt(cursor), end = Math.min(start + limit, inventory.size());
            return new Page(inventory.subList(start, end), end == inventory.size() ? "" : Integer.toString(end), end == inventory.size());
        }
        public Result fetch(Item i, String language, boolean force) {
            fetches++;
            if (afterFetch != null) afterFetch.run();
            if (outcome != Outcome.VERIFIED && outcome != Outcome.SUPPORTED_RESPONSE) return Result.unavailable(i, language, outcome);
            return result(i, language, outcome, "title-" + language);
        }
    }
    private static Result result(Item i, String language, Outcome o, String title) {
        return new Result(o, i.catalogId, i.storefront.isEmpty() ? "us" : i.storefront, language, o == Outcome.VERIFIED ? language : "",
            title, "artist-" + language, "album-" + language, "synthetic-test-response");
    }
    private static Item item(int n) { return new Item("local:" + n, Integer.toString(n + 1), "us", n % 2 == 0, false, "original-title-" + n, "original-artist", "original-album"); }
    private static File temp() throws IOException { return Files.createTempDirectory("am-language-test-").toFile(); }
    private static Runner runner(Store s, Fixture f, Guard g, List<Entry> shown) { return new Runner(s, f, g, shown::add); }
    private static void mustReject(Throwing r, String why) throws Exception {
        boolean failed = false; try { r.run(); } catch (IOException | IllegalArgumentException expected) { failed = true; } ok(failed, why);
    }
    private interface Throwing { void run() throws Exception; }
    private static final String PROOF_PROFILE="native-source-v1:u8.E",PROOF_ONE="assoc:albums:i.fixtureA",PROOF_TWO="assoc:artists:i.fixtureB";
    private static Map<String,String> proofValue(String title){
        Map<String,String> fields=new HashMap<>();fields.put("schema","1");fields.put("cloudRev","7");fields.put("downloadRev","9");fields.put("title",title);return fields;
    }
    private static File proofFile(File root,String account,String profile,String key){
        int bucket=(key.hashCode()&Integer.MAX_VALUE)%32;
        return new File(new File(new File(root,"proofs"),account),digest(profile)+"-"+Integer.toHexString(256+bucket).substring(1)+".proof");
    }
    private static boolean proofStage(File root){
        File[] files=new File(new File(root,"proofs"),A).listFiles((dir,name)->name.endsWith(".stage"));return files!=null&&files.length!=0;
    }
    private static Process proofChild(String mode,File root)throws IOException {
        return new ProcessBuilder(System.getProperty("java.home")+File.separator+"bin"+File.separator+"java","-cp",
            System.getProperty("java.class.path"),ContentLanguageCacheTests.class.getName(),mode,root.getAbsolutePath()).redirectErrorStream(true).start();
    }
    private static void proofChild(String[] args)throws Exception {
        File root=new File(args[1]);
        try(Store store=new Store(root,DEFAULT_LIMIT)){
            if(args[0].equals("proof-read")){
                ok("已验证的专辑".equals(store.readProofArchive(A,PROOF_PROFILE).get(PROOF_ONE).get("title")),"fresh JVM restores committed scalar candidate");
                System.out.println("PROOF_COLD_OK");return;
            }
            store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,proofValue("uncommitted")),Collections.emptySet(),()->{
                // Terminate after the real Store staged/fsynced its new bucket,
                // before its final authority guard allows atomic publication.
                if(proofStage(root))Runtime.getRuntime().halt(23);return true;
            });
            throw new AssertionError("crash fixture did not reach the staged boundary");
        }
    }
    private static void proofArchives()throws Exception {
        File dir=temp();Map<String,String> first=proofValue("已验证的专辑");Map<String,Map<String,String>> values=new HashMap<>();
        values.put(PROOF_ONE,first);values.put(PROOF_TWO,proofValue("已验证的艺人"));long committedBytes;
        Item name=item(905);Job nameJob=new Job(new Ticket(A,"ja-JP",1,"fixture"),"library",false);
        try(Store store=new Store(dir,DEFAULT_LIMIT)){
            store.activate(nameJob,name,result(name,"ja-JP",Outcome.VERIFIED,"名称保持"),t->true);
            long before=store.bytes();ok(store.updateProofArchive(A,PROOF_PROFILE,values,Collections.emptySet(),()->true),"verified scalar candidates commit as a bounded batch");
            committedBytes=proofFile(dir,A,PROOF_PROFILE,PROOF_ONE).length()+proofFile(dir,A,PROOF_PROFILE,PROOF_TWO).length();
            ok(store.bytes()==before+committedBytes,"proof buckets are charged to the same Store quota");
            first.put("title","caller mutation");ok("已验证的专辑".equals(store.readProofArchive(A,PROOF_PROFILE).get(PROOF_ONE).get("title")),"stored candidates defensively own caller maps");
            boolean immutable=false;try{store.readProofArchive(A,PROOF_PROFILE).get(PROOF_ONE).put("title","changed");}catch(UnsupportedOperationException expected){immutable=true;}
            ok(immutable,"restored candidate records are immutable");
            ok(store.readProofArchive(B,PROOF_PROFILE).isEmpty()&&store.readProofArchive(A,"other-profile").isEmpty(),"candidate archive has exact account/profile scope");
        }
        Process cold=proofChild("proof-read",dir);ok(cold.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)&&cold.exitValue()==0,"a genuinely new JVM restores committed proof candidates");
        Process crash=proofChild("proof-crash",dir);ok(crash.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)&&crash.exitValue()==23,"process dies at the real staged proof boundary");
        ok(proofStage(dir),"abrupt process exit leaves its unpublished staging file");
        try(Store store=new Store(dir,DEFAULT_LIMIT)){
            ok(!proofStage(dir)&&"已验证的专辑".equals(store.readProofArchive(A,PROOF_PROFILE).get(PROOF_ONE).get("title")),"restart discards only interrupted staging and restores last committed record");
            ok(store.load(A,"ja-JP").get(name.identityKey()).title.equals("名称保持"),"proof crash never changes the existing display-name format or contents");
        }
        File corrupt=proofFile(dir,A,PROOF_PROFILE,PROOF_ONE);byte[] data=Files.readAllBytes(corrupt.toPath());data[data.length-1]^=1;Files.write(corrupt.toPath(),data);
        try(Store store=new Store(dir,DEFAULT_LIMIT)){
            Map<String,Map<String,String>> restored=store.readProofArchive(A,PROOF_PROFILE);
            ok(!restored.containsKey(PROOF_ONE)&&restored.containsKey(PROOF_TWO),"damaged bucket is rejected without dropping another intact bucket");
            ok(store.maintenanceWarning().equals("PROOF_ARCHIVE_REJECTED"),"rejected candidate archive is observable without leaking scalar values");
            ok(store.load(A,"ja-JP").containsKey(name.identityKey()),"damaged candidate material cannot clear committed display names");
        }
        File wrong=proofFile(dir,B,PROOF_PROFILE,PROOF_TWO);wrong.getParentFile().mkdirs();Files.copy(proofFile(dir,A,PROOF_PROFILE,PROOF_TWO).toPath(),wrong.toPath());
        File wrongProfile=proofFile(dir,A,"other-profile",PROOF_TWO);Files.copy(proofFile(dir,A,PROOF_PROFILE,PROOF_TWO).toPath(),wrongProfile.toPath());
        try(Store store=new Store(dir,DEFAULT_LIMIT)){
            ok(store.readProofArchive(B,PROOF_PROFILE).isEmpty(),"copying a valid bucket to another account cannot grant candidate scope");
            ok(store.readProofArchive(A,"other-profile").isEmpty(),"copying a valid bucket to another audited profile cannot grant candidate scope");
            ok(store.updateProofArchive(A,PROOF_PROFILE,Collections.emptyMap(),Collections.singleton(PROOF_TWO),()->true),"obsolete candidate can be durably removed independently");
        }
        try(Store store=new Store(dir,DEFAULT_LIMIT)){ok(!store.readProofArchive(A,PROOF_PROFILE).containsKey(PROOF_TWO),"candidate removal survives a cold Store restore");}
        proofReservation();
        proofClose();
    }
    private static void proofReservation()throws Exception {
        File probe=temp();Map<String,String> old=proofValue("old"),fresh=proofValue(String.join("",Collections.nCopies(3000,"x")));
        Item name=item(906);Job job=new Job(new Ticket(A,"ja-JP",1,"quota"),"library",false);long oldSize,newSize,nameSize;
        try(Store store=new Store(probe,DEFAULT_LIMIT)){
            store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,old),Collections.emptySet(),()->true);oldSize=store.bytes();
            store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,fresh),Collections.emptySet(),()->true);newSize=store.bytes();
            long before=store.bytes();store.activate(job,name,result(name,"ja-JP",Outcome.VERIFIED,"quota-name"),t->true);nameSize=store.bytes()-before;
        }
        File dir=temp();try(Store store=new Store(dir,DEFAULT_LIMIT)){store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,old),Collections.emptySet(),()->true);}
        try(Store store=new Store(dir,oldSize+newSize+nameSize-1)){
            java.util.concurrent.atomic.AtomicBoolean blocked=new java.util.concurrent.atomic.AtomicBoolean();
            boolean committed=store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,fresh),Collections.emptySet(),()->{
                if(proofStage(dir)){
                    try{store.activate(job,name,result(name,"ja-JP",Outcome.VERIFIED,"quota-name"),t->true);}
                    catch(SpaceException expected){blocked.set(true);}
                    catch(IOException failure){throw new UncheckedIOException(failure);}
                    return false;
                }return true;
            });
            ok(!committed&&blocked.get(),"a normal name write cannot spend the quota reserved by an in-flight proof bucket");
            ok(!proofStage(dir)&&store.bytes()==oldSize&&store.readProofArchive(A,PROOF_PROFILE).get(PROOF_ONE).get("title").equals("old"),"cancelled proof stage leaves committed bytes and candidate unchanged");
            ok(store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,fresh),Collections.emptySet(),()->true),"cancellation returns reservation so the same real update can succeed");
            boolean failed=false;
            try{store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,old),Collections.emptySet(),()->{
                if(proofStage(dir))throw new IllegalStateException("fixture guard failure");return true;
            });}catch(IllegalStateException expected){failed=true;}
            ok(failed&&!proofStage(dir)&&store.bytes()==newSize,"exception after fsync also cleans its stage and returns reserved quota");
            ok(store.activate(job,name,result(name,"ja-JP",Outcome.VERIFIED,"quota-name"),t->true)!=null,"normal durable names can use returned reservation after a proof exception");
            Map<String,String> over=new HashMap<>();for(int i=0;i<65;i++)over.put("f"+i,"x");
            mustReject(()->store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,over),Collections.emptySet(),()->true),"oversized candidate field map is rejected before persistence");
            mustReject(()->store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,proofValue(String.join("",Collections.nCopies(6000,"字")))) ,Collections.emptySet(),()->true),"candidate scalar limit counts UTF-8 bytes rather than Java character count");
        }
    }
    private static void proofClose()throws Exception {
        File dir=temp();Store store=new Store(dir,DEFAULT_LIMIT);
        store.updateProofArchive(A,PROOF_PROFILE,Collections.singletonMap(PROOF_ONE,proofValue("before close")),Collections.emptySet(),()->true);
        java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> failure=new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean committed=new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread writer=new Thread(()->{try{committed.set(store.updateProofArchive(A,PROOF_PROFILE,
            Collections.singletonMap(PROOF_ONE,proofValue("late closed writer")),Collections.emptySet(),()->{
                entered.countDown();try{release.await(5,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException stopped){Thread.currentThread().interrupt();}return true;
            }));}catch(Throwable problem){failure.set(problem);}});
        writer.start();ok(entered.await(3,java.util.concurrent.TimeUnit.SECONDS),"in-flight proof owner reaches its memory-only permission boundary");
        try{store.close();}finally{release.countDown();}writer.join(3000);
        ok(!writer.isAlive()&&failure.get()==null&&!committed.get()&&!proofStage(dir),"closing an in-flight archive owner rejects its later publication without a leftover stage");
        mustReject(()->store.readProofArchive(A,PROOF_PROFILE),"closed Store cannot return a stale source candidate snapshot");
        try(Store next=new Store(dir,DEFAULT_LIMIT)){ok(next.readProofArchive(A,PROOF_PROFILE).get(PROOF_ONE).get("title").equals("before close"),"late closed owner cannot replace the last durable candidate");}
    }
    private static File snapshotFile(File root,String name) {
        return new File(new File(new File(new File(root,"active"),A),"ja-JP"),name);
    }
    private static void compactSnapshots() throws Exception {
        File dir=temp();Item first=item(800),conflict=item(801);
        Item jp=new Item(conflict.sourceId,conflict.catalogId,"jp",true,false,
            conflict.originalTitle,conflict.originalArtist,conflict.originalAlbum);
        try(Store store=new Store(dir,DEFAULT_LIMIT)) {
            Job job=store.begin(A,"ja-JP",1,"library",false);
            for(Item item:Arrays.asList(first,conflict,jp))
                store.activate(job,item,result(item,"ja-JP",Outcome.VERIFIED,"cached-title"),t->true);
            ok(store.load(A,"ja-JP").containsKey(first.identityKey())&&store.snapshotFallbacks()==1,
                "legacy properties restore without requiring a compact snapshot");
            ok(store.rebuildSnapshot(A,"ja-JP"),"complete compact snapshot built from authoritative records");
        }
        byte[] obsolete;
        try(Store store=new Store(dir,DEFAULT_LIMIT)) {
            Set<String> conflicts=new HashSet<>();Map<String,Map<String,Entry>> sources=new HashMap<>();
            Map<String,Entry> loaded=store.load(A,"ja-JP",conflicts,sources);
            ok(store.snapshotHits()==1&&loaded.size()==1&&loaded.get(first.identityKey()).allowsSource(first.sourceId),
                "new store restores full authorized entries from one compact file");
            ok(conflicts.contains(conflict.identityKey())&&sources.get("songs\n"+conflict.sourceId).size()==2,
                "compact restore closes storefront conflicts and retains both hidden source candidates");
            ok(store.load(B,"ja-JP").isEmpty()&&store.load(A,"zh-Hans").isEmpty(),"compact snapshot cannot cross namespace");
            File packed=snapshotFile(dir,"display-snapshot-v1.gz");
            byte[] damaged=Files.readAllBytes(packed.toPath());damaged[0]^=1;Files.write(packed.toPath(),damaged);
            long fallbacks=store.snapshotFallbacks();
            ok(store.load(A,"ja-JP").containsKey(first.identityKey())&&store.snapshotFallbacks()==fallbacks+1,
                "damaged compact file falls back to intact authoritative records");
            ok(store.rebuildSnapshot(A,"ja-JP"),"damaged acceleration can be rebuilt without clearing cache");
            obsolete=Files.readAllBytes(packed.toPath());
            Entry known=store.load(A,"ja-JP").get(first.identityKey());
            store.revokeSource(new Ticket(A,"ja-JP",1,"revoke"),first.sourceId,known,t->true);
        }
        // Simulate an obsolete directory entry surviving a crash. The fsynced
        // state inode must prevent it from restoring revoked source permission.
        Files.write(snapshotFile(dir,"display-snapshot-v1.gz").toPath(),obsolete);
        try(Store store=new Store(dir,DEFAULT_LIMIT)) {
            Entry restored=store.load(A,"ja-JP").get(first.identityKey());
            ok(!restored.allowsSource(first.sourceId)&&store.snapshotHits()==0,
                "obsolete snapshot cannot resurrect a durably withdrawn source");
        }
        File failed=temp();
        try(Store store=new Store(failed,DEFAULT_LIMIT)) {
            Job job=store.begin(A,"ja-JP",1,"library",false);
            Entry known=store.activate(job,first,result(first,"ja-JP",Outcome.VERIFIED,"retained"),t->true);
            ok(store.rebuildSnapshot(A,"ja-JP"),"withdrawal fixture has a valid snapshot");
            File state=snapshotFile(failed,"display-snapshot-v1.state");Files.delete(state.toPath());Files.createDirectory(state.toPath());
            List<Entry> withdrawn=new ArrayList<>();
            mustReject(()->store.revokeSource(job.ticket,first.sourceId,known,t->true,withdrawn::add),
                "snapshot invalidation failure remains a real persistence failure");
            ok(withdrawn.size()==1&&!withdrawn.get(0).allowsSource(first.sourceId),
                "invalidation I/O failure still withdraws in-memory permission");
        }
        File racing=temp();
        try(Store store=new Store(racing,DEFAULT_LIMIT)) {
            Job job=store.begin(A,"ja-JP",1,"library",false);
            Entry known=store.activate(job,first,result(first,"ja-JP",Outcome.VERIFIED,"retained"),t->true);
            java.util.concurrent.atomic.AtomicBoolean committed=new java.util.concurrent.atomic.AtomicBoolean(true);
            Thread builder=new Thread(()->committed.set(store.rebuildSnapshot(A,"ja-JP")));
            synchronized(store) {
                builder.start();long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
                while(builder.isAlive()&&builder.getState()!=Thread.State.BLOCKED&&System.nanoTime()<deadline)
                    java.util.concurrent.locks.LockSupport.parkNanos(1000000);
                ok(builder.getState()==Thread.State.BLOCKED,"rebuilder waits only for final publication");
                store.revokeSource(job.ticket,first.sourceId,known,t->true);
            }
            builder.join(3000);
            ok(!builder.isAlive()&&!committed.get(),"concurrent withdrawal rejects an obsolete compact publication");
            ok(!store.load(A,"ja-JP").get(first.identityKey()).allowsSource(first.sourceId),
                "authoritative revoked record survives a rejected rebuild");
            Job other=store.begin(B,"ja-JP",1,"library",false);
            store.activate(other,item(802),result(item(802),"ja-JP",Outcome.VERIFIED,"other"),t->true);
            long before=store.bytes();
            File stage=snapshotFile(racing,"display-snapshot-v1.gz.00000000000000000000000000000000.stage");
            Files.write(stage.toPath(),new byte[64*1024]);
            store.clearSelected(other.ticket,t->true);
            ok(store.bytes()<before,"concurrent derived staging bytes never inflate authoritative quota accounting");
        }
    }
    private static void supplementalFailures() throws Exception {
        try(Store store=new Store(temp(),DEFAULT_LIMIT)){
            Item first=item(700),second=item(701);boolean[] fail={true};int[] calls={0};
            Job seed=store.begin(A,"zh-Hans",1,"downloads",false);
            store.activate(seed,first,new Result(Outcome.VERIFIED,first.catalogId,"us","zh-Hans","zh-Hans",
                "previous-title","previous-official-artist","previous-album","synthetic-legacy"),t->true);
            Source source=new Source(){
                public String accountNamespace(){return A;}
                public Page scan(String scope,String cursor,int limit){return new Page(Arrays.asList(first,second),"",true);}
                public boolean needsRefresh(Entry entry){return entry.extra.version<Extra.VERSION||entry.extra.retryable;}
                public Result fetch(Item item,String language,boolean force){
                    calls[0]++;boolean failed=fail[0]&&item.catalogId.equals(first.catalogId);
                    Extra extra=new Extra(Extra.VERSION,failed,"",Collections.emptySet(),failed?"FAILED":"LINKED_OFFICIAL_RESPONSE","LINKED_OFFICIAL_RESPONSE","NOT_APPLICABLE");
                    return new Result(Outcome.VERIFIED,item.catalogId,"us",language,language,"current-title",
                        failed?"embedded-artist":"current-official-artist","current-official-album","synthetic-fields","songs","us",extra);
                }
            };
            Job job=store.begin(A,"zh-Hans",2,"downloads",false);
            new Runner(store,source,t->true,e->{}).run(job);
            ok(calls[0]==2&&job.processed==2,"supplemental field failure continues to later resources");
            ok(job.failed==1&&job.state.equals("FINISHED_WITH_GAPS")&&job.reason.equals("ITEM_FAILURES"),"partial field failure remains counted and retryable");
            Entry preserved=store.load(A,"zh-Hans").get(first.catalogId);
            ok(preserved.artist.equals("previous-official-artist")&&preserved.album.equals("current-official-album"),"legacy verified artist survives its failed refresh while independent album updates");
            ok(preserved.extra.artistState.equals("FAILED_RETAINED")&&preserved.extra.retryable,"retained field failure is durably explicit");
            fail[0]=false;store.resetFailures(job);new Runner(store,source,t->true,e->{}).run(job);
            ok(calls[0]==3&&job.failed==0,"retry selects only the resource with a failed supplemental field");
            ok(store.load(A,"zh-Hans").get(first.catalogId).artist.equals("current-official-artist"),"successful retry replaces retained field");
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=0){proofChild(args);return;}
        proofArchives();
        compactSnapshots();
        supplementalFailures();
        File dir = temp(); Fixture f = new Fixture(); for (int n = 0; n < 237; n++) f.inventory.add(item(n));
        // Two different library rows for one catalog resource: query once, preserve both source memberships.
        f.inventory.add(new Item("playlist-copy:1", "1", "us", true, false, item(0).originalTitle, item(0).originalArtist, item(0).originalAlbum));
        List<Entry> shown = new ArrayList<>(); Job saved;
        try (Store store = new Store(dir, DEFAULT_LIMIT)) {
            String salt = store.installationSalt(); ok(salt.equals(store.installationSalt()), "installation salt persistent");
            Job j = store.begin(A, "ja-JP", 7, "library", false);
            runner(store, f, t -> t.jobId.equals(j.ticket.jobId), shown).run(j);
            ok(f.scans == 3, "scans beyond server/local first page");
            ok(j.discovered == 238 && j.processed == 238 && j.scanComplete, "all source rows accounted for");
            ok(f.fetches == 237, "catalog lookup deduplicated without deleting membership");
            ok("FINISHED".equals(j.state) && j.verified == 238, "only evidence-backed synthetic results count verified");
            ok(store.load(A, "ja-JP").size() == 237, "actual disk records ready");
            ok(store.load(B, "ja-JP").isEmpty(), "account namespaces isolated");
            ok(store.load(A, "zh-Hans").isEmpty(), "language namespaces isolated");
            ok(store.load(A, "ja-JP").get("1").downloaded, "downloaded record retained");
            ok(store.load(A, "ja-JP").get("1").allowsSource("local:0")
                && store.load(A, "ja-JP").get("1").allowsSource("playlist-copy:1"), "trusted aliases merge for the same original field group");
            saved = store.current(); ok(saved.processed == 238, "job counts reconstructed from committed rows");
            mustReject(() -> new Store(dir, DEFAULT_LIMIT), "second writer rejected");
        }
        try (Store cold = new Store(dir, DEFAULT_LIMIT)) {
            Map<String,Entry> offline = cold.load(A, "ja-JP");
            ok(offline.size() == 237, "new process-equivalent store reads old downloaded records with no source");
            ok(offline.get("1").allowsSource("local:0") && !offline.get("1").allowsSource("library:unverified"), "cold load preserves authorized source aliases without catalog-only trust");
            ok("title-ja-JP".equals(offline.get("1").field("title", "original")), "cold offline display projection");
            ok("original".equals(offline.get("1").field("unrecognized", "original")), "only permitted display fields");
            ok(cold.current().ticket.jobId.equals(saved.ticket.jobId), "job identity survives restart");
            Job j = cold.begin(A, "ja-JP", 7, "downloads", true);
            f.inventory.clear(); f.inventory.add(item(0)); f.outcome = Outcome.OFFICIAL_UNAVAILABLE;
            runner(cold, f, t -> true, shown).run(j);
            ok("FINISHED_WITH_GAPS".equals(j.state) && j.gaps == 1, "missing official data is a gap");
            ok("title-ja-JP".equals(cold.load(A, "ja-JP").get("1").title), "failed force refresh preserves previous display");
        }

        // Crash during scan: cursor and per-item queue survive; replay cannot double-count.
        File resumeDir = temp(); Fixture resume = new Fixture(); for (int n=0;n<205;n++) resume.inventory.add(item(n));
        try (Store s = new Store(resumeDir, DEFAULT_LIMIT)) {
            Job j = s.begin(A, "zh-Hans", 11, "library", false);
            s.appendPage(j, resume.scan("library", "", PAGE_SIZE));
            ok(j.discovered == 100 && !j.scanComplete, "partial source never marked complete");
        }
        try (Store s = new Store(resumeDir, DEFAULT_LIMIT)) {
            Job j = s.current(); ok("100".equals(j.cursor), "scan checkpoint survives new store");
            runner(s, resume, t -> true, shown).run(j);
            ok(j.discovered == 205 && j.verified == 205, "resume includes items never opened");
            ok(resume.scans == 3, "resume continues at persisted cursor");
        }

        // Pause/cancel or a policy change while a request is in flight cannot activate the late result.
        for (String event : new String[]{"cancel", "new-language", "new-account", "new-job"}) {
            File raceDir = temp(); Fixture race = new Fixture(); race.inventory.add(item(0)); boolean[] current = {true};
            race.afterFetch = () -> { if ("new-account".equals(event)) race.account = B; else current[0] = false; };
            try (Store s = new Store(raceDir, DEFAULT_LIMIT)) {
                Job j = s.begin(A, "ja-JP", 1, "library", false); List<Entry> projected = new ArrayList<>();
                runner(s, race, t -> current[0], projected).run(j);
                ok(s.load(A, "ja-JP").isEmpty() && projected.isEmpty(), event + ": late result rejected");
                ok(j.processed == 0 && !terminal(j.state), event + ": no false completion");
            }
        }

        // Check the guard again after staging was fsynced and immediately before publication.
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false); int[] calls = {0};
            Entry e = s.activate(j, item(0), result(item(0), "ja-JP", Outcome.VERIFIED, "new"), t -> ++calls[0] == 1);
            ok(e == null && s.load(A, "ja-JP").isEmpty(), "cancel between staging and rename leaves no active value");
            mustReject(() -> s.activate(j, item(1), result(item(0), "ja-JP", Outcome.VERIFIED, "wrong edition"), t -> true), "different resource never projected");
            mustReject(() -> s.activate(j, item(0), result(item(0), "zh-Hans", Outcome.VERIFIED, "wrong language"), t -> true), "wrong policy result rejected");
            Result fakeVerified = new Result(Outcome.VERIFIED, "1", "us", "ja-JP", "", "name", "", "", "HTTP200");
            mustReject(() -> s.activate(j, item(0), fakeVerified, t -> true), "HTTP 200 or parameter write is not verified language");
            s.activate(j, item(0), result(item(0), "ja-JP", Outcome.SUPPORTED_RESPONSE, "official response"), t -> true);
            ok(s.load(A, "ja-JP").get("1").actualLanguage.isEmpty(), "unknown per-field fallback language remains unknown");
        }

        // Source language uncertainty and local/manual tags are distinct terminal outcomes.
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Fixture partial = new Fixture(); partial.outcome = Outcome.SUPPORTED_RESPONSE;
            partial.inventory.add(item(0)); partial.inventory.add(new Item("manual", "2", "us", true, true));
            partial.inventory.add(new Item("imported", "", "us", true, false));
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            runner(s, partial, t -> true, shown).run(j);
            ok(partial.fetches == 1, "manual and unmapped local content not queried");
            ok(j.responses == 1 && j.verified == 0 && j.gaps == 2, "response/verified/unmatched are not conflated");
            ok("FINISHED_WITH_GAPS".equals(j.state), "unknown language cannot yield all-localized success");
            ok(s.load(A, "ja-JP").size() == 1, "only supported response projected");
        }

        // Network/auth waits retain pending item; no false completed item or automatic aggressive retry.
        for (Outcome wait : new Outcome[]{Outcome.WAITING_NETWORK, Outcome.AUTH_REQUIRED}) {
            File waitDir = temp(); Fixture net = new Fixture(); net.inventory.add(item(0)); net.outcome = wait;
            try (Store s = new Store(waitDir, DEFAULT_LIMIT)) {
                Job j = s.begin(A, "ja-JP", 1, "library", false); runner(s, net, t -> true, shown).run(j);
                ok(wait.name().equals(j.state) && j.processed == 0, wait + ": pending checkpoint");
            }
            try (Store s = new Store(waitDir, DEFAULT_LIMIT)) {
                Job j = s.current(); net.outcome = Outcome.VERIFIED; runner(s, net, t -> true, shown).run(j);
                ok(j.verified == 1 && net.fetches == 2, wait + ": manual resume retries unfinished item");
            }
        }

        // Full storage must not evict previously promised offline metadata.
        File fullDir = temp();
        try (Store s = new Store(fullDir, DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            s.activate(j, item(0), result(item(0), "ja-JP", Outcome.VERIFIED, "retained"), t -> true);
        }
        long exact;
        try (Store s = new Store(fullDir, DEFAULT_LIMIT)) { exact = s.bytes(); }
        try (Store s = new Store(fullDir, exact + 100)) {
            Job j = s.current();
            mustReject(() -> s.activate(j, item(0), result(item(0), "ja-JP", Outcome.VERIFIED, "replacement"), t -> true), "staging headroom enforced");
            ok("retained".equals(s.load(A, "ja-JP").get("1").title), "space pressure never silently evicts downloaded language");
        }

        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            j.cursor = "same"; mustReject(() -> s.appendPage(j, new Page(Collections.singletonList(item(0)), "same", false)), "non-advancing cursor rejected");
        }
        // Crash after a record commit but before its queue row is marked: resume reuses the disk record.
        File committedDir = temp(); Fixture cached = new Fixture(); cached.inventory.add(item(0));
        try (Store s = new Store(committedDir, DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            s.appendPage(j, cached.scan("library", "", PAGE_SIZE));
            s.activate(j, item(0), result(item(0), "ja-JP", Outcome.VERIFIED, "committed"), t -> true);
        }
        try (Store s = new Store(committedDir, DEFAULT_LIMIT)) {
            Job j = s.current(); runner(s, cached, t -> true, shown).run(j);
            ok(cached.fetches == 0 && j.processed == 1, "activation-before-checkpoint restart does not refetch");
            Job refresh = s.begin(A, "ja-JP", 1, "library", true); runner(s, cached, t -> true, shown).run(refresh);
            ok(cached.fetches == 1, "force refresh bypasses own positive cache");
            cached.inventory.clear(); cached.inventory.add(new Item("cloud-copy", "1", "us", false, false, item(0).originalTitle, item(0).originalArtist, item(0).originalAlbum));
            Job copy = s.begin(A, "ja-JP", 1, "library", false); runner(s, cached, t -> true, shown).run(copy);
            ok(s.load(A, "ja-JP").get("1").downloaded, "another membership cannot drop offline retention");
        }
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Fixture retry = new Fixture(); retry.inventory.add(item(0)); retry.outcome = Outcome.OFFICIAL_UNAVAILABLE;
            Job j = s.begin(A, "ja-JP", 1, "library", false); runner(s, retry, t -> true, shown).run(j);
            s.resetFailures(j); retry.outcome = Outcome.VERIFIED; runner(s, retry, t -> true, shown).run(j);
            ok(j.verified == 1 && j.gaps == 0 && retry.fetches == 2, "missing/negative result can be explicitly retried");
        }
        // Native inventory has no ISO storefront until fetch. Reuse is still safe
        // when the account/catalog cache is unambiguous and every original is unchanged.
        File nativeDir = temp();
        try (Store s = new Store(nativeDir, DEFAULT_LIMIT)) {
            Job first = s.begin(A, "ja-JP", 1, "downloads", false);
            s.activate(first, item(0), result(item(0), "ja-JP", Outcome.VERIFIED, "cached-native"), t -> true);
            Fixture nativeSource = new Fixture();
            nativeSource.inventory.add(new Item("native-copy", "1", "", false, false,
                item(0).originalTitle, item(0).originalArtist, item(0).originalAlbum));
            Job next = s.begin(A, "ja-JP", 1, "library", false);
            runner(s, nativeSource, t -> true, shown).run(next);
            ok(nativeSource.fetches == 0, "empty storefront native inventory reuses verified matching baseline");
            ok(s.load(A, "ja-JP").get("1").downloaded, "empty storefront activation retains prior offline pin");
            nativeSource.inventory.clear();
            nativeSource.inventory.add(new Item("native-edited", "1", "", true, false,
                "manually changed", item(0).originalArtist, item(0).originalAlbum));
            nativeSource.outcome = Outcome.CUSTOM_PRESERVED;
            Job edited = s.begin(A, "ja-JP", 1, "library", false);
            runner(s, nativeSource, t -> true, shown).run(edited);
            ok(nativeSource.fetches == 1 && edited.gaps == 1, "changed baseline requires source validation, not blind cache reuse");
            ok(!s.load(A, "ja-JP").get("1").acceptsOriginal("title", "manually changed"), "cache never blesses edited tag as a trusted original");
        }
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            Item us = item(0), jp = new Item("other-storefront", "1", "jp", true, false,
                us.originalTitle, us.originalArtist, us.originalAlbum);
            s.activate(j, us, result(us, "ja-JP", Outcome.VERIFIED, "us"), t -> true);
            s.activate(j, jp, result(jp, "ja-JP", Outcome.VERIFIED, "jp"), t -> true);
            Set<String> conflict = new HashSet<>();
            ok(s.load(A, "ja-JP", conflict).isEmpty() && conflict.contains("1"), "load exports excluded identities for sticky runtime conflicts");
        }
        // Properties escapes non-ASCII text. Accepted field lengths can exceed the
        // former 64 KiB reader limit; a committed record must remain cold-readable.
        File unicodeDir = temp(); String longText = String.join("", Collections.nCopies(4096, "語"));
        try (Store s = new Store(unicodeDir, DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            Item unicode = new Item("unicode", "1", "us", true, false, longText, longText, longText);
            Result r = new Result(Outcome.VERIFIED, "1", "us", "ja-JP", "ja-JP", longText, longText, longText, "synthetic-unicode");
            s.activate(j, unicode, r, t -> true);
        }
        try (Store cold = new Store(unicodeDir, DEFAULT_LIMIT)) {
            Entry e = cold.load(A, "ja-JP").get("1");
            ok(e != null && e.title.equals(longText) && e.acceptsOriginal("album", longText), "large legal Unicode record survives cold load");
        }
        File resetDir = temp(); String initialIncarnation;
        try (Store s = new Store(resetDir, DEFAULT_LIMIT)) {
            s.installationSalt(); initialIncarnation = s.libraryIncarnation();
            Store.markLibraryResetPending(resetDir);
            // Simulate process death after reset intent, before the worker consumes it.
        }
        String durableIncarnation;
        try (Store cold = new Store(resetDir, DEFAULT_LIMIT)) {
            durableIncarnation = cold.consumeLibraryResetPending();
            ok(!initialIncarnation.equals(durableIncarnation), "durable reset intent rotates namespace after process death");
            ok(durableIncarnation.equals(cold.libraryIncarnation()), "namespace update persisted before intent removal");
        }
        try (Store cold = new Store(resetDir, DEFAULT_LIMIT)) {
            ok(durableIncarnation.equals(cold.consumeLibraryResetPending()), "consumed reset intent does not rotate namespace on every startup");
        }
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Item a = new Item("library:501", "1", "us", true, false, "original", "artist-A", "album");
            Item b = new Item("library:502", "1", "us", false, false, "original", "artist-B", "album");
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            s.activate(j, a, result(a, "ja-JP", Outcome.VERIFIED, "a"), t -> true);
            s.activate(j, b, result(b, "ja-JP", Outcome.VERIFIED, "b"), t -> true);
            Entry changed = s.load(A, "ja-JP").get("1");
            ok(!changed.allowsSource(a.sourceId) && changed.allowsSource(b.sourceId), "different original field groups do not merge aliases");
            Fixture imported = new Fixture();
            imported.inventory.add(new Item("library:900", "1", "us", true, true, b.originalTitle, b.originalArtist, b.originalAlbum));
            Job preserve = s.begin(A, "ja-JP", 1, "library", false);
            runner(s, imported, t -> true, shown).run(preserve);
            ok(imported.fetches == 0 && !s.load(A, "ja-JP").get("1").allowsSource("library:900"), "preserved import cannot borrow matching subscription catalog cache");
        }
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            for (int n = 0; n < 128; n++) {
                Item alias = new Item("library:" + (1000 + n), "1", "us", true, false, "original", "artist", "album");
                s.activate(j, alias, result(alias, "ja-JP", Outcome.VERIFIED, "target"), t -> true);
            }
            Item overflow = new Item("library:9999", "1", "us", true, false, "original", "artist", "album");
            mustReject(() -> s.activate(j, overflow, result(overflow, "ja-JP", Outcome.VERIFIED, "overflow"), t -> true), "alias limit reports failure instead of evicting offline identities");
            Entry retained = s.load(A, "ja-JP").get("1");
            ok(retained.sourceIds.size() == 128 && retained.allowsSource("library:1000") && !retained.allowsSource(overflow.sourceId), "alias overflow preserves previous authorized projection");
        }
        // A previously trusted subscription row may later become an import,
        // a preserved custom item, or lose its catalog association. Revoke every
        // old alias for that source while retaining official display text.
        File revokeDir = temp();
        Item trusted = new Item("library:501", "1", "us", true, false, "original", "artist", "album");
        Item sibling = new Item("library:502", "1", "us", true, false, "original", "artist", "album");
        try (Store s = new Store(revokeDir, DEFAULT_LIMIT)) {
            Job seed = s.begin(A, "ja-JP", 1, "library", false);
            s.activate(seed, trusted, result(trusted, "ja-JP", Outcome.VERIFIED, "retained-target"), t -> true);
            s.activate(seed, sibling, result(sibling, "ja-JP", Outcome.VERIFIED, "retained-target"), t -> true);
            Item previousMapping = new Item(trusted.sourceId, "2", "us", true, false, "older", "artist", "album");
            s.activate(seed, previousMapping, result(previousMapping, "ja-JP", Outcome.VERIFIED, "previous-mapping-target"), t -> true);
            Fixture changed = new Fixture();
            changed.inventory.add(new Item(trusted.sourceId, trusted.catalogId, trusted.storefront, true, true,
                trusted.originalTitle, trusted.originalArtist, trusted.originalAlbum));
            // This fixture exercises a partial download selection. A complete
            // library inventory would also revoke the absent sibling membership.
            Job rebuild = s.begin(A, "ja-JP", 1, "downloads", false); List<Entry> revocations = new ArrayList<>();
            runner(s, changed, t -> true, revocations).run(rebuild);
            Map<String, Entry> after = s.load(A, "ja-JP");
            ok(!after.get("1").allowsSource(trusted.sourceId) && after.get("1").allowsSource(sibling.sourceId), "preserved same-PID item revokes only its prior authorization");
            ok(!after.get("2").allowsSource(trusted.sourceId), "reverse source index revokes obsolete catalog associations too");
            ok("retained-target".equals(after.get("1").title) && after.get("1").downloaded, "revocation preserves official display text and offline pin");
            ok(revocations.size() == 2 && revocations.stream().noneMatch(e -> e.allowsSource(trusted.sourceId)), "revocations notify the current in-memory display projection");
            ok(changed.fetches == 0 && rebuild.gaps == 1 && "FINISHED_WITH_GAPS".equals(rebuild.state), "preserved source is not refetched or counted as localization success");
        }
        try (Store cold = new Store(revokeDir, DEFAULT_LIMIT)) {
            Entry e = cold.load(A, "ja-JP").get("1");
            ok(!e.allowsSource(trusted.sourceId) && e.allowsSource(sibling.sourceId) && "retained-target".equals(e.title), "cold load cannot resurrect revoked source authorization");
            Fixture lost = new Fixture();
            lost.inventory.add(new Item(sibling.sourceId, "", "", true, false, "original", "artist", "album"));
            Job remap = cold.begin(A, "ja-JP", 1, "library", false);
            runner(cold, lost, t -> true, new ArrayList<>()).run(remap);
            Entry unmapped = cold.load(A, "ja-JP").get("1");
            ok(unmapped.sourceIds.isEmpty() && "retained-target".equals(unmapped.title), "unmatched inventory revokes the old catalog alias without deleting metadata");
        }
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            Entry existing = s.activate(j, trusted, result(trusted, "ja-JP", Outcome.VERIFIED, "guarded"), t -> true);
            int[] calls = {0};
            Entry refused = s.revokeSource(j.ticket, trusted.sourceId, existing, t -> ++calls[0] == 1);
            ok(refused == null && s.load(A, "ja-JP").get("1").allowsSource(trusted.sourceId), "revocation checks generation after fsynced staging before publication");
            Ticket otherAccount = new Ticket(B, "ja-JP", 1, "other-account");
            ok(s.revokeSource(otherAccount, trusted.sourceId, existing, t -> true) == null, "revocation cannot cross account namespace");
            Ticket otherLanguage = new Ticket(A, "zh-Hans", 1, "other-language");
            ok(s.revokeSource(otherLanguage, trusted.sourceId, existing, t -> true) == null, "revocation cannot cross language namespace");
        }
        // Storefront conflicts are excluded from display but their aliases must
        // still be indexed and revoked, otherwise a future cleanup can revive them.
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            Item jp = new Item(trusted.sourceId, "1", "jp", true, false, "original", "artist", "album");
            s.activate(j, trusted, result(trusted, "ja-JP", Outcome.VERIFIED, "us"), t -> true);
            s.activate(j, jp, result(jp, "ja-JP", Outcome.VERIFIED, "jp"), t -> true);
            Fixture changed = new Fixture();
            changed.inventory.add(new Item(trusted.sourceId, "1", "", true, true, "original", "artist", "album"));
            Job rebuild = s.begin(A, "ja-JP", 1, "library", false); List<Entry> revoked = new ArrayList<>();
            runner(s, changed, t -> true, revoked).run(rebuild);
            ok(revoked.size() == 2 && !s.find(j.ticket, trusted).allowsSource(trusted.sourceId)
                && !s.find(j.ticket, jp).allowsSource(trusted.sourceId), "revocation index includes records hidden by storefront conflict");
        }
        try (Store s = new Store(fullDir, exact + 100)) {
            Job j = s.current(); Entry e = s.load(A, "ja-JP").get("1");
            Entry revoked = s.revokeSource(j.ticket, item(0).sourceId, e, t -> true);
            ok(revoked != null && !revoked.allowsSource(item(0).sourceId) && "retained".equals(revoked.title), "logical quota pressure does not block a shrinking permission revocation");
        }
        // Inject a real filesystem write failure at the active record's staging
        // path. Known-unsafe source permission must disappear from this process
        // before the failing durable operation; the old disk state is not success.
        File withdrawalDir = temp();
        try (Store s = new Store(withdrawalDir, DEFAULT_LIMIT)) {
            Job seed = s.begin(A, "ja-JP", 1, "library", false);
            s.activate(seed, trusted, result(trusted, "ja-JP", Outcome.VERIFIED, "kept-target"), t -> true);
            s.activate(seed, sibling, result(sibling, "ja-JP", Outcome.VERIFIED, "kept-target"), t -> true);
            Item older = new Item(trusted.sourceId, "2", "us", true, false, "original", "artist", "album");
            s.activate(seed, older, result(older, "ja-JP", Outcome.VERIFIED, "older-target"), t -> true);
            File activeDir = new File(new File(new File(withdrawalDir, "active"), A), "ja-JP");
            for (String id : new String[]{"1", "2"}) {
                File stageBlocker = new File(activeDir, digest("songs\n" + id + "\nus\n" + SCHEMA) + ".properties.stage");
                if (!stageBlocker.mkdir()) throw new IOException("Cannot inject staging failure");
                Files.write(new File(stageBlocker, "blocker").toPath(), new byte[]{1});
            }
            Fixture preserved = new Fixture();
            preserved.inventory.add(new Item(trusted.sourceId, "1", "us", true, true, "original", "artist", "album"));
            Job rebuild = s.begin(A, "ja-JP", 1, "downloads", false); List<Entry> withdrawn = new ArrayList<>();
            mustReject(() -> runner(s, preserved, t -> true, withdrawn).run(rebuild), "real staging write failure remains an error");
            Entry currentProjection = withdrawn.stream().filter(e -> "1".equals(e.catalogId)).findFirst().orElse(null);
            ok(withdrawn.size() == 2 && withdrawn.stream().noneMatch(e -> e.allowsSource(trusted.sourceId))
                && currentProjection != null && currentProjection.allowsSource(sibling.sourceId) && "kept-target".equals(currentProjection.title),
                "listener withdraws every unsafe alias before disk failure without replacing other metadata or sources");
            ok(s.load(A, "ja-JP").get("1").allowsSource(trusted.sourceId) && !terminal(rebuild.state)
                && rebuild.processed == 0, "failed durable withdrawal cannot claim committed completion");
        }
        try (Store cold = new Store(withdrawalDir, DEFAULT_LIMIT)) {
            ok(cold.load(A, "ja-JP").get("1").allowsSource(trusted.sourceId), "cold load exposes the stated persistence failure rather than fabricated durable revocation");
        }
        try (Store s = new Store(temp(), DEFAULT_LIMIT)) {
            Job j = s.begin(A, "ja-JP", 1, "library", false);
            Entry e = s.activate(j, trusted, result(trusted, "ja-JP", Outcome.VERIFIED, "still-current"), t -> true);
            int[] calls = {0}; List<Entry> withdrawn = new ArrayList<>();
            Entry refused = s.revokeSource(j.ticket, trusted.sourceId, e, t -> ++calls[0] == 1, withdrawn::add);
            ok(refused == null && withdrawn.isEmpty() && s.load(A, "ja-JP").get("1").allowsSource(trusted.sourceId),
                "generation change before withdrawal does not affect a newer in-memory selection");
        }
        System.out.println("Content-language disk/runner: " + checks + " assertions passed; synthetic data, no host/LSPosed validation");
    }
}
