package cn.cxits.amenhancer;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Module-owned display data. Never writes Apple's database, audio, authorization or original TTML. */
final class ContentLanguageCache {
    static final int SCHEMA = 1, PAGE_SIZE = 100;
    private static final int MAX_RECORD_BYTES = 256 * 1024, MAX_SOURCE_ALIASES = 128;
    private static final Pattern PROOF_HASH=Pattern.compile("[0-9a-f]{64}");
    private static final Pattern FIELD_STATE=Pattern.compile("[A-Z][A-Z_]{0,63}");
    private static final Pattern NUMERIC_CATALOG_ID=Pattern.compile("[1-9][0-9]{0,19}");
    private static final Pattern PLAYLIST_CATALOG_ID=Pattern.compile("pl\\.[A-Za-z0-9_-]{1,125}");
    static final long DEFAULT_LIMIT = 64L * 1024 * 1024;
    enum Outcome { VERIFIED, SUPPORTED_RESPONSE, FALLBACK, OFFICIAL_UNAVAILABLE, UNMATCHED,
        CUSTOM_PRESERVED, WAITING_NETWORK, AUTH_REQUIRED, FAILED, NOT_REQUESTED, BASELINE_UNVERIFIED }
    interface Source {
        String accountNamespace() throws Exception;
        Page scan(String scope, String cursor, int limit) throws Exception;
        Result fetch(Item item, String language, boolean force) throws Exception;
        default boolean needsRefresh(Entry entry) { return false; }
        /** Independent per-resource work (lyrics), also runs when metadata was reused. */
        default Outcome afterItem(Item item, Result metadata, boolean force) throws Exception { return null; }
        default void inventoryComplete(Set<String> presentSongSources) throws Exception {}
        default void validateInventory(String scope, String cursor) throws Exception {}
        /** Only resource acquisition/validation is isolated. Storage and account guards remain fatal. */
        default Outcome itemFailure(Item item, String stage, Exception failure) throws Exception {
            if (failure instanceof SpaceException || failure instanceof InventoryCheckpointException
                    || failure instanceof InterruptedException || failure instanceof java.util.concurrent.CancellationException
                    || failure instanceof SecurityException) throw failure;
            return Outcome.FAILED;
        }
    }
    interface Guard { boolean current(Ticket ticket); }
    interface Listener { void activated(Entry entry); }
    static final class Item {
        final String sourceId, catalogId, storefront, originalTitle, originalArtist, originalAlbum, resourceType;
        final boolean downloaded, preserveOriginal;
        Item(String sourceId, String catalogId, String storefront, boolean downloaded, boolean preserveOriginal) {
            this(sourceId, catalogId, storefront, downloaded, preserveOriginal, "", "", "");
        }
        Item(String sourceId, String catalogId, String storefront, boolean downloaded, boolean preserveOriginal,
             String originalTitle, String originalArtist, String originalAlbum) {
            this(sourceId, catalogId, storefront, downloaded, preserveOriginal, originalTitle, originalArtist, originalAlbum, "songs");
        }
        Item(String sourceId, String catalogId, String storefront, boolean downloaded, boolean preserveOriginal,
             String originalTitle, String originalArtist, String originalAlbum, String resourceType) {
            this.resourceType = type(resourceType);
            this.originalTitle = bounded(originalTitle, 4096); this.originalArtist = bounded(originalArtist, 4096);
            this.originalAlbum = bounded(originalAlbum, 4096);
            this.sourceId = bounded(sourceId, 1024); this.catalogId = bounded(catalogId, 128);
            this.storefront = bounded(storefront, 16); this.downloaded = downloaded; this.preserveOriginal = preserveOriginal;
            if (this.sourceId.isEmpty()) throw new IllegalArgumentException("Missing source identity");
        }
        String identityKey() { return ContentLanguageCache.identityKey(resourceType, catalogId); }
        String key() { return digest(sourceId + "\n" + identityKey()); }
    }
    static final class Page {
        final List<Item> items;
        final String nextCursor;
        final boolean complete;
        Page(List<Item> items, String nextCursor, boolean complete) {
            this.items = Collections.unmodifiableList(new ArrayList<>(items));
            this.nextCursor = bounded(nextCursor, 4096); this.complete = complete;
            if (items.size() > PAGE_SIZE) throw new IllegalArgumentException("Unbounded source page");
            if (!complete && this.nextCursor.isEmpty()) throw new IllegalArgumentException("Missing next cursor");
        }
    }
    /** Additive, versioned official-field payload. Old records retain their valid
     * names; they need a supplemental fetch rather than destructive migration. */
    static final class Extra {
        static final int VERSION=2,MAX_BIO=16384,MAX_EDITORIAL=16384;
        static final Extra NONE=new Extra(0,false,"",Collections.emptySet(),"NOT_REQUESTED","NOT_REQUESTED","NOT_REQUESTED");
        final int version; final boolean retryable;
        final String biography,artistState,albumState,biographyState,editorial,editorialState;
        final Set<String> biographyBaselines,editorialBaselines;
        Extra(int version,boolean retryable,String biography,Set<String> baselines,String artistState,String albumState,String biographyState){
            this(version,retryable,biography,baselines,artistState,albumState,biographyState,"",Collections.emptySet(),
                version<2?"NOT_REQUESTED":"NOT_APPLICABLE");
        }
        Extra(int version,boolean retryable,String biography,Set<String> baselines,String artistState,String albumState,String biographyState,
                String editorial,Set<String> editorialBaselines,String editorialState){
            if(version<0||version>VERSION)throw new IllegalArgumentException("Unsupported supplemental field version");
            this.version=version;this.retryable=retryable;this.biography=bounded(biography,MAX_BIO);
            this.artistState=state(artistState);this.albumState=state(albumState);this.biographyState=state(biographyState);
            if(baselines==null||baselines.size()>2)throw new IllegalArgumentException("Invalid biography baseline count");
            LinkedHashSet<String> proofs=new LinkedHashSet<>();
            for(String proof:baselines)if(proof==null||!PROOF_HASH.matcher(proof).matches()||!proofs.add(proof))throw new IllegalArgumentException("Invalid biography baseline");
            if(!this.biography.isEmpty()&&(version==0||proofs.isEmpty()))throw new IllegalArgumentException("Unproven biography");
            if(this.biography.isEmpty()&&!proofs.isEmpty())throw new IllegalArgumentException("Unexpected biography proofs");
            if(version==0&&(retryable||!this.biography.isEmpty()||!"NOT_REQUESTED".equals(this.artistState)||!"NOT_REQUESTED".equals(this.albumState)||!"NOT_REQUESTED".equals(this.biographyState)))throw new IllegalArgumentException("Mixed legacy supplemental schema");
            biographyBaselines=Collections.unmodifiableSet(proofs);
            this.editorial=bounded(editorial,MAX_EDITORIAL);this.editorialState=state(editorialState);
            if(editorialBaselines==null||editorialBaselines.size()>2)throw new IllegalArgumentException("Invalid editorial proof count");
            LinkedHashSet<String> editorialProofs=new LinkedHashSet<>();
            for(String proof:editorialBaselines)if(proof==null||!PROOF_HASH.matcher(proof).matches()||!editorialProofs.add(proof))throw new IllegalArgumentException("Invalid editorial baseline");
            if(!this.editorial.isEmpty()&&(version<2||editorialProofs.isEmpty()))throw new IllegalArgumentException("Unproven editorial document");
            if(this.editorial.isEmpty()&&!editorialProofs.isEmpty())throw new IllegalArgumentException("Unexpected editorial proofs");
            if(version<2&&(!this.editorial.isEmpty()||!"NOT_REQUESTED".equals(this.editorialState)))throw new IllegalArgumentException("Mixed legacy editorial schema");
            this.editorialBaselines=Collections.unmodifiableSet(editorialProofs);
        }
        private static String state(String value){if(value==null||!FIELD_STATE.matcher(value).matches())throw new IllegalArgumentException("Invalid field outcome");return value;}
        String projectBiography(String original){
            if(biography.isEmpty()||original!=null&&original.length()>MAX_BIO)return original;
            return biographyBaselines.contains(digest(original==null?"":original))?biography:original;
        }
        String projectEditorial(String original){
            if(editorial.isEmpty()||original!=null&&original.length()>MAX_EDITORIAL)return original;
            return editorialBaselines.contains(digest(original==null?"":original))?editorial:original;
        }
        void write(Properties p){
            put(p,"fields.version",version,"fields.retryable",retryable,"fields.biography",biography,
                "fields.artistState",artistState,"fields.albumState",albumState,"fields.biographyState",biographyState,
                "fields.bioProofCount",biographyBaselines.size());int n=0;for(String proof:biographyBaselines)p.setProperty("fields.bioProof."+n++,proof);
            if(version>=2){
                put(p,"fields.editorial",editorial,"fields.editorialState",editorialState,"fields.editorialProofCount",editorialBaselines.size());
                n=0;for(String proof:editorialBaselines)p.setProperty("fields.editorialProof."+n++,proof);
            }
        }
        static Extra read(Properties p,String type){
            if(!p.containsKey("fields.version")){
                for(String name:p.stringPropertyNames())if(name.startsWith("fields."))throw new IllegalArgumentException("Incomplete supplemental schema");
                return NONE;
            }
            int version=Integer.parseInt(required(p,"fields.version")),count=Integer.parseInt(required(p,"fields.bioProofCount"));
            if(count<0||count>2)throw new IllegalArgumentException("Invalid biography proof count");
            String retry=required(p,"fields.retryable");if(!retry.equals("true")&&!retry.equals("false"))throw new IllegalArgumentException("Invalid supplemental retry state");
            Set<String> proofs=new LinkedHashSet<>();for(int n=0;n<count;n++)if(!proofs.add(required(p,"fields.bioProof."+n)))throw new IllegalArgumentException("Duplicate biography proof");
            Set<String> editorialProofs=new LinkedHashSet<>();String editorial="",editorialState="NOT_REQUESTED";
            if(version>=2){
                int editorialCount=Integer.parseInt(required(p,"fields.editorialProofCount"));
                if(editorialCount<0||editorialCount>2)throw new IllegalArgumentException("Invalid editorial proof count");
                for(int n=0;n<editorialCount;n++)if(!editorialProofs.add(required(p,"fields.editorialProof."+n)))throw new IllegalArgumentException("Duplicate editorial proof");
                editorial=required(p,"fields.editorial");editorialState=required(p,"fields.editorialState");
            }else for(String name:p.stringPropertyNames())if(name.startsWith("fields.editorial"))throw new IllegalArgumentException("Mixed legacy editorial properties");
            Extra value=new Extra(version,Boolean.parseBoolean(retry),required(p,"fields.biography"),proofs,
                required(p,"fields.artistState"),required(p,"fields.albumState"),required(p,"fields.biographyState"),editorial,editorialProofs,editorialState);
            if(!type.equals("artists")&&!value.biography.isEmpty())throw new IllegalArgumentException("Biography resource mismatch");
            if(!type.equals("albums")&&!value.editorial.isEmpty())throw new IllegalArgumentException("Editorial resource mismatch");return value;
        }
        private static String required(Properties p,String name){String v=p.getProperty(name);if(v==null)throw new IllegalArgumentException("Missing supplemental property");return v;}
    }
    static final class Result {
        final Outcome outcome;
        final Extra extra;
        final String catalogId, storefront, requestedLanguage, actualLanguage, title, artist, album, provenance, resourceType, displayStorefront;
        Result(Outcome outcome, String catalogId, String storefront, String requestedLanguage,
               String actualLanguage, String title, String artist, String album, String provenance) {
            this(outcome, catalogId, storefront, requestedLanguage, actualLanguage, title, artist, album, provenance, "songs");
        }
        Result(Outcome outcome, String catalogId, String storefront, String requestedLanguage,
               String actualLanguage, String title, String artist, String album, String provenance, String resourceType) {
            this(outcome, catalogId, storefront, requestedLanguage, actualLanguage, title, artist, album, provenance, resourceType, storefront);
        }
        Result(Outcome outcome, String catalogId, String storefront, String requestedLanguage,
               String actualLanguage, String title, String artist, String album, String provenance, String resourceType, String displayStorefront) {
            this(outcome,catalogId,storefront,requestedLanguage,actualLanguage,title,artist,album,provenance,resourceType,displayStorefront,Extra.NONE);
        }
        Result(Outcome outcome,String catalogId,String storefront,String requestedLanguage,String actualLanguage,String title,String artist,String album,
                String provenance,String resourceType,String displayStorefront,Extra extra) {
            this.extra=Objects.requireNonNull(extra);
            if(!"artists".equals(resourceType)&&!extra.biography.isEmpty())throw new IllegalArgumentException("Biography resource mismatch");
            if(!"albums".equals(resourceType)&&!extra.editorial.isEmpty())throw new IllegalArgumentException("Editorial resource mismatch");
            this.displayStorefront = bounded(displayStorefront, 16);
            this.resourceType = type(resourceType);
            this.outcome = Objects.requireNonNull(outcome); this.catalogId = bounded(catalogId, 128);
            this.storefront = bounded(storefront, 16); this.requestedLanguage = bounded(requestedLanguage, 64);
            this.actualLanguage = bounded(actualLanguage, 64); this.title = bounded(title, 4096);
            this.artist = bounded(artist, 4096); this.album = bounded(album, 4096); this.provenance = bounded(provenance, 128);
        }
        static Result unavailable(Item item, String language, Outcome outcome) {
            return new Result(outcome, item.catalogId, item.storefront, language, "", "", "", "", "", item.resourceType);
        }
        boolean hasDisplay() { return outcome == Outcome.VERIFIED || outcome == Outcome.SUPPORTED_RESPONSE; }
        Result retainFailedFields(Entry previous){
            if(previous==null||extra.version==0||!extra.retryable)return this;
            boolean artistFailed=extra.artistState.equals("FAILED"),albumFailed=extra.albumState.equals("FAILED"),bioFailed=extra.biographyState.equals("FAILED"),editorialFailed=extra.editorialState.equals("FAILED");
            Extra retained=new Extra(extra.version,true,bioFailed?previous.extra.biography:extra.biography,
                bioFailed?previous.extra.biographyBaselines:extra.biographyBaselines,
                artistFailed?"FAILED_RETAINED":extra.artistState,albumFailed?"FAILED_RETAINED":extra.albumState,bioFailed?"FAILED_RETAINED":extra.biographyState,
                editorialFailed?previous.extra.editorial:extra.editorial,editorialFailed?previous.extra.editorialBaselines:extra.editorialBaselines,
                editorialFailed?"FAILED_RETAINED":extra.editorialState);
            return new Result(outcome,catalogId,storefront,requestedLanguage,actualLanguage,title,
                artistFailed?previous.artist:artist,albumFailed?previous.album:album,provenance,resourceType,displayStorefront,retained);
        }
    }
    static final class Ticket {
        final String account, language, jobId;
        final long revision;
        Ticket(String account, String language, long revision, String jobId) {
            if (account == null || !account.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Hashed namespace required");
            this.account = account; this.language = "lyrics-only".equals(language) ? language : ContentLanguagePolicy.normalize(language);
            if (this.language.isEmpty()) throw new IllegalArgumentException("Choose a content language first");
            this.revision = revision; this.jobId = jobId;
        }
    }
    static final class Job {
        final Ticket ticket;
        final String scope;
        final boolean force;
        volatile String cursor = "", state = "SCANNING", reason = "";
        volatile boolean scanComplete;
        boolean wifiOnly = true;
        int minimumDiscovered;
        volatile int discovered, processed, verified, responses, gaps, lyricProcessed, lyricAvailable, lyricGaps, failed, lyricFailed;
        Job(Ticket ticket, String scope, boolean force) { this.ticket = ticket; this.scope = scope; this.force = force; }
    }
    static final class Entry {
        final Extra extra;
        final String account, language, catalogId, storefront, title, artist, album, actualLanguage, provenance, resourceType, displayStorefront;
        final String originalTitle, originalArtist, originalAlbum;
        final Set<String> sourceIds;
        final Outcome outcome;
        final boolean downloaded;
        final long fetchedAt;
        Entry(Ticket ticket, Item item, Result value) {
            this(ticket, item, value, Collections.singleton(item.sourceId));
        }
        Entry(Ticket ticket, Item item, Result value, Set<String> aliases) {
            extra=value.extra;
            sourceIds = Collections.unmodifiableSet(new LinkedHashSet<>(aliases));
            account = ticket.account; language = ticket.language; catalogId = item.catalogId; storefront = value.storefront;
            resourceType = item.resourceType; displayStorefront = value.displayStorefront;
            title = value.title; artist = value.artist; album = value.album; actualLanguage = value.actualLanguage;
            provenance = value.provenance; outcome = value.outcome; downloaded = item.downloaded; fetchedAt = System.currentTimeMillis();
            originalTitle = item.originalTitle; originalArtist = item.originalArtist; originalAlbum = item.originalAlbum;
        }
        Entry(Entry previous, Set<String> aliases) {
            extra=previous.extra;
            account = previous.account; language = previous.language; catalogId = previous.catalogId; storefront = previous.storefront;
            resourceType = previous.resourceType; displayStorefront = previous.displayStorefront;
            title = previous.title; artist = previous.artist; album = previous.album; actualLanguage = previous.actualLanguage;
            provenance = previous.provenance; outcome = previous.outcome; downloaded = previous.downloaded; fetchedAt = previous.fetchedAt;
            originalTitle = previous.originalTitle; originalArtist = previous.originalArtist; originalAlbum = previous.originalAlbum;
            sourceIds = Collections.unmodifiableSet(new LinkedHashSet<>(aliases));
        }
        Entry(Properties p) {
            account = p.getProperty("account", ""); language = p.getProperty("language", ""); catalogId = p.getProperty("catalog", "");
            resourceType = type(p.getProperty("resourceType", "songs"));
            extra=Extra.read(p,resourceType);
            if (!validResourceId(resourceType, catalogId)) throw new IllegalArgumentException("Invalid stored resource identity");
            storefront = p.getProperty("storefront", ""); displayStorefront = p.getProperty("displayStorefront", storefront); title = p.getProperty("title", ""); artist = p.getProperty("artist", "");
            album = p.getProperty("album", ""); actualLanguage = p.getProperty("actualLanguage", ""); provenance = p.getProperty("provenance", "");
            outcome = Outcome.valueOf(p.getProperty("outcome")); downloaded = Boolean.parseBoolean(p.getProperty("downloaded"));
            fetchedAt = Long.parseLong(p.getProperty("fetchedAt"));
            originalTitle = p.getProperty("originalTitle", ""); originalArtist = p.getProperty("originalArtist", "");
            originalAlbum = p.getProperty("originalAlbum", "");
            int count = Integer.parseInt(p.getProperty("sourceCount", "0"));
            if (count < 0 || count > MAX_SOURCE_ALIASES) throw new IllegalArgumentException("Invalid source aliases");
            Set<String> aliases = new LinkedHashSet<>();
            for (int n = 0; n < count; n++) {
                String alias = bounded(p.getProperty("source." + n, ""), 1024);
                if (alias.isEmpty() || !aliases.add(alias)) throw new IllegalArgumentException("Invalid source alias");
            }
            sourceIds = Collections.unmodifiableSet(aliases);
        }
        String identityKey() { return ContentLanguageCache.identityKey(resourceType, catalogId); }
        boolean allowsSource(String sourceId) { return sourceId != null && sourceIds.contains(sourceId); }
        boolean acceptsOriginal(String name, String original) {
            String baseline = "title".equals(name) ? originalTitle : "artist".equals(name) ? originalArtist : "album".equals(name) ? originalAlbum : "";
            return !baseline.isEmpty() && baseline.equals(original);
        }
        boolean acceptsItem(Item item) {
            // Reusing an official result must not turn a newly edited host tag into
            // the trusted baseline for that result. Empty titles cannot establish identity.
            return resourceType.equals(item.resourceType) && catalogId.equals(item.catalogId)
                && !originalTitle.isEmpty() && originalTitle.equals(item.originalTitle)
                && originalArtist.equals(item.originalArtist) && originalAlbum.equals(item.originalAlbum);
        }
        String field(String name, String original) {
            String value = "title".equals(name) ? title : "artist".equals(name) ? artist : "album".equals(name) ? album : "";
            return value.isEmpty() ? original : value;
        }
    }
    static final class InventoryCheckpointException extends IOException {
        InventoryCheckpointException(String message) { super(message); }
        InventoryCheckpointException(String message, Throwable cause) { super(message, cause); }
    }
    static final class WaitingNetworkException extends IOException {
        WaitingNetworkException() { super("Waiting for permitted network"); }
    }
    static final class SpaceException extends IOException {
        SpaceException() { super("Language storage full; existing offline records retained"); }
    }
    /** One writer per host installation. Atomic record replacement also keeps field groups consistent. */
    static class Store implements Closeable {
        private final File root;
        private final long quota;
        private final RandomAccessFile lockFile;
        private final FileLock lock;
        private volatile long bytes;
        private volatile String maintenanceWarning = "";
        // Derived acceleration only: the per-record files remain authoritative.
        private static final String SNAPSHOT_NAME = "display-snapshot-v1.gz";
        private static final String SNAPSHOT_STATE = "display-snapshot-v1.state";
        private static final int SNAPSHOT_MAGIC = 0x414d5331, SNAPSHOT_MAX_RECORDS = 65536;
        private static final long SNAPSHOT_MAX_BYTES = 128L * 1024 * 1024;
        private final ConcurrentMap<String, SnapshotEpoch> snapshotEpochs = new ConcurrentHashMap<>();
        private final AtomicLong snapshotHits = new AtomicLong(), snapshotFallbacks = new AtomicLong(), snapshotBuilds = new AtomicLong();
        private final ScheduledThreadPoolExecutor snapshotWorker = snapshotWorker();
        private volatile boolean closed;
        private static final int CHECKPOINT_MAX_BYTES = 16 * 1024;
        private static final int CHECKPOINT_RESERVE_BYTES = 64 * 1024;
        Store(File root, long quota) throws IOException {
            this.root = root; this.quota = quota;
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create language storage");
            lockFile = new RandomAccessFile(new File(root, "writer.lock"), "rw");
            FileLock candidate;
            try { candidate = lockFile.getChannel().tryLock(); }
            catch (RuntimeException e) { lockFile.close(); throw new IOException("Language store already in use"); }
            if (candidate == null) { lockFile.close(); throw new IOException("Language store already in use"); }
            lock = candidate; pruneSnapshotStages(); bytes = metadataSize(root);
        }
        public synchronized void close() throws IOException {
            closed = true; snapshotWorker.shutdownNow();
            try { lock.release(); } finally { lockFile.close(); }
        }
        long bytes() { return bytes; }
        long quota() { return quota; }
        String maintenanceWarning() { return maintenanceWarning; }
        long snapshotHits() { return snapshotHits.get(); }
        long snapshotFallbacks() { return snapshotFallbacks.get(); }
        long snapshotBuilds() { return snapshotBuilds.get(); }
        /** Explicit user cache management only; never traverses Apple data or other selections. */
        synchronized int clearSelected(Ticket ticket, Guard guard) throws IOException {
            if (!guard.current(ticket)) throw new IOException("Cache clear superseded");
            if ("lyrics-only".equals(ticket.language)) return 0;
            File activeRoot=new File(root,"active"),accountRoot=new File(activeRoot,ticket.account),dir=new File(accountRoot,ticket.language);
            for(File part:Arrays.asList(activeRoot,accountRoot,dir))if(Files.isSymbolicLink(part.toPath()))throw new IOException("Invalid cache directory");
            if(!dir.exists())return 0;
            File[] records=dir.listFiles();if(records==null)throw new IOException("Cannot inspect selected cache");
            int removed=0;
            SnapshotEpoch change = beginSnapshotChange(ticket.account, ticket.language);
            try {
                for(File record:records) {
                    if(!record.getName().matches("[a-f0-9]{64}\\.properties(?:\\.stage)?"))continue;
                    if(!record.isFile()||Files.isSymbolicLink(record.toPath()))throw new IOException("Invalid selected cache record");
                    if(!guard.current(ticket))throw new IOException("Cache clear superseded");
                    Files.delete(record.toPath());removed++;
                }
                if(!guard.current(ticket))throw new IOException("Cache clear superseded");
                File[] remaining=dir.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.properties(?:\\.stage)?"));
                if(remaining==null||remaining.length!=0)throw new IOException("Selected cache clear incomplete");
                return removed;
            } finally {
                syncDirectory(dir);bytes=metadataSize(root);
                endSnapshotChange(ticket.account, ticket.language, change);
            }
        }
        synchronized String installationSalt() throws IOException {
            File f = new File(root, "installation.properties");
            if (f.isFile()) return read(f).getProperty("salt");
            Properties p = new Properties(); p.setProperty("salt", UUID.randomUUID().toString()); write(f, p); return p.getProperty("salt");
        }
        synchronized String libraryIncarnation() throws IOException {
            return read(new File(root, "installation.properties")).getProperty("libraryIncarnation", "0");
        }
        synchronized String advanceLibraryIncarnation() throws IOException {
            File f=new File(root, "installation.properties");Properties p=read(f);
            String value=UUID.randomUUID().toString();p.setProperty("libraryIncarnation",value);write(f,p);return value;
        }
        /** Synchronous reset intent, owned only by this module; no Apple data touched. */
        static void markLibraryResetPending(File root) throws IOException {
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot record library reset");
            File marker = new File(root, "library-reset-" + UUID.randomUUID() + ".pending");
            syncWrite(marker, new byte[]{1}); syncDirectory(root);
        }
        /** Worker-only. A new namespace is durable before reset intent is removed. */
        synchronized String consumeLibraryResetPending() throws IOException {
            File[] markers = root.listFiles((d, n) -> n.matches("library-reset-[a-f0-9-]{36}\\.pending"));
            if (markers == null) throw new IOException("Cannot inspect library reset markers");
            if (markers.length == 0) return libraryIncarnation();
            String value = advanceLibraryIncarnation();
            for (File marker : markers) if (!marker.delete() && marker.exists())
                throw new IOException("Cannot commit library reset namespace");
            syncDirectory(root); bytes = metadataSize(root); return value;
        }
        synchronized Job begin(String account, String language, long revision, String scope, boolean force) throws IOException {
            if (!validScope(scope)) throw new IllegalArgumentException("Unknown scope");
            Job old;
            try { old = current(); }
            catch (InventoryCheckpointException damaged) { old = null; } // Explicit new scan can replace a damaged task pointer.

            pruneJobs(old==null?null:old.ticket.jobId);
            Job job = new Job(new Ticket(account, language, revision, UUID.randomUUID().toString()), scope, force);
            // Until the new pointer commits, leave the prior checkpoint intact.
            // A separate bounded reserve keeps pause/cancel/new-task control writes
            // possible when ordinary display records have reached their quota.
            save(job); Properties p = new Properties(); p.setProperty("id", job.ticket.jobId); writeCheckpoint(new File(root, "current.properties"), p);
            maintenanceWarning = "";
            try { pruneJobs(job.ticket.jobId); }
            catch (IOException cleanup) {
                // The new job is already durable. A cleanup failure must not return
                // the caller to the obsolete task or fabricate a failed publication.
                maintenanceWarning = "JOB_HISTORY_CLEANUP_" + cleanup.getClass().getSimpleName();
                bytes = metadataSize(root);
            }
            return job;
        }
        synchronized Job current() throws IOException {
            File f = new File(root, "current.properties"); if (!f.exists()) return null;
            try {
                if (!f.isFile() || Files.isSymbolicLink(f.toPath())) throw new IOException("Invalid current job file");
                String id = read(f).getProperty("id", "");
                if (!id.matches("[a-f0-9-]{36}")) throw new IOException("Invalid job pointer");
                File saved = new File(new File(new File(root, "jobs"), id), "job.properties");
                if (!saved.isFile() || Files.isSymbolicLink(saved.toPath())) throw new IOException("Saved job missing");
                Properties p = read(saved);
                requireSchema(p);
                Job j = new Job(new Ticket(p.getProperty("account"), p.getProperty("language"), Long.parseLong(p.getProperty("revision")), id),
                    p.getProperty("scope"), Boolean.parseBoolean(p.getProperty("force")));
                j.cursor = p.getProperty("cursor", ""); j.state = p.getProperty("state", "PAUSED"); j.reason = p.getProperty("reason", "");
                j.scanComplete = Boolean.parseBoolean(p.getProperty("scanComplete"));
                j.wifiOnly = Boolean.parseBoolean(p.getProperty("wifiOnly", "true"));
                String minimum=p.getProperty("minimumDiscovered");
                j.minimumDiscovered=minimum==null?0:Integer.parseInt(minimum);
                if(j.minimumDiscovered<0)throw new IOException("Invalid committed inventory count");
                recount(j);
                if(minimum==null && !"CANCELLED".equals(j.state)) { j.state="INVENTORY_CHANGED";j.reason="LEGACY_CHECKPOINT_RESCAN_REQUIRED"; }
                if (("FINISHED".equals(j.state) || "FINISHED_WITH_GAPS".equals(j.state))
                    && (!j.scanComplete || j.processed != j.discovered)) {
                    j.state="INVENTORY_CHANGED";j.reason="ROW_CHECKPOINT_INCOMPLETE";
                }
                return j;
            } catch (InventoryCheckpointException e) { throw e; }
            catch (IOException | RuntimeException e) {
                // A malformed or missing task must neither erase the independent
                // active snapshot nor permanently block an explicit fresh scan.
                // Subsequent write failures still surface as real storage errors.
                throw new InventoryCheckpointException("Cannot restore saved language job", e);
            }
        }
        /** Only superseded module task files are reclaimed; active language data and audio are untouched. */
        private void pruneJobs(String keep) throws IOException {
            File jobs=new File(root,"jobs");File[] directories=jobs.listFiles();
            if(directories==null){if(jobs.exists())throw new IOException("Cannot inspect module job history");return;}
            for(File dir:directories) {
                if(dir.getName().equals(keep)||!dir.getName().matches("[a-f0-9-]{36}")||Files.isSymbolicLink(dir.toPath())||!dir.isDirectory())continue;
                File[] children=dir.listFiles();if(children==null)continue;
                boolean owned=true;
                for(File child:children) {
                    if(Files.isSymbolicLink(child.toPath())){owned=false;break;}
                    if(child.getName().equals("items")&&child.isDirectory()) {
                        File[] rows=child.listFiles();if(rows==null){owned=false;break;}
                        for(File row:rows)if(!row.isFile()||Files.isSymbolicLink(row.toPath())||!row.getName().matches("[a-f0-9]{64}\\.properties(?:\\.stage)?")){owned=false;break;}
                    }else if(!child.isFile()||!(child.getName().equals("job.properties")||child.getName().equals("job.properties.stage"))){owned=false;break;}
                }
                if(!owned)continue;
                for(File child:children) {
                    if(child.isDirectory()) {File[] rows=child.listFiles();if(rows==null)throw new IOException("Cannot reclaim module job rows");for(File row:rows)Files.delete(row.toPath());}
                    Files.delete(child.toPath());
                }
                Files.delete(dir.toPath());
            }
            syncDirectory(jobs);bytes=metadataSize(root);
        }
        private File directory(Job j) { return new File(new File(root, "jobs"), j.ticket.jobId); }
        private File rowFile(Job j, Item i) { return new File(new File(directory(j), "items"), i.key() + ".properties"); }
        synchronized void save(Job j) throws IOException {
            j.minimumDiscovered=Math.max(j.minimumDiscovered,j.discovered);
            Properties p = new Properties(); put(p, "schema", SCHEMA, "account", j.ticket.account, "language", j.ticket.language,
                "revision", j.ticket.revision, "id", j.ticket.jobId, "scope", j.scope, "force", j.force, "cursor", j.cursor,
                "state", j.state, "reason", j.reason, "scanComplete", j.scanComplete, "wifiOnly", j.wifiOnly, "minimumDiscovered", j.minimumDiscovered);
            writeCheckpoint(new File(directory(j), "job.properties"), p);
        }
        synchronized void appendPage(Job j, Page page) throws IOException {
            if (!page.complete && page.nextCursor.equals(j.cursor)) throw new IOException("Source cursor did not advance");
            for (Item i : page.items) {
                File f = rowFile(j, i);
                if (f.isFile()) {
                    // A later download phase can strengthen the same membership; a
                    // changed baseline must not silently retain earlier permission.
                    Item old = item(f);
                    boolean same = old.resourceType.equals(i.resourceType) && old.catalogId.equals(i.catalogId)
                        && old.storefront.equals(i.storefront) && old.originalTitle.equals(i.originalTitle)
                        && old.originalArtist.equals(i.originalArtist) && old.originalAlbum.equals(i.originalAlbum);
                    boolean preserve = old.preserveOriginal || i.preserveOriginal || !same;
                    boolean downloaded = old.downloaded || i.downloaded;
                    if (same && preserve == old.preserveOriginal && downloaded == old.downloaded) continue;
                    Item merged = new Item(i.sourceId, i.catalogId, i.storefront, downloaded, preserve,
                        i.originalTitle, i.originalArtist, i.originalAlbum, i.resourceType);
                    Properties updated = itemProperties(merged); put(updated, "state", "PENDING"); write(f, updated);
                    continue;
                }
                Properties p = itemProperties(i); put(p, "state", "PENDING"); write(f, p); j.discovered++;
            }
            j.cursor = page.nextCursor; j.scanComplete = page.complete; save(j);
        }
        List<File> rows(Job j) throws IOException {
            File dir=new File(directory(j),"items");
            if(!dir.exists()) {
                if(j.minimumDiscovered!=0)throw new InventoryCheckpointException("Committed inventory directory missing");
                return Collections.emptyList();
            }
            if(!dir.isDirectory())throw new InventoryCheckpointException("Inventory path is not a directory");
            File[] files=dir.listFiles((d,n)->n.matches("[a-f0-9]{64}\\.properties"));
            if(files==null)throw new InventoryCheckpointException("Cannot read committed inventory");
            if(files.length<j.minimumDiscovered)throw new InventoryCheckpointException("Committed inventory rows missing");
            Arrays.sort(files,Comparator.comparing(File::getName));return Arrays.asList(files);
        }
        Item item(File f) throws IOException {
            Item item=itemFrom(read(f));
            if(!f.getName().equals(item.key()+".properties"))throw new InventoryCheckpointException("Inventory resource identity changed");
            return item;
        }
        String rowState(File f) throws IOException { return read(f).getProperty("state", "PENDING"); }
        synchronized void mark(Job j, Item i, Outcome outcome) throws IOException { mark(j, i, outcome, null); }
        synchronized void mark(Job j, Item i, Outcome outcome, Outcome lyrics) throws IOException {
            Properties p = itemProperties(i); put(p, "state", outcome.name());
            if (lyrics != null) p.setProperty("lyricsState", lyrics.name());
            write(rowFile(j, i), p);
        }
        synchronized void resetFailures(Job j) throws IOException {
            for (File f : rows(j)) {
                Properties p = read(f); String state = p.getProperty("state", "PENDING"), lyrics = p.getProperty("lyricsState", "");
                boolean retryLyrics = !lyrics.isEmpty() && !"VERIFIED".equals(lyrics) && !"CUSTOM_PRESERVED".equals(lyrics);
                if (retryLyrics || (!"VERIFIED".equals(state) && !"SUPPORTED_RESPONSE".equals(state) && !"CUSTOM_PRESERVED".equals(state))) {
                    p.setProperty("state", "PENDING"); p.remove("lyricsState"); write(f, p);
                }
            }
            j.state = j.scanComplete ? "BUILDING" : "SCANNING"; j.reason = ""; save(j); recount(j);
        }
        synchronized void recount(Job j) throws IOException {
            List<File> committed=rows(j);
            j.discovered = j.processed = j.verified = j.responses = j.gaps = j.lyricProcessed = j.lyricAvailable = j.lyricGaps = j.failed = j.lyricFailed = 0;
            for (File f : committed) {
                Properties p = read(f); Item restored=itemFrom(p);
                if(!f.getName().equals(restored.key()+".properties"))throw new InventoryCheckpointException("Inventory resource identity changed");
                j.discovered++; String s = p.getProperty("state", "PENDING");
                if (!"PENDING".equals(s)) try { Outcome.valueOf(s); }
                catch (IllegalArgumentException badState) { throw new InventoryCheckpointException("Invalid inventory result state",badState); }
                if ("PENDING".equals(s)) continue;
                if ("FAILED".equals(s)) j.failed++;
                j.processed++; if ("VERIFIED".equals(s)) j.verified++; else if ("SUPPORTED_RESPONSE".equals(s)) j.responses++; else if (!"NOT_REQUESTED".equals(s)) j.gaps++;
                String lyrics = p.getProperty("lyricsState", "");
                if (!lyrics.isEmpty()) {
                    if ("FAILED".equals(lyrics)) j.lyricFailed++;
                    try { Outcome.valueOf(lyrics); } catch (IllegalArgumentException badState) { throw new InventoryCheckpointException("Invalid lyric result state",badState); }
                    j.lyricProcessed++; if ("VERIFIED".equals(lyrics)) j.lyricAvailable++; else j.lyricGaps++;
                }
            }
        }
        synchronized Entry activate(Job j, Item i, Result r, Guard guard) throws IOException {
            validate(j.ticket, i, r);
            if (!guard.current(j.ticket)) return null;
            Entry previous = find(j.ticket, i.resourceType, i.catalogId, r.storefront);
            if(previous!=null&&previous.acceptsItem(i))r=r.retainFailedFields(previous);
            Item retained = previous != null && previous.downloaded && !i.downloaded
                ? new Item(i.sourceId, i.catalogId, i.storefront, true, i.preserveOriginal, i.originalTitle, i.originalArtist, i.originalAlbum, i.resourceType) : i;
            Set<String> aliases = new LinkedHashSet<>();
            if (previous != null && previous.acceptsItem(i)) aliases.addAll(previous.sourceIds);
            aliases.add(i.sourceId);
            if (aliases.size() > MAX_SOURCE_ALIASES) throw new IOException("Verified source alias capacity exceeded");
            return publish(new Entry(j.ticket, retained, r, aliases), j.ticket, guard, false, null);
        }
        synchronized Entry revokeSource(Ticket ticket, String sourceId, Entry known, Guard guard) throws IOException {
            return revokeSource(ticket, sourceId, known, guard, null);
        }
        synchronized Entry revokeSource(Ticket ticket, String sourceId, Entry known, Guard guard, Listener withdrawal) throws IOException {
            if (!ticket.account.equals(known.account) || !ticket.language.equals(known.language) || !guard.current(ticket)) return null;
            Entry current = find(ticket, known.resourceType, known.catalogId, known.storefront);
            if (current == null || !current.allowsSource(sourceId)) return null;
            Set<String> aliases = new LinkedHashSet<>(current.sourceIds); aliases.remove(sourceId);
            Entry revoked = new Entry(current, aliases);
            // Stop old fast snapshots before the in-memory permission withdrawal,
            // including when the subsequent durable record replacement fails.
            SnapshotEpoch change;
            try { change = beginSnapshotChange(ticket.account, ticket.language); }
            catch(IOException | RuntimeException failure) {
                if(withdrawal != null && guard.current(ticket)) withdrawal.activated(revoked);
                throw failure;
            }
            try {
            if (withdrawal != null) {
                // Withdrawing permission is deliberately conservative: the current
                // UI must stop borrowing this source even if disk replacement fails.
                // This publishes no new metadata, and the receiver rechecks its epoch.
                if (!guard.current(ticket)) return null;
                withdrawal.activated(revoked);
            }
            return publish(revoked, ticket, guard, true, change);
            } finally { endSnapshotChange(ticket.account, ticket.language, change); }
        }
        private Entry publish(Entry e, Ticket ticket, Guard guard, boolean shrinking, SnapshotEpoch pending) throws IOException {
            File target = activeFile(e.account, e.language, e.resourceType, e.catalogId, e.storefront);
            byte[] data = encode(entryProperties(e));
            // Permission revocation only shrinks an existing module record. Permit
            // bounded temporary staging beyond the logical quota; never evict data.
            if (shrinking && data.length <= target.length()) {
                if (root.getUsableSpace() < data.length + 1024L * 1024) throw new SpaceException();
            } else checkSpace(data.length);
            ensureParent(target);
            File stage = new File(target.getParentFile(), target.getName() + ".stage");
            try {
                syncWrite(stage, data);
                if (!guard.current(ticket)) return null;
                SnapshotEpoch change = pending == null ? beginSnapshotChange(e.account, e.language) : pending;
                try {
                    if (!guard.current(ticket)) return null;
                    long old = target.length();
                    Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    bytes += data.length - old; syncDirectory(target.getParentFile()); return e;
                } finally { if (pending == null) endSnapshotChange(e.account, e.language, change); }
            } finally { if (stage.isFile()) stage.delete(); }
        }
        Map<String, Entry> load(String account, String language) {
            return load(account, language, new HashSet<>());
        }
        Map<String, Entry> load(String account, String language, Set<String> conflicts) {
            return load(account, language, conflicts, null);
        }
        Map<String, Entry> load(String account, String language, Set<String> conflicts,
                Map<String, Map<String, Entry>> sourceIndex) {
            SnapshotEpoch state = snapshotEpoch(account, language);
            long generation = state.generation.get();
            if ((generation & 1) == 0) {
                List<SnapshotRecord> saved = readSnapshot(account, language);
                if (saved != null) {
                    LoadedSnapshot loaded = new LoadedSnapshot(saved, sourceIndex != null);
                    if (state.generation.get() == generation) {
                        snapshotHits.incrementAndGet(); return loaded.finish(conflicts, sourceIndex);
                    }
                }
            }
            snapshotFallbacks.incrementAndGet();
            // Reading stable, atomically replaced files does not need the fsync
            // writer monitor. Retry under it only if a concurrent edit overlaps.
            generation = state.generation.get();
            if ((generation & 1) == 0) {
                LoadedSnapshot loaded = new LoadedSnapshot(readRecords(account, language), sourceIndex != null);
                if (state.generation.get() == generation) {
                    scheduleSnapshot(account, language, state); return loaded.finish(conflicts, sourceIndex);
                }
            }
            synchronized (this) {
                LoadedSnapshot loaded = new LoadedSnapshot(readRecords(account, language), sourceIndex != null);
                scheduleSnapshot(account, language, state); return loaded.finish(conflicts, sourceIndex);
            }
        }
        synchronized Entry find(Ticket ticket, Item item) {
            return find(ticket, item.resourceType, item.catalogId, item.storefront);
        }
        private Entry find(Ticket ticket, String resourceType, String catalog, String storefront) {
            if (!storefront.matches("[a-z]{2}")) return null;
            File f = activeFile(ticket.account, ticket.language, resourceType, catalog, storefront); if (!f.isFile()) return null;
            try {
                Properties p = read(f); requireSchema(p); Entry e = new Entry(p);
                if (!e.account.equals(ticket.account) || !e.language.equals(ticket.language) ||
                    !e.resourceType.equals(resourceType) || !e.catalogId.equals(catalog) || !e.storefront.equals(storefront) ||
                    (e.outcome != Outcome.VERIFIED && e.outcome != Outcome.SUPPORTED_RESPONSE)) return null;
                return e;
            } catch (IOException | RuntimeException damaged) { return null; }
        }
        private File activeFile(String account, String language, String resourceType, String catalog, String sf) {
            return new File(new File(new File(new File(root, "active"), account), language), digest(resourceType + "\n" + catalog + "\n" + sf + "\n" + SCHEMA) + ".properties");
        }
        private static ScheduledThreadPoolExecutor snapshotWorker() {
            ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, task -> {
                Thread thread = new Thread(task, "am-language-snapshot"); thread.setDaemon(true); return thread;
            });
            worker.setRemoveOnCancelPolicy(true); return worker;
        }
        private static final class SnapshotEpoch {
            final AtomicLong generation = new AtomicLong();
            ScheduledFuture<?> pending;
        }
        private static final class SnapshotRecord {
            final String name; final long length, modified; final Entry entry;
            SnapshotRecord(String name, long length, long modified, Entry entry) {
                this.name=name; this.length=length; this.modified=modified; this.entry=entry;
            }
        }
        private static final class LoadedSnapshot {
            final Map<String, Entry> entries = new HashMap<>();
            final Set<String> conflicts = new HashSet<>();
            final Map<String, Map<String, Entry>> sources;
            LoadedSnapshot(List<SnapshotRecord> records, boolean index) {
                sources = index ? new HashMap<>() : null;
                for (SnapshotRecord record : records) {
                    Entry entry=record.entry; if (entry==null) continue;
                    if (sources!=null) indexSources(sources,entry);
                    Entry old=entries.get(entry.identityKey());
                    if (old!=null&&!old.storefront.equals(entry.storefront)) conflicts.add(entry.identityKey());
                    else if (old==null||entry.fetchedAt>=old.fetchedAt) entries.put(entry.identityKey(),entry);
                }
            }
            Map<String,Entry> finish(Set<String> excluded,Map<String,Map<String,Entry>> sourceIndex) {
                excluded.addAll(conflicts);
                if(sourceIndex!=null)for(Map.Entry<String,Map<String,Entry>> source:sources.entrySet())
                    sourceIndex.computeIfAbsent(source.getKey(),unused->new HashMap<>()).putAll(source.getValue());
                for(String identity:excluded)entries.remove(identity); return entries;
            }
        }
        private SnapshotEpoch snapshotEpoch(String account,String language) {
            return snapshotEpochs.computeIfAbsent(account+"\n"+language,unused->new SnapshotEpoch());
        }
        private File activeDirectory(String account,String language) {
            return new File(new File(new File(root,"active"),account),language);
        }
        private List<SnapshotRecord> readRecords(String account,String language) {
            List<SnapshotRecord> records=new ArrayList<>(); File dir=activeDirectory(account,language);
            File[] files=dir.listFiles((d,n)->n.endsWith(".properties")); if(files==null)return records;
            Arrays.sort(files,Comparator.comparing(File::getName));
            for(File file:files) {
                long length=file.length(),modified=file.lastModified(); Entry entry=null;
                try {
                    if(!file.isFile()||Files.isSymbolicLink(file.toPath()))throw new IOException("Invalid language record");
                    entry=storedEntry(read(file),account,language);
                }catch(IOException|RuntimeException damaged){ /* Retain the manifest, never the damaged record. */ }
                records.add(new SnapshotRecord(file.getName(),length,modified,entry));
            }
            return records;
        }
        private static Entry storedEntry(Properties properties,String account,String language)throws IOException {
            requireSchema(properties); Entry entry=new Entry(properties);
            return account.equals(entry.account)&&language.equals(entry.language)
                &&(entry.outcome==Outcome.VERIFIED||entry.outcome==Outcome.SUPPORTED_RESPONSE)?entry:null;
        }
        private static boolean snapshotNamespace(String account,String language) {
            if(account==null||!account.matches("[a-f0-9]{64}")||language==null||language.isEmpty())return false;
            try{return language.equals(ContentLanguagePolicy.normalize(language));}
            catch(RuntimeException invalid){return false;}
        }
        private String snapshotToken(File dir)throws IOException {
            File state=new File(dir,SNAPSHOT_STATE);
            if(!state.isFile()||Files.isSymbolicLink(state.toPath())||state.length()!=32)return "";
            byte[] token=new byte[32];
            try(DataInputStream in=new DataInputStream(new FileInputStream(state))){in.readFully(token);if(in.read()!=-1)return "";}
            String value=new String(token,java.nio.charset.StandardCharsets.US_ASCII);
            return value.matches("[a-f0-9]{32}")?value:"";
        }
        private void snapshotToken(File dir,String token)throws IOException {
            File state=new File(dir,SNAPSHOT_STATE); ensureParent(state);
            if(Files.isSymbolicLink(state.toPath()))throw new IOException("Invalid snapshot state");
            long previous=state.length();
            try{syncWrite(state,token.isEmpty()?new byte[]{0}:token.getBytes(java.nio.charset.StandardCharsets.US_ASCII));}
            finally{bytes+=state.length()-previous;}
            syncDirectory(dir);
        }
        private void invalidateSnapshot(File dir)throws IOException {
            File state=new File(dir,SNAPSHOT_STATE),snapshot=new File(dir,SNAPSHOT_NAME);
            if(state.exists()) {
                if(!state.isFile()||Files.isSymbolicLink(state.toPath()))throw new IOException("Invalid snapshot state");
                boolean invalid=false;
                if(state.length()==1)try(InputStream in=new FileInputStream(state)){invalid=in.read()==0;}
                // This existing inode is durably invalid before any authoritative
                // record changes; safety does not depend on directory fsync support.
                if(!invalid)snapshotToken(dir,"");
            }
            if(snapshot.exists()) {
                if(!snapshot.isFile()||Files.isSymbolicLink(snapshot.toPath()))throw new IOException("Invalid display snapshot");
                long previous=snapshot.length(); Files.delete(snapshot.toPath()); bytes-=previous; syncDirectory(dir);
            }
        }
        private SnapshotEpoch beginSnapshotChange(String account,String language)throws IOException {
            SnapshotEpoch state=snapshotEpoch(account,language); state.generation.incrementAndGet();
            try{invalidateSnapshot(activeDirectory(account,language));return state;}
            catch(IOException|RuntimeException failure){state.generation.incrementAndGet();throw failure;}
        }
        private void endSnapshotChange(String account,String language,SnapshotEpoch state) {
            state.generation.incrementAndGet(); scheduleSnapshot(account,language,state);
        }
        private void scheduleSnapshot(String account,String language,SnapshotEpoch state) {
            if(closed||!snapshotNamespace(account,language))return;
            synchronized(state) {
                if(closed)return;
                if(state.pending!=null)state.pending.cancel(false);
                try{state.pending=snapshotWorker.schedule(()->rebuildSnapshot(account,language),750,TimeUnit.MILLISECONDS);}
                catch(RejectedExecutionException closing){ /* Closing the store never changes its records. */ }
            }
        }
        private boolean manifestMatches(File dir,List<SnapshotRecord> records) {
            File[] files=dir.listFiles((d,n)->n.endsWith(".properties"));
            if(files==null||files.length!=records.size())return false;
            Map<String,File> names=new HashMap<>();for(File file:files)names.put(file.getName(),file);
            for(SnapshotRecord record:records) {
                File file=names.remove(record.name);
                if(file==null)return false;
                try {
                    BasicFileAttributes attributes=Files.readAttributes(file.toPath(),BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                    if(!attributes.isRegularFile()||attributes.size()!=record.length
                            ||attributes.lastModifiedTime().toMillis()!=record.modified)return false;
                }catch(IOException|RuntimeException unavailable){return false;}
            }
            return names.isEmpty();
        }
        private static final class SnapshotInput extends FilterInputStream {
            long consumed;
            SnapshotInput(InputStream input){super(input);}
            private void count(long amount)throws IOException {
                if(amount>0&&(consumed+=amount)>SNAPSHOT_MAX_BYTES)throw new IOException("Oversized display snapshot");
            }
            public int read()throws IOException{int value=in.read();if(value>=0)count(1);return value;}
            public int read(byte[] bytes,int offset,int length)throws IOException{
                int count=in.read(bytes,offset,length);count(count);return count;
            }
        }
        private List<SnapshotRecord> readSnapshot(String account,String language) {
            if(!snapshotNamespace(account,language))return null;
            File dir=activeDirectory(account,language),file=new File(dir,SNAPSHOT_NAME);
            try {
                String token=snapshotToken(dir);
                if(token.isEmpty()||!file.isFile()||Files.isSymbolicLink(file.toPath())
                        ||file.length()>SNAPSHOT_MAX_BYTES)return null;
                List<SnapshotRecord> records=new ArrayList<>();
                try(SnapshotInput limited=new SnapshotInput(new BufferedInputStream(new GZIPInputStream(new BufferedInputStream(new FileInputStream(file))),64*1024));
                        DataInputStream in=new DataInputStream(limited)) {
                    if(in.readInt()!=SNAPSHOT_MAGIC||!account.equals(in.readUTF())||!language.equals(in.readUTF())
                            ||!token.equals(in.readUTF()))return null;
                    int count=in.readInt();if(count<0||count>SNAPSHOT_MAX_RECORDS)return null;
                    Set<String> names=new HashSet<>();
                    for(int n=0;n<count;n++) {
                        long start=limited.consumed;String name=in.readUTF();long length=in.readLong(),modified=in.readLong();
                        if(name.length()>255||!new File(name).getName().equals(name)||!name.endsWith(".properties")
                                ||!names.add(name)||length<0||modified<0)return null;
                        int fields=in.readInt();if(fields<0||fields>256)return null;
                        Properties properties=new Properties();
                        for(int field=0;field<fields;field++) {
                            String key=in.readUTF(),value=in.readUTF();
                            if(properties.put(key,value)!=null||limited.consumed-start>MAX_RECORD_BYTES)return null;
                        }
                        Entry entry=fields==0?null:storedEntry(properties,account,language);
                        records.add(new SnapshotRecord(name,length,modified,entry));
                    }
                    // Reading the end also verifies the gzip checksum/trailer.
                    if(in.readInt()!=SNAPSHOT_MAGIC||in.read()!=-1)return null;
                }
                return token.equals(snapshotToken(dir))&&manifestMatches(dir,records)?records:null;
            }catch(IOException|RuntimeException damaged){return null;}
        }
        /** Worker-only acceleration. It never publishes a partially restored identity index. */
        boolean rebuildSnapshot(String account,String language) {
            if(closed||!snapshotNamespace(account,language))return false;
            SnapshotEpoch state=snapshotEpoch(account,language);long generation=state.generation.get();
            if((generation&1)!=0)return false;
            File dir=activeDirectory(account,language),stage=null;
            try {
                List<SnapshotRecord> records=readRecords(account,language);
                if(records.size()>SNAPSHOT_MAX_RECORDS||!manifestMatches(dir,records)
                        ||state.generation.get()!=generation)return false;
                long size=0;
                for(SnapshotRecord record:records) {
                    if(record.length>SNAPSHOT_MAX_BYTES-size)return false; size+=record.length;
                }
                if(root.getUsableSpace()<size+1024L*1024)return false;
                String token=UUID.randomUUID().toString().replace("-","");
                stage=new File(dir,SNAPSHOT_NAME+"."+token+".stage");
                try(FileOutputStream raw=new FileOutputStream(stage);
                        GZIPOutputStream zip=new GZIPOutputStream(new BufferedOutputStream(raw));
                        DataOutputStream out=new DataOutputStream(zip)) {
                    out.writeInt(SNAPSHOT_MAGIC);out.writeUTF(account);out.writeUTF(language);out.writeUTF(token);out.writeInt(records.size());
                    long encoded=0;
                    for(SnapshotRecord record:records) {
                        out.writeUTF(record.name);out.writeLong(record.length);out.writeLong(record.modified);
                        Properties properties=record.entry==null?new Properties():entryProperties(record.entry);
                        if(properties.size()>256)throw new IOException("Too many display fields");
                        out.writeInt(properties.size());
                        for(String key:new TreeSet<>(properties.stringPropertyNames())) {
                            String value=properties.getProperty(key);encoded+=key.length()*3L+value.length()*3L+4;
                            if(encoded>SNAPSHOT_MAX_BYTES)throw new IOException("Oversized display snapshot");
                            out.writeUTF(key);out.writeUTF(value);
                        }
                    }
                    out.writeInt(SNAPSHOT_MAGIC);out.flush();zip.finish();zip.flush();raw.getFD().sync();
                }
                // Record reads, compression and the large snapshot fsync stay
                // outside the writer lock; short token publication is serialized.
                if(!manifestMatches(dir,records))return false;
                synchronized(this) {
                    if(closed||state.generation.get()!=generation
                            ||bytes+stage.length()+32>quota)return false;
                    invalidateSnapshot(dir);
                    if(!new File(dir,SNAPSHOT_STATE).exists())snapshotToken(dir,"");
                    File target=new File(dir,SNAPSHOT_NAME);long length=stage.length();
                    Files.move(stage.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    bytes+=length;syncDirectory(dir);snapshotToken(dir,token);snapshotBuilds.incrementAndGet();return true;
                }
            }catch(IOException|RuntimeException unavailable){return false;}
            finally{if(stage!=null&&stage.isFile())stage.delete();}
        }
        /** Derived files can yield quota to real records; no cached content is evicted. */
        private void discardSnapshots()throws IOException {
            File[] accounts=new File(root,"active").listFiles();if(accounts==null)return;
            for(File account:accounts) {
                if(!account.getName().matches("[a-f0-9]{64}")||!account.isDirectory()||Files.isSymbolicLink(account.toPath()))continue;
                File[] languages=account.listFiles();if(languages==null)continue;
                for(File language:languages)if(language.isDirectory()&&!Files.isSymbolicLink(language.toPath())
                        &&new File(language,SNAPSHOT_NAME).exists())invalidateSnapshot(language);
            }
        }
        private void pruneSnapshotStages() {
            File[] accounts=new File(root,"active").listFiles();if(accounts==null)return;
            for(File account:accounts) {
                if(!account.getName().matches("[a-f0-9]{64}")||!account.isDirectory()||Files.isSymbolicLink(account.toPath()))continue;
                File[] languages=account.listFiles();if(languages==null)continue;
                for(File language:languages) {
                    if(!language.isDirectory()||Files.isSymbolicLink(language.toPath()))continue;
                    File[] abandoned=language.listFiles((d,n)->n.startsWith(SNAPSHOT_NAME+".")&&n.matches("display-snapshot-v1\\.gz\\.[a-f0-9]{32}\\.stage"));
                    if(abandoned!=null)for(File stage:abandoned)if(stage.isFile()&&!Files.isSymbolicLink(stage.toPath()))stage.delete();
                }
            }
        }
        private void checkSpace(int length) throws IOException {
            // Staging needs headroom. No eviction of offline records to make a new write succeed.
            if(bytes+length>quota||root.getUsableSpace()<length+1024L*1024)discardSnapshots();
            if (bytes + length > quota || root.getUsableSpace() < length + 1024L * 1024) throw new SpaceException();
        }
        private void write(File f, Properties p) throws IOException {
            write(f, p, false);
        }
        private void writeCheckpoint(File f, Properties p) throws IOException {
            write(f, p, true);
        }
        private void write(File f, Properties p, boolean checkpoint) throws IOException {
            byte[] data = encode(p);
            if (checkpoint && data.length <= CHECKPOINT_MAX_BYTES) {
                if(bytes+data.length>quota+CHECKPOINT_RESERVE_BYTES
                        ||root.getUsableSpace()<data.length+1024L*1024)discardSnapshots();
                if (bytes + data.length > quota + CHECKPOINT_RESERVE_BYTES
                    || root.getUsableSpace() < data.length + 1024L * 1024) throw new SpaceException();
            } else checkSpace(data.length);
            ensureParent(f);
            File stage = new File(f.getParentFile(), f.getName() + ".stage");
            try {
                syncWrite(stage, data); long old = f.length();
                Files.move(stage.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                bytes += data.length - old; syncDirectory(f.getParentFile());
            } finally { if (stage.isFile()) stage.delete(); }
        }
        private static Properties read(File f) throws IOException {
            if (f.length() > MAX_RECORD_BYTES) throw new IOException("Oversized language record");
            Properties p = new Properties(); try (InputStream in = new FileInputStream(f)) { p.load(in); } return p;
        }
        private static void ensureParent(File f) throws IOException {
            File parent = f.getParentFile(); if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create language directory");
        }
        private static void syncWrite(File f, byte[] data) throws IOException {
            try (FileOutputStream out = new FileOutputStream(f)) { out.write(data); out.getFD().sync(); }
        }
        private static void syncDirectory(File dir) {
            try (FileChannel ch = FileChannel.open(dir.toPath(), StandardOpenOption.READ)) { ch.force(true); }
            catch (IOException | UnsupportedOperationException ignored) { /* Some Android filesystems reject directory channels. */ }
        }
        private static long metadataSize(File root) {
            long sum=0; File[] entries=root.listFiles();
            if(entries!=null)for(File child:entries)if(!"inventory".equals(child.getName())&&!"lyrics".equals(child.getName()))sum+=size(child);
            return sum;
        }
        private static long size(File f) {
            String name=f.getName();
            if(name.startsWith(SNAPSHOT_NAME+".")&&name.matches("display-snapshot-v1\\.gz\\.[a-f0-9]{32}\\.stage"))return 0;
            if (f.isFile()) return f.length();
            long sum = 0; File[] files = f.listFiles(); if (files != null) for (File child : files) sum += size(child); return sum;
        }
    }
    /** Worker-only. Every asynchronous boundary is guarded before checkpoint or display activation. */
    static final class Runner {
        final Store store; final Source source; final Guard guard; final Listener listener;
        Runner(Store store, Source source, Guard guard, Listener listener) {
            this.store = store; this.source = source; this.guard = guard; this.listener = listener;
        }
        void run(Job j) throws Exception {
            try {
                if (!eligible(j)) return;
                j.reason = "";
                while (!j.scanComplete && eligible(j)) {
                    j.state = "SCANNING"; store.save(j);
                    Page page = source.scan(j.scope, j.cursor, PAGE_SIZE);
                    if (!eligible(j)) return;
                    store.appendPage(j, page);
                }
                if (!eligible(j)) return;
                // A completed scan may have been paused across native library
                // changes. Recheck its source revision before absence revocation
                // or resuming any result acquisition from the saved inventory.
                source.validateInventory(j.scope,j.cursor);
                if (!eligible(j)) return;
                j.state = "BUILDING"; store.save(j);
                // One index load for the run, including native inventory items whose
                // storefront is only resolved online. Never rescan every file per row.
                Set<String> conflicts = new HashSet<>();
                Map<String, Map<String, Entry>> sourceIndex = new HashMap<>();
                Map<String, Entry> cached = store.load(j.ticket.account, j.ticket.language, conflicts, sourceIndex);
                // A force refresh bypasses every pre-run disk entry. Once a
                // result has been durably activated in this run, another proven
                // source membership may reuse that exact current Entry. Keeping
                // the object (not just its ID) rejects later alias revocations.
                Map<String,Entry> forcedThisRun=new HashMap<>();
                List<File> rows=store.rows(j);
                if ("library".equals(j.scope)) {
                    Set<String> present=new HashSet<>(),songSources=new HashSet<>();
                    for(File row:rows) {
                        if(!eligible(j))return;Item item=store.item(row);
                        present.add(item.resourceType+"\n"+item.sourceId);
                        if("songs".equals(item.resourceType))songSources.add(item.sourceId);
                    }
                    for(String qualified:new ArrayList<>(sourceIndex.keySet())) {
                        int split=qualified.indexOf('\n');String type=qualified.substring(0,split),alias=qualified.substring(split+1);
                        if(Arrays.asList("songs","albums","artists").contains(type) && (alias.startsWith("library:")||alias.startsWith("cloud:")) && !present.contains(qualified)) {
                            if(!eligible(j))return;
                            revoke(j,alias,sourceIndex.remove(qualified).values(),cached,conflicts);
                        }
                    }
                    if(!eligible(j))return;source.inventoryComplete(Collections.unmodifiableSet(songSources));
                    if(!eligible(j))return;
                }
                for (File row : rows) {
                    if (!eligible(j)) return;
                    if (!"PENDING".equals(store.rowState(row))) continue;
                    Item item = store.item(row); Result r;
                    String sourceKey=item.resourceType+"\n"+item.sourceId;
                    Map<String,Entry> previousMemberships=sourceIndex.get(sourceKey);
                    if(previousMemberships!=null) {
                        List<Entry> changed=new ArrayList<>();
                        for(Entry previous:previousMemberships.values())if(item.preserveOriginal||!previous.acceptsItem(item))changed.add(previous);
                        if(!changed.isEmpty())revoke(j,item.sourceId,changed,cached,conflicts);
                    }
                    if ("lyrics-only".equals(j.ticket.language)) r = Result.unavailable(item,j.ticket.language,Outcome.NOT_REQUESTED);
                    else if (item.preserveOriginal) r = Result.unavailable(item, j.ticket.language, Outcome.CUSTOM_PRESERVED);
                    else if (!validResourceId(item.resourceType, item.catalogId)) r = Result.unavailable(item, j.ticket.language, Outcome.UNMATCHED);
                    else {
                        Entry e = conflicts.contains(item.identityKey()) ? null : cached.get(item.identityKey());
                        if (j.force && e != forcedThisRun.get(item.identityKey())) e = null;
                        if (e != null && (!e.acceptsItem(item)
                                || (!item.storefront.isEmpty() && !item.storefront.equals(e.storefront)))) e = null;
                        try {
                            if(e!=null&&source.needsRefresh(e))e=null;
                            if (e == null) {
                                // An unsuccessful subsequent attempt must not
                                // leave an earlier result marked fresh here.
                                forcedThisRun.remove(item.identityKey());
                                r = source.fetch(item, j.ticket.language, j.force);
                            } else r = new Result(e.outcome, e.catalogId, e.storefront, e.language, e.actualLanguage,
                                e.title, e.artist, e.album, e.provenance, e.resourceType, e.displayStorefront,e.extra);
                            if (r == null) throw new IOException("Missing source outcome");
                            if (r.hasDisplay()) validate(j.ticket, item, r);
                        } catch (Exception failure) {
                            if (!eligible(j)) return;
                            r = Result.unavailable(item, j.ticket.language, source.itemFailure(item, "METADATA", failure));
                        }
                    }
                    if (!eligible(j)) return;
                    if (r.outcome == Outcome.CUSTOM_PRESERVED || r.outcome == Outcome.UNMATCHED) {
                        Map<String, Entry> affected = sourceIndex.remove(sourceKey);
                        if(affected!=null)revoke(j,item.sourceId,affected.values(),cached,conflicts);
                    }
                    if (r.hasDisplay()) {
                        // Visible readers may commit concurrently. Keep the
                        // durable merge and memory publication in the same
                        // Store order as source withdrawal; no Runtime lock
                        // is held while the Store performs disk IO.
                        synchronized (store) {
                            Entry e = store.activate(j, item, r, t -> {
                                try { return eligible(j); } catch (Exception ignored) { return false; }
                            });
                            if (e == null) return;
                            Entry previous = cached.get(e.identityKey());
                            if (previous != null && !previous.storefront.equals(e.storefront)) conflicts.add(e.identityKey());
                            if (conflicts.contains(e.identityKey())) cached.remove(e.identityKey()); else cached.put(e.identityKey(), e);
                            indexSources(sourceIndex, e);
                            if (j.force && !conflicts.contains(e.identityKey()) && !e.extra.retryable)
                                forcedThisRun.put(e.identityKey(),e);
                            if (eligible(j)) listener.activated(e);
                        }
                    }
                    if (!eligible(j)) return;
                    if (r.outcome == Outcome.WAITING_NETWORK || r.outcome == Outcome.AUTH_REQUIRED) {
                        // Remains pending: Resume must not skip an interrupted request.
                        j.state = r.outcome.name(); j.reason = r.outcome.name(); store.save(j); store.recount(j); return;
                    }
                    Outcome lyrics;
                    try { lyrics = source.afterItem(item, r, j.force); }
                    catch (Exception failure) {
                        if (!eligible(j)) return;
                        lyrics = source.itemFailure(item, "LYRICS", failure);
                    }
                    if (!eligible(j)) return;
                    if (lyrics == Outcome.WAITING_NETWORK || lyrics == Outcome.AUTH_REQUIRED) {
                        j.state = lyrics.name(); j.reason = "LYRICS_" + lyrics.name(); store.save(j); store.recount(j); return;
                    }
                    // A lyric failure never erases a successfully activated name group.
                    // Both outcomes are durable, so Retry targets only the failed row.
                    Outcome metadataStatus=r.hasDisplay()&&r.extra.retryable?Outcome.FAILED:r.outcome;
                    store.mark(j, item, metadataStatus, lyrics); j.processed++;
                    if (metadataStatus == Outcome.FAILED) j.failed++;
                    if (lyrics == Outcome.FAILED) j.lyricFailed++;
                    if (lyrics != null) { j.lyricProcessed++; if (lyrics == Outcome.VERIFIED) j.lyricAvailable++; else j.lyricGaps++; }
                    if (metadataStatus == Outcome.VERIFIED) j.verified++; else if (metadataStatus == Outcome.SUPPORTED_RESPONSE) j.responses++; else if (metadataStatus != Outcome.NOT_REQUESTED) j.gaps++;
                }
                if (!eligible(j)) return;
                store.recount(j);
                j.state = j.gaps == 0 && j.responses == 0 && j.lyricGaps == 0 ? "FINISHED" : "FINISHED_WITH_GAPS";
                j.reason = j.failed + j.lyricFailed > 0 ? "ITEM_FAILURES" : j.responses > 0 ? "FIELD_LANGUAGE_UNVERIFIED" : j.lyricGaps > 0 ? "LYRICS_PARTIAL" : ""; store.save(j);
            } catch (WaitingNetworkException e) {
                if (!eligible(j)) return;
                j.state = "WAITING_NETWORK"; j.reason = "INVENTORY_NETWORK_REQUIRED"; store.save(j); store.recount(j);
            } catch (SpaceException e) {
                j.state = "SPACE_EXHAUSTED"; j.reason = "SPACE_EXHAUSTED"; try { store.save(j); } catch (IOException ignored) {}
                throw e;
            }
        }
        private void revoke(Job job,String source,Collection<Entry> entries,Map<String,Entry> cached,Set<String> conflicts) throws Exception {
            IOException first=null;
            for(Entry known:entries) {
                if(!eligible(job))return;
                try {
                    store.revokeSource(job.ticket,source,known,t->{try{return eligible(job);}catch(Exception ignored){return false;}},revoked->{
                        if(!conflicts.contains(revoked.identityKey()))cached.put(revoked.identityKey(),revoked);
                        listener.activated(revoked);
                    });
                }catch(IOException failure){if(first==null)first=failure;}
            }
            if(first!=null)throw first;
        }
        private boolean eligible(Job j) throws Exception {
            return guard.current(j.ticket) && j.ticket.account.equals(source.accountNamespace());
        }
    }
    private static void indexSources(Map<String, Map<String, Entry>> index, Entry entry) {
        String key = entry.identityKey() + "\n" + entry.storefront;
        for (String sourceId : entry.sourceIds) index.computeIfAbsent(entry.resourceType+"\n"+sourceId, unused -> new HashMap<>()).put(key, entry);
    }
    static boolean terminal(String state) {
        return "FINISHED".equals(state) || "FINISHED_WITH_GAPS".equals(state) || "CANCELLED".equals(state);
    }
    static void validate(Ticket t, Item i, Result r) throws IOException {
        if (!r.hasDisplay() || i.preserveOriginal || !validResourceId(i.resourceType, i.catalogId) || !i.resourceType.equals(r.resourceType) || !i.catalogId.equals(r.catalogId) ||
            !t.language.equals(r.requestedLanguage) || !r.storefront.matches("[a-z]{2}") || !r.displayStorefront.matches("[a-z]{2}") ||
            (!i.storefront.isEmpty() && !i.storefront.equals(r.storefront)) || r.title.isEmpty() || r.provenance.isEmpty())
            throw new IOException("Identity or localization provenance mismatch");
        if (r.outcome == Outcome.VERIFIED && !t.language.equals(r.actualLanguage)) throw new IOException("Unverified language claim");
        if (r.outcome == Outcome.SUPPORTED_RESPONSE && !r.actualLanguage.isEmpty()) throw new IOException("Unknown field language fabricated");
    }
    private static Properties itemProperties(Item i) {
        Properties p = new Properties(); put(p, "schema", SCHEMA, "sourceId", i.sourceId, "catalog", i.catalogId,
            "resourceType", i.resourceType, "storefront", i.storefront, "downloaded", i.downloaded, "preserve", i.preserveOriginal,
            "originalTitle", i.originalTitle, "originalArtist", i.originalArtist, "originalAlbum", i.originalAlbum); return p;
    }
    private static Item itemFrom(Properties p) throws IOException {
        requireSchema(p); return new Item(p.getProperty("sourceId", ""), p.getProperty("catalog", ""), p.getProperty("storefront", ""),
            Boolean.parseBoolean(p.getProperty("downloaded")), Boolean.parseBoolean(p.getProperty("preserve")),
            p.getProperty("originalTitle", ""), p.getProperty("originalArtist", ""), p.getProperty("originalAlbum", ""), p.getProperty("resourceType", "songs"));
    }
    private static Properties entryProperties(Entry e) {
        Properties p = new Properties(); put(p, "schema", SCHEMA, "account", e.account, "language", e.language, "catalog", e.catalogId,
            "resourceType", e.resourceType, "storefront", e.storefront, "displayStorefront", e.displayStorefront, "title", e.title, "artist", e.artist, "album", e.album, "actualLanguage", e.actualLanguage,
            "provenance", e.provenance, "outcome", e.outcome, "downloaded", e.downloaded, "fetchedAt", e.fetchedAt,
            "originalTitle", e.originalTitle, "originalArtist", e.originalArtist, "originalAlbum", e.originalAlbum);
        e.extra.write(p);
        p.setProperty("sourceCount", Integer.toString(e.sourceIds.size()));
        int index = 0; for (String source : e.sourceIds) p.setProperty("source." + index++, source);
        return p;
    }
    private static void requireSchema(Properties p) throws IOException {
        if (!Integer.toString(SCHEMA).equals(p.getProperty("schema"))) throw new IOException("Unknown language schema");
    }
    private static void put(Properties p, Object... pairs) {
        for (int n = 0; n < pairs.length; n += 2) p.setProperty(pairs[n].toString(), pairs[n + 1].toString());
    }
    private static byte[] encode(Properties p) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); p.store(out, "AM Enhancer display data");
        if (out.size() > MAX_RECORD_BYTES) throw new IOException("Oversized language record");
        return out.toByteArray();
    }
    static String digest(String input) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(); for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 255)); return out.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    static String identityKey(String resourceType, String catalogId) { return "songs".equals(resourceType) ? catalogId : type(resourceType) + ":" + catalogId; }
    static boolean validResourceId(String resourceType, String id) {
        if (id == null) return false;
        return "playlists".equals(resourceType) ? PLAYLIST_CATALOG_ID.matcher(id).matches()
            : Arrays.asList("songs", "albums", "artists").contains(resourceType) && NUMERIC_CATALOG_ID.matcher(id).matches();
    }
    static boolean validScope(String scope) {
        if (scope == null) return false;
        if (Arrays.asList("library", "downloads", "cloud", "cache").contains(scope)) return true;
        String[] parts=scope.split(":",-1);if(parts.length!=3||!"selected".equals(parts[0]))return false;
        if(parts[1].startsWith("library-"))return Arrays.asList("library-songs","library-albums","library-artists","library-playlists").contains(parts[1])
            && parts[2].matches("[A-Za-z0-9][A-Za-z0-9._-]{0,191}");
        return validResourceId(parts[1],parts[2]);
    }
    private static String type(String value) {
        if (!Arrays.asList("songs", "albums", "artists", "playlists").contains(value)) throw new IllegalArgumentException("Unsupported display resource type");
        return value;
    }
    private static String bounded(String s, int max) {
        if (s == null) return "";
        if (s.length() > max || s.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid display data"); return s;
    }
    private ContentLanguageCache() {}
}
