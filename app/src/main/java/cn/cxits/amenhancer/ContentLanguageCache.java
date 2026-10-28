package cn.cxits.amenhancer;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Module-owned display data. Never writes Apple's database, audio, authorization or original TTML. */
final class ContentLanguageCache {
    static final int SCHEMA = 1, PAGE_SIZE = 100;
    private static final int MAX_RECORD_BYTES = 256 * 1024, MAX_SOURCE_ALIASES = 128;
    static final long DEFAULT_LIMIT = 64L * 1024 * 1024;
    enum Outcome { VERIFIED, SUPPORTED_RESPONSE, FALLBACK, OFFICIAL_UNAVAILABLE, UNMATCHED,
        CUSTOM_PRESERVED, WAITING_NETWORK, AUTH_REQUIRED, FAILED }
    interface Source {
        String accountNamespace() throws Exception;
        Page scan(String scope, String cursor, int limit) throws Exception;
        Result fetch(Item item, String language, boolean force) throws Exception;
    }
    interface Guard { boolean current(Ticket ticket); }
    interface Listener { void activated(Entry entry); }
    static final class Item {
        final String sourceId, catalogId, storefront, originalTitle, originalArtist, originalAlbum;
        final boolean downloaded, preserveOriginal;
        Item(String sourceId, String catalogId, String storefront, boolean downloaded, boolean preserveOriginal) {
            this(sourceId, catalogId, storefront, downloaded, preserveOriginal, "", "", "");
        }
        Item(String sourceId, String catalogId, String storefront, boolean downloaded, boolean preserveOriginal,
             String originalTitle, String originalArtist, String originalAlbum) {
            this.originalTitle = bounded(originalTitle, 4096); this.originalArtist = bounded(originalArtist, 4096);
            this.originalAlbum = bounded(originalAlbum, 4096);
            this.sourceId = bounded(sourceId, 1024); this.catalogId = bounded(catalogId, 128);
            this.storefront = bounded(storefront, 16); this.downloaded = downloaded; this.preserveOriginal = preserveOriginal;
            if (this.sourceId.isEmpty()) throw new IllegalArgumentException("Missing source identity");
        }
        String key() { return digest(sourceId + "\n" + catalogId); }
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
    static final class Result {
        final Outcome outcome;
        final String catalogId, storefront, requestedLanguage, actualLanguage, title, artist, album, provenance;
        Result(Outcome outcome, String catalogId, String storefront, String requestedLanguage,
               String actualLanguage, String title, String artist, String album, String provenance) {
            this.outcome = Objects.requireNonNull(outcome); this.catalogId = bounded(catalogId, 128);
            this.storefront = bounded(storefront, 16); this.requestedLanguage = bounded(requestedLanguage, 64);
            this.actualLanguage = bounded(actualLanguage, 64); this.title = bounded(title, 4096);
            this.artist = bounded(artist, 4096); this.album = bounded(album, 4096); this.provenance = bounded(provenance, 128);
        }
        static Result unavailable(Item item, String language, Outcome outcome) {
            return new Result(outcome, item.catalogId, item.storefront, language, "", "", "", "", "");
        }
        boolean hasDisplay() { return outcome == Outcome.VERIFIED || outcome == Outcome.SUPPORTED_RESPONSE; }
    }
    static final class Ticket {
        final String account, language, jobId;
        final long revision;
        Ticket(String account, String language, long revision, String jobId) {
            if (account == null || !account.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Hashed namespace required");
            this.account = account; this.language = ContentLanguagePolicy.normalize(language);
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
        volatile int discovered, processed, verified, responses, gaps;
        Job(Ticket ticket, String scope, boolean force) { this.ticket = ticket; this.scope = scope; this.force = force; }
    }
    static final class Entry {
        final String account, language, catalogId, storefront, title, artist, album, actualLanguage, provenance;
        final String originalTitle, originalArtist, originalAlbum;
        final Set<String> sourceIds;
        final Outcome outcome;
        final boolean downloaded;
        final long fetchedAt;
        Entry(Ticket ticket, Item item, Result value) {
            this(ticket, item, value, Collections.singleton(item.sourceId));
        }
        Entry(Ticket ticket, Item item, Result value, Set<String> aliases) {
            sourceIds = Collections.unmodifiableSet(new LinkedHashSet<>(aliases));
            account = ticket.account; language = ticket.language; catalogId = item.catalogId; storefront = value.storefront;
            title = value.title; artist = value.artist; album = value.album; actualLanguage = value.actualLanguage;
            provenance = value.provenance; outcome = value.outcome; downloaded = item.downloaded; fetchedAt = System.currentTimeMillis();
            originalTitle = item.originalTitle; originalArtist = item.originalArtist; originalAlbum = item.originalAlbum;
        }
        Entry(Entry previous, Set<String> aliases) {
            account = previous.account; language = previous.language; catalogId = previous.catalogId; storefront = previous.storefront;
            title = previous.title; artist = previous.artist; album = previous.album; actualLanguage = previous.actualLanguage;
            provenance = previous.provenance; outcome = previous.outcome; downloaded = previous.downloaded; fetchedAt = previous.fetchedAt;
            originalTitle = previous.originalTitle; originalArtist = previous.originalArtist; originalAlbum = previous.originalAlbum;
            sourceIds = Collections.unmodifiableSet(new LinkedHashSet<>(aliases));
        }
        Entry(Properties p) {
            account = p.getProperty("account", ""); language = p.getProperty("language", ""); catalogId = p.getProperty("catalog", "");
            storefront = p.getProperty("storefront", ""); title = p.getProperty("title", ""); artist = p.getProperty("artist", "");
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
        boolean allowsSource(String sourceId) { return sourceId != null && sourceIds.contains(sourceId); }
        boolean acceptsOriginal(String name, String original) {
            String baseline = "title".equals(name) ? originalTitle : "artist".equals(name) ? originalArtist : "album".equals(name) ? originalAlbum : "";
            return !baseline.isEmpty() && baseline.equals(original);
        }
        boolean acceptsItem(Item item) {
            // Reusing an official result must not turn a newly edited host tag into
            // the trusted baseline for that result. Empty titles cannot establish identity.
            return !originalTitle.isEmpty() && originalTitle.equals(item.originalTitle)
                && originalArtist.equals(item.originalArtist) && originalAlbum.equals(item.originalAlbum);
        }
        String field(String name, String original) {
            String value = "title".equals(name) ? title : "artist".equals(name) ? artist : "album".equals(name) ? album : "";
            return value.isEmpty() ? original : value;
        }
    }
    static final class SpaceException extends IOException {
        SpaceException() { super("Language storage full; existing offline records retained"); }
    }
    /** One writer per host installation. Atomic record replacement also keeps field groups consistent. */
    static final class Store implements Closeable {
        private final File root;
        private final long quota;
        private final RandomAccessFile lockFile;
        private final FileLock lock;
        private volatile long bytes;
        Store(File root, long quota) throws IOException {
            this.root = root; this.quota = quota;
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create language storage");
            lockFile = new RandomAccessFile(new File(root, "writer.lock"), "rw");
            FileLock candidate;
            try { candidate = lockFile.getChannel().tryLock(); }
            catch (RuntimeException e) { lockFile.close(); throw new IOException("Language store already in use"); }
            if (candidate == null) { lockFile.close(); throw new IOException("Language store already in use"); }
            lock = candidate; bytes = size(root);
        }
        public void close() throws IOException { try { lock.release(); } finally { lockFile.close(); } }
        long bytes() { return bytes; }
        long quota() { return quota; }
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
            syncDirectory(root); bytes = size(root); return value;
        }
        synchronized Job begin(String account, String language, long revision, String scope, boolean force) throws IOException {
            if (!Arrays.asList("library", "downloads", "known", "selected").contains(scope)) throw new IllegalArgumentException("Unknown scope");
            Job old = current();
            if (old != null && !terminal(old.state)) { old.state = "CANCELLED"; old.reason = "superseded"; save(old); }
            Job job = new Job(new Ticket(account, language, revision, UUID.randomUUID().toString()), scope, force);
            save(job); Properties p = new Properties(); p.setProperty("id", job.ticket.jobId); write(new File(root, "current.properties"), p);
            return job;
        }
        synchronized Job current() throws IOException {
            File f = new File(root, "current.properties"); if (!f.isFile()) return null;
            String id = read(f).getProperty("id", "");
            if (!id.matches("[a-f0-9-]{36}")) throw new IOException("Invalid job pointer");
            Properties p = read(new File(new File(new File(root, "jobs"), id), "job.properties"));
            try {
                requireSchema(p);
                Job j = new Job(new Ticket(p.getProperty("account"), p.getProperty("language"), Long.parseLong(p.getProperty("revision")), id),
                    p.getProperty("scope"), Boolean.parseBoolean(p.getProperty("force")));
                j.cursor = p.getProperty("cursor", ""); j.state = p.getProperty("state", "PAUSED"); j.reason = p.getProperty("reason", "");
                j.scanComplete = Boolean.parseBoolean(p.getProperty("scanComplete"));
                j.wifiOnly = Boolean.parseBoolean(p.getProperty("wifiOnly", "true")); recount(j); return j;
            } catch (RuntimeException e) { throw new IOException("Invalid saved language job", e); }
        }
        private File directory(Job j) { return new File(new File(root, "jobs"), j.ticket.jobId); }
        private File rowFile(Job j, Item i) { return new File(new File(directory(j), "items"), i.key() + ".properties"); }
        synchronized void save(Job j) throws IOException {
            Properties p = new Properties(); put(p, "schema", SCHEMA, "account", j.ticket.account, "language", j.ticket.language,
                "revision", j.ticket.revision, "id", j.ticket.jobId, "scope", j.scope, "force", j.force, "cursor", j.cursor,
                "state", j.state, "reason", j.reason, "scanComplete", j.scanComplete, "wifiOnly", j.wifiOnly);
            write(new File(directory(j), "job.properties"), p);
        }
        synchronized void appendPage(Job j, Page page) throws IOException {
            if (!page.complete && page.nextCursor.equals(j.cursor)) throw new IOException("Source cursor did not advance");
            for (Item i : page.items) {
                File f = rowFile(j, i);
                if (f.isFile()) continue; // Replay after a crash before committing the cursor is idempotent.
                Properties p = itemProperties(i); put(p, "state", "PENDING"); write(f, p); j.discovered++;
            }
            j.cursor = page.nextCursor; j.scanComplete = page.complete; save(j);
        }
        List<File> rows(Job j) {
            File[] files = new File(directory(j), "items").listFiles((d, n) -> n.endsWith(".properties"));
            if (files == null) return Collections.emptyList();
            Arrays.sort(files, Comparator.comparing(File::getName)); return Arrays.asList(files);
        }
        Item item(File f) throws IOException { return itemFrom(read(f)); }
        String rowState(File f) throws IOException { return read(f).getProperty("state", "PENDING"); }
        synchronized void mark(Job j, Item i, Outcome outcome) throws IOException {
            Properties p = itemProperties(i); put(p, "state", outcome.name()); write(rowFile(j, i), p);
        }
        synchronized void resetFailures(Job j) throws IOException {
            for (File f : rows(j)) {
                String state = rowState(f);
                if (!"VERIFIED".equals(state) && !"SUPPORTED_RESPONSE".equals(state) && !"CUSTOM_PRESERVED".equals(state)) {
                    Properties p = read(f); p.setProperty("state", "PENDING"); write(f, p);
                }
            }
            j.state = j.scanComplete ? "BUILDING" : "SCANNING"; j.reason = ""; save(j); recount(j);
        }
        synchronized void recount(Job j) throws IOException {
            j.discovered = j.processed = j.verified = j.responses = j.gaps = 0;
            for (File f : rows(j)) {
                j.discovered++; String s = rowState(f); if ("PENDING".equals(s)) continue;
                j.processed++; if ("VERIFIED".equals(s)) j.verified++; else if ("SUPPORTED_RESPONSE".equals(s)) j.responses++; else j.gaps++;
            }
        }
        synchronized Entry activate(Job j, Item i, Result r, Guard guard) throws IOException {
            validate(j.ticket, i, r);
            if (!guard.current(j.ticket)) return null;
            Entry previous = find(j.ticket, i.catalogId, r.storefront);
            Item retained = previous != null && previous.downloaded && !i.downloaded
                ? new Item(i.sourceId, i.catalogId, i.storefront, true, i.preserveOriginal, i.originalTitle, i.originalArtist, i.originalAlbum) : i;
            Set<String> aliases = new LinkedHashSet<>();
            if (previous != null && previous.acceptsItem(i)) aliases.addAll(previous.sourceIds);
            aliases.add(i.sourceId);
            if (aliases.size() > MAX_SOURCE_ALIASES) throw new IOException("Verified source alias capacity exceeded");
            return publish(new Entry(j.ticket, retained, r, aliases), j.ticket, guard, false);
        }
        synchronized Entry revokeSource(Ticket ticket, String sourceId, Entry known, Guard guard) throws IOException {
            return revokeSource(ticket, sourceId, known, guard, null);
        }
        synchronized Entry revokeSource(Ticket ticket, String sourceId, Entry known, Guard guard, Listener withdrawal) throws IOException {
            if (!ticket.account.equals(known.account) || !ticket.language.equals(known.language) || !guard.current(ticket)) return null;
            Entry current = find(ticket, known.catalogId, known.storefront);
            if (current == null || !current.allowsSource(sourceId)) return null;
            Set<String> aliases = new LinkedHashSet<>(current.sourceIds); aliases.remove(sourceId);
            Entry revoked = new Entry(current, aliases);
            if (withdrawal != null) {
                // Withdrawing permission is deliberately conservative: the current
                // UI must stop borrowing this source even if disk replacement fails.
                // This publishes no new metadata, and the receiver rechecks its epoch.
                if (!guard.current(ticket)) return null;
                withdrawal.activated(revoked);
            }
            return publish(revoked, ticket, guard, true);
        }
        private Entry publish(Entry e, Ticket ticket, Guard guard, boolean shrinking) throws IOException {
            File target = activeFile(e.account, e.language, e.catalogId, e.storefront);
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
                long old = target.length();
                Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                bytes += data.length - old; syncDirectory(target.getParentFile()); return e;
            } finally { if (stage.isFile()) stage.delete(); }
        }
        synchronized Map<String, Entry> load(String account, String language) {
            return load(account, language, new HashSet<>());
        }
        synchronized Map<String, Entry> load(String account, String language, Set<String> conflicts) {
            return load(account, language, conflicts, null);
        }
        synchronized Map<String, Entry> load(String account, String language, Set<String> conflicts,
                Map<String, Map<String, Entry>> sourceIndex) {
            Map<String, Entry> out = new HashMap<>();
            File dir = new File(new File(new File(root, "active"), account), language);
            File[] files = dir.listFiles((d, n) -> n.endsWith(".properties")); if (files == null) return out;
            for (File f : files) try {
                Properties p = read(f); requireSchema(p); Entry e = new Entry(p);
                if (!account.equals(e.account) || !language.equals(e.language) ||
                    (e.outcome != Outcome.VERIFIED && e.outcome != Outcome.SUPPORTED_RESPONSE)) continue;
                if (sourceIndex != null) indexSources(sourceIndex, e);
                Entry old = out.get(e.catalogId);
                if (old != null && !old.storefront.equals(e.storefront)) conflicts.add(e.catalogId);
                else if (old == null || e.fetchedAt >= old.fetchedAt) out.put(e.catalogId, e);
            } catch (IOException | RuntimeException damaged) { /* Never project corrupt data. */ }
            for (String id : conflicts) out.remove(id); return out;
        }
        synchronized Entry find(Ticket ticket, Item item) {
            return find(ticket, item.catalogId, item.storefront);
        }
        private Entry find(Ticket ticket, String catalog, String storefront) {
            if (!storefront.matches("[a-z]{2}")) return null;
            File f = activeFile(ticket.account, ticket.language, catalog, storefront); if (!f.isFile()) return null;
            try {
                Properties p = read(f); requireSchema(p); Entry e = new Entry(p);
                if (!e.account.equals(ticket.account) || !e.language.equals(ticket.language) ||
                    !e.catalogId.equals(catalog) || !e.storefront.equals(storefront) ||
                    (e.outcome != Outcome.VERIFIED && e.outcome != Outcome.SUPPORTED_RESPONSE)) return null;
                return e;
            } catch (IOException | RuntimeException damaged) { return null; }
        }
        private File activeFile(String account, String language, String catalog, String sf) {
            return new File(new File(new File(new File(root, "active"), account), language), digest("songs\n" + catalog + "\n" + sf + "\n" + SCHEMA) + ".properties");
        }
        private void checkSpace(int length) throws IOException {
            // Staging needs headroom. No eviction of offline records to make a new write succeed.
            if (bytes + length > quota || root.getUsableSpace() < length + 1024L * 1024) throw new SpaceException();
        }
        private void write(File f, Properties p) throws IOException {
            byte[] data = encode(p); checkSpace(data.length); ensureParent(f);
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
        private static long size(File f) {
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
                j.state = "BUILDING"; store.save(j);
                // One index load for the run, including native inventory items whose
                // storefront is only resolved online. Never rescan every file per row.
                Set<String> conflicts = new HashSet<>();
                Map<String, Map<String, Entry>> sourceIndex = new HashMap<>();
                Map<String, Entry> cached = store.load(j.ticket.account, j.ticket.language, conflicts, sourceIndex);
                for (File row : store.rows(j)) {
                    if (!eligible(j)) return;
                    if (!"PENDING".equals(store.rowState(row))) continue;
                    Item item = store.item(row); Result r;
                    if (item.preserveOriginal) r = Result.unavailable(item, j.ticket.language, Outcome.CUSTOM_PRESERVED);
                    else if (!item.catalogId.matches("[0-9]+")) r = Result.unavailable(item, j.ticket.language, Outcome.UNMATCHED);
                    else {
                        Entry e = j.force || conflicts.contains(item.catalogId) ? null : cached.get(item.catalogId);
                        if (e != null && (!e.acceptsItem(item)
                                || (!item.storefront.isEmpty() && !item.storefront.equals(e.storefront)))) e = null;
                        r = e == null ? source.fetch(item, j.ticket.language, j.force) : new Result(e.outcome, e.catalogId,
                            e.storefront, e.language, e.actualLanguage, e.title, e.artist, e.album, e.provenance);
                    }
                    if (!eligible(j)) return;
                    if (r == null) throw new IOException("Missing source outcome");
                    if (r.outcome == Outcome.CUSTOM_PRESERVED || r.outcome == Outcome.UNMATCHED) {
                        Map<String, Entry> affected = sourceIndex.remove(item.sourceId);
                        IOException persistenceFailure = null;
                        if (affected != null) for (Entry known : affected.values()) {
                            if (!eligible(j)) return;
                            try {
                                store.revokeSource(j.ticket, item.sourceId, known, t -> {
                                    try { return eligible(j); } catch (Exception ignored) { return false; }
                                }, revoked -> {
                                    if (!conflicts.contains(revoked.catalogId)) cached.put(revoked.catalogId, revoked);
                                    listener.activated(revoked);
                                });
                            } catch (IOException failed) {
                                // Still withdraw this source from other known catalog
                                // associations; one failed write must not leave them live.
                                if (persistenceFailure == null) persistenceFailure = failed;
                            }
                        }
                        if (persistenceFailure != null) throw persistenceFailure;
                    }
                    if (r.hasDisplay()) {
                        Entry e = store.activate(j, item, r, t -> {
                            try { return eligible(j); } catch (Exception ignored) { return false; }
                        });
                        if (e == null) return;
                        Entry previous = cached.get(e.catalogId);
                        if (previous != null && !previous.storefront.equals(e.storefront)) conflicts.add(e.catalogId);
                        if (conflicts.contains(e.catalogId)) cached.remove(e.catalogId); else cached.put(e.catalogId, e);
                        indexSources(sourceIndex, e);
                        if (eligible(j)) listener.activated(e);
                    }
                    if (!eligible(j)) return;
                    if (r.outcome == Outcome.WAITING_NETWORK || r.outcome == Outcome.AUTH_REQUIRED) {
                        // Remains pending: Resume must not skip an interrupted request.
                        j.state = r.outcome.name(); j.reason = r.outcome.name(); store.save(j); store.recount(j); return;
                    }
                    store.mark(j, item, r.outcome); j.processed++;
                    if (r.outcome == Outcome.VERIFIED) j.verified++; else if (r.outcome == Outcome.SUPPORTED_RESPONSE) j.responses++; else j.gaps++;
                }
                if (!eligible(j)) return;
                store.recount(j);
                j.state = j.gaps == 0 && j.responses == 0 ? "FINISHED" : "FINISHED_WITH_GAPS";
                j.reason = j.responses > 0 ? "FIELD_LANGUAGE_UNVERIFIED" : ""; store.save(j);
            } catch (SpaceException e) {
                j.state = "SPACE_EXHAUSTED"; j.reason = "SPACE_EXHAUSTED"; try { store.save(j); } catch (IOException ignored) {}
                throw e;
            }
        }
        private boolean eligible(Job j) throws Exception {
            return guard.current(j.ticket) && j.ticket.account.equals(source.accountNamespace());
        }
    }
    private static void indexSources(Map<String, Map<String, Entry>> index, Entry entry) {
        String key = entry.catalogId + "\n" + entry.storefront;
        for (String sourceId : entry.sourceIds) index.computeIfAbsent(sourceId, unused -> new HashMap<>()).put(key, entry);
    }
    static boolean terminal(String state) {
        return "FINISHED".equals(state) || "FINISHED_WITH_GAPS".equals(state) || "CANCELLED".equals(state);
    }
    static void validate(Ticket t, Item i, Result r) throws IOException {
        if (!r.hasDisplay() || i.preserveOriginal || !i.catalogId.matches("[0-9]+") || !i.catalogId.equals(r.catalogId) ||
            !t.language.equals(r.requestedLanguage) || !r.storefront.matches("[a-z]{2}") ||
            (!i.storefront.isEmpty() && !i.storefront.equals(r.storefront)) || r.title.isEmpty() || r.provenance.isEmpty())
            throw new IOException("Identity or localization provenance mismatch");
        if (r.outcome == Outcome.VERIFIED && !t.language.equals(r.actualLanguage)) throw new IOException("Unverified language claim");
        if (r.outcome == Outcome.SUPPORTED_RESPONSE && !r.actualLanguage.isEmpty()) throw new IOException("Unknown field language fabricated");
    }
    private static Properties itemProperties(Item i) {
        Properties p = new Properties(); put(p, "schema", SCHEMA, "sourceId", i.sourceId, "catalog", i.catalogId,
            "storefront", i.storefront, "downloaded", i.downloaded, "preserve", i.preserveOriginal,
            "originalTitle", i.originalTitle, "originalArtist", i.originalArtist, "originalAlbum", i.originalAlbum); return p;
    }
    private static Item itemFrom(Properties p) throws IOException {
        requireSchema(p); return new Item(p.getProperty("sourceId", ""), p.getProperty("catalog", ""), p.getProperty("storefront", ""),
            Boolean.parseBoolean(p.getProperty("downloaded")), Boolean.parseBoolean(p.getProperty("preserve")),
            p.getProperty("originalTitle", ""), p.getProperty("originalArtist", ""), p.getProperty("originalAlbum", ""));
    }
    private static Properties entryProperties(Entry e) {
        Properties p = new Properties(); put(p, "schema", SCHEMA, "account", e.account, "language", e.language, "catalog", e.catalogId,
            "storefront", e.storefront, "title", e.title, "artist", e.artist, "album", e.album, "actualLanguage", e.actualLanguage,
            "provenance", e.provenance, "outcome", e.outcome, "downloaded", e.downloaded, "fetchedAt", e.fetchedAt,
            "originalTitle", e.originalTitle, "originalArtist", e.originalArtist, "originalAlbum", e.originalAlbum);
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
    private static String bounded(String s, int max) {
        if (s == null) return "";
        if (s.length() > max || s.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid display data"); return s;
    }
    private ContentLanguageCache() {}
}
