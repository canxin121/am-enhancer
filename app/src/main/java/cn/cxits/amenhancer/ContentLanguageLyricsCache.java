package cn.cxits.amenhancer;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Module-owned exact lyric documents, committed as one checksum-protected identity group. */
final class ContentLanguageLyricsCache {
    static final int MAX_DOCUMENT_BYTES = 2 * 1024 * 1024;
    static final long DEFAULT_LIMIT = 64L * 1024 * 1024;
    private static final int MAX_GROUP = 2 * MAX_DOCUMENT_BYTES + 64 * 1024, MAGIC = 0x414d4c59, SCHEMA = 1;
    interface Guard { boolean current(); }
    static final class Record {
        final String account, selection, sourceId, catalogId, storefront, title, artist, album;
        final String ttml, localizations, lyricsId, translation, script, pronunciation, pronunciationScript;
        final String translationStatus, scriptStatus, pronunciationStatus;
        final boolean downloaded;
        final long fetchedAt;
        Record(String account, String selection, ContentLanguageCache.Item item, String storefront,
               String ttml, String localizations, String lyricsId, String translation, String script, String pronunciation,
               String pronunciationScript, String translationStatus, String scriptStatus, String pronunciationStatus) {
            this(account, selection, item.sourceId, item.catalogId, storefront, item.originalTitle, item.originalArtist,
                item.originalAlbum, ttml, localizations, lyricsId, translation, script, pronunciation, pronunciationScript,
                translationStatus, scriptStatus, pronunciationStatus, item.downloaded, System.currentTimeMillis());
            if (item.preserveOriginal) throw new IllegalArgumentException("Custom lyrics preserved");
        }
        private Record(String account, String selection, String sourceId, String catalogId, String storefront,
                       String title, String artist, String album, String ttml, String localizations, String lyricsId, String translation,
                       String script, String pronunciation, String pronunciationScript, String translationStatus,
                       String scriptStatus, String pronunciationStatus, boolean downloaded, long fetchedAt) {
            if (!hex(account) || !hex(selection) || sourceId == null || sourceId.isEmpty() || sourceId.length() > 1024
                    || catalogId == null || !catalogId.matches("[1-9][0-9]{0,19}") || storefront == null || !storefront.matches("[a-z]{2}"))
                throw new IllegalArgumentException("Invalid lyric identity");
            this.account = account; this.selection = selection; this.sourceId = sourceId; this.catalogId = catalogId;
            this.storefront = storefront; this.title = safe(title, 4096); this.artist = safe(artist, 4096); this.album = safe(album, 4096);
            this.ttml = document(ttml, false); this.localizations = document(localizations, true);
            this.lyricsId = safe(lyricsId, 256); this.translation = safe(translation, 80); this.script = safe(script, 80); this.pronunciation = safe(pronunciation, 80);
            this.pronunciationScript = safe(pronunciationScript, 80);
            this.translationStatus = status(translationStatus); this.scriptStatus = status(scriptStatus); this.pronunciationStatus = status(pronunciationStatus);
            this.downloaded = downloaded; this.fetchedAt = fetchedAt;
        }
        String key() { return ContentLanguageCache.digest(sourceId + "\n" + catalogId + "\n" + storefront); }
        boolean accepts(ContentLanguageCache.Item item) {
            return !item.preserveOriginal && sourceId.equals(item.sourceId) && catalogId.equals(item.catalogId)
                && (item.storefront.isEmpty() || storefront.equals(item.storefront)) && !title.isEmpty()
                && title.equals(item.originalTitle) && artist.equals(item.originalArtist) && album.equals(item.originalAlbum);
        }
        boolean sameIdentity(Record other) {
            return account.equals(other.account) && selection.equals(other.selection) && sourceId.equals(other.sourceId)
                && catalogId.equals(other.catalogId) && storefront.equals(other.storefront);
        }
        Record pinned() {
            return downloaded ? this : new Record(account, selection, sourceId, catalogId, storefront, title, artist, album,
                ttml, localizations, lyricsId, translation, script, pronunciation, pronunciationScript, translationStatus,
                scriptStatus, pronunciationStatus, true, fetchedAt);
        }
    }
    /** Persistent cache failures are fatal to the job, unlike resource acquisition failures. */
    static final class StorageException extends IOException {
        StorageException(String message){super(message);}
        StorageException(IOException cause){super("Lyric cache storage operation failed",cause);}
    }
    private static IOException storageFailure(IOException failure){
        return failure instanceof CancelledException || failure instanceof SpaceException || failure instanceof StorageException
            ? failure : new StorageException(failure);
    }
    static final class SpaceException extends IOException { SpaceException() { super("Lyric cache full; retained offline data not evicted"); } }
    static final class CancelledException extends IOException {
        final ClearResult clearing;
        CancelledException(){this(null);}
        CancelledException(ClearResult result){super("Lyric generation changed");clearing=result;}
    }
    static final class ClearResult {
        final long removedFiles,removedBytes,remainingFiles,remainingBytes;
        ClearResult(long removedFiles,long removedBytes,long remainingFiles,long remainingBytes){
            this.removedFiles=removedFiles;this.removedBytes=removedBytes;this.remainingFiles=remainingFiles;this.remainingBytes=remainingBytes;
        }
    }
    static final class ClearException extends IOException {
        final ClearResult result;
        ClearException(ClearResult result,IOException cause){super("Lyric namespace only partially cleared",cause);this.result=result;}
    }
    static final class Reference {
        final String account, selection, sourceId, catalogId, storefront, title, artist, album;
        final boolean downloaded;
        Reference(Record r) {
            account=r.account;selection=r.selection;sourceId=r.sourceId;catalogId=r.catalogId;storefront=r.storefront;
            title=r.title;artist=r.artist;album=r.album;downloaded=r.downloaded;
        }
        String identity(){return sourceId+"\n"+catalogId;}
        String key(){return ContentLanguageCache.digest(sourceId+"\n"+catalogId+"\n"+storefront);}
        boolean accepts(ContentLanguageCache.Item i){
            return !i.preserveOriginal&&sourceId.equals(i.sourceId)&&catalogId.equals(i.catalogId)
                &&(i.storefront.isEmpty()||storefront.equals(i.storefront))&&!title.isEmpty()
                &&title.equals(i.originalTitle)&&artist.equals(i.originalArtist)&&album.equals(i.originalAlbum);
        }
    }
    static final class Store implements Closeable {
        private final File root;
        private final long quota;
        private final RandomAccessFile owner;
        private final FileLock lock;
        private volatile long bytes;
        private volatile int corruptRecords;
        Store(File root, long quota) throws IOException {
            this(root,quota,true);
        }
        Store(File root,long quota,boolean recoverStages)throws IOException {
            if (quota < 1) throw new IllegalArgumentException("Invalid lyric quota");
            this.root = root; this.quota = quota;
            if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create lyric cache");
            owner = new RandomAccessFile(new File(root, "writer.lock"), "rw");
            FileLock obtained;
            try { obtained = owner.getChannel().tryLock(); } catch (RuntimeException | IOException e) { owner.close(); throw e; }
            if (obtained == null) { owner.close(); throw new IOException("Lyric writer already owned"); }
            lock = obtained;
            try { if(recoverStages)discardStages(root); bytes = total(root); }
            catch (IOException | RuntimeException failure) { try { lock.release(); } finally { owner.close(); } throw failure; }
        }
        long bytes() { return bytes; }
        long quota() { return quota; }
        int corruptRecords() { return corruptRecords; }
        boolean owns(File candidate)throws IOException{return root.getCanonicalFile().equals(candidate.getCanonicalFile());}
        synchronized Record commit(Record record, Guard guard)throws IOException {
            try {return commitStorage(record,guard);}
            catch(IOException failure){throw storageFailure(failure);}
        }
        private Record commitStorage(Record record, Guard guard)throws IOException {
            check(guard);
            File folder = folder(record.account, record.selection);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create lyric namespace");
            File target = new File(folder, record.key() + ".lyrics");
            File retained = new File(folder, record.key() + ".retained");
            File previousFile = target.isFile() ? target : retained;
            if (previousFile.isFile()) {
                Record previous=null;
                try { previous=ContentLanguageLyricsCache.read(previousFile); }
                catch(IOException damaged) { /* A fresh verified result may repair its own damaged group. */ }
                if(previous!=null){
                    if (!previous.sameIdentity(record)) throw new IOException("Lyric cache identity collision");
                    if (previous.downloaded) record = record.pinned();
                }
            }
            byte[] encoded = encode(record);
            long old = target.isFile() ? target.length() : 0;
            // Count staging too: publishing must not briefly overcommit promised retained capacity.
            if (bytes > quota - encoded.length) throw new SpaceException();
            File stage = new File(folder, record.key() + ".stage");
            try {
                check(guard);
                try (FileOutputStream out = new FileOutputStream(stage)) { out.write(encoded); out.getFD().sync(); }
                check(guard);
                Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                syncDirectory(folder); bytes = bytes - old + encoded.length;
                // A newly verified source can reclaim its retained bytes. Failed cleanup
                // continues counting them against quota; no other offline group is evicted.
                long inactiveSize=retained.isFile()?retained.length():0;
                if(inactiveSize!=0&&retained.delete()){bytes-=inactiveSize;syncDirectory(folder);}
            } finally { if (stage.isFile() && !stage.delete()) stage.deleteOnExit(); }
            check(guard); return record;
        }
        synchronized Map<String,Reference> index(String account,String selection,Guard guard)throws IOException {
            return index(account,selection,guard,new HashSet<>());
        }
        synchronized Map<String,Reference> index(String account,String selection,Guard guard,Set<String> conflicts)throws IOException {
            try {return indexStorage(account,selection,guard,conflicts);}
            catch(IOException failure){throw storageFailure(failure);}
        }
        private Map<String,Reference> indexStorage(String account,String selection,Guard guard,Set<String> conflicts)throws IOException {
            File directory=folder(account,selection);
            File[] files=directory.listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.lyrics"));
            Map<String,Reference> result=new HashMap<>();conflicts.clear();corruptRecords=0;
            if(files==null){if(directory.exists())throw new IOException("Cannot inspect lyric namespace");return result;}
            for(File file:files){
                check(guard);Record record;
                try{
                    record=ContentLanguageLyricsCache.read(file);
                    if(!record.account.equals(account)||!record.selection.equals(selection)||!file.getName().equals(record.key()+".lyrics"))
                        throw new IOException("Lyric index identity mismatch");
                }catch(IOException damaged){corruptRecords++;continue;}
                Reference ref=new Reference(record);if(conflicts.contains(ref.identity()))continue;
                Reference previous=result.putIfAbsent(ref.identity(),ref);
                if(previous!=null&&!previous.storefront.equals(ref.storefront)){result.remove(ref.identity());conflicts.add(ref.identity());}
            }
            check(guard);return result;
        }
        synchronized Record read(Reference ref,Guard guard)throws IOException {
            try {return readStorage(ref,guard);}
            catch(IOException failure){throw storageFailure(failure);}
        }
        private Record readStorage(Reference ref,Guard guard)throws IOException {
            check(guard);Record r=ContentLanguageLyricsCache.read(new File(folder(ref.account,ref.selection),ref.key()+".lyrics"));
            if(!r.account.equals(ref.account)||!r.selection.equals(ref.selection)||!r.sourceId.equals(ref.sourceId)
                ||!r.catalogId.equals(ref.catalogId)||!r.storefront.equals(ref.storefront)||!r.title.equals(ref.title)
                ||!r.artist.equals(ref.artist)||!r.album.equals(ref.album))throw new IOException("Changed lyric cache reference");
            check(guard);return r;
        }
        synchronized Set<String> retainedSources(String account,String selection,Guard guard)throws IOException {
            try {return retainedSourcesStorage(account,selection,guard);}
            catch(IOException failure){throw storageFailure(failure);}
        }
        private Set<String> retainedSourcesStorage(String account,String selection,Guard guard)throws IOException {
            File directory=folder(account,selection);
            File[] files=directory.listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.retained"));
            Set<String> result=new HashSet<>();
            if(files==null){if(directory.exists())throw new IOException("Cannot inspect retained lyric namespace");return result;}
            for(File file:files){
                check(guard);Record record;
                try{record=ContentLanguageLyricsCache.read(file);}catch(IOException damaged){continue;}
                if(record.account.equals(account)&&record.selection.equals(selection)&&file.getName().equals(record.key()+".retained"))result.add(record.sourceId);
            }
            check(guard);return result;
        }
        synchronized void reconcileInventory(String account,String selection,Set<String> presentSources,Guard guard)throws IOException {
            try {reconcileInventoryStorage(account,selection,presentSources,guard);}
            catch(IOException failure){throw storageFailure(failure);}
        }
        private void reconcileInventoryStorage(String account,String selection,Set<String> presentSources,Guard guard)throws IOException {
            check(guard);File directory=folder(account,selection);
            File[] files=directory.listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.lyrics"));
            if(files==null){if(directory.exists())throw new IOException("Cannot reconcile lyric namespace");return;}
            for(File file:files){
                check(guard);Record record;
                try{record=ContentLanguageLyricsCache.read(file);}catch(IOException damaged){continue;}
                if(!record.account.equals(account)||!record.selection.equals(selection)||!file.getName().equals(record.key()+".lyrics"))continue;
                if(!librarySource(record.sourceId)||presentSources.contains(record.sourceId))continue;
                File retained=new File(directory,record.key()+".retained");long replaced=retained.isFile()?retained.length():0;
                check(guard);
                // Withdraw the association atomically, preserving exact official bytes
                // and their quota/pin instead of deleting the only offline document.
                Files.move(file.toPath(),retained.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                bytes-=replaced;syncDirectory(directory);check(guard);
            }
        }
        synchronized void revoke(String account, String selection, String sourceId, Guard guard)throws IOException {
            try {revokeStorage(account,selection,sourceId,guard);}
            catch(IOException failure){throw storageFailure(failure);}
        }
        private void revokeStorage(String account, String selection, String sourceId, Guard guard)throws IOException {
            File[] files = folder(account, selection).listFiles((dir, name) -> name.matches("[a-f0-9]{64}\\.(lyrics|retained)"));
            if (files == null) return;
            IOException failed=null;
            for (File file : files) {
                check(guard); Record record;
                try{record=ContentLanguageLyricsCache.read(file);}
                catch(IOException corrupt){corruptRecords++;continue;}
                if (record.sourceId.equals(sourceId)) {
                    long size = file.length(); check(guard);
                    if (!file.delete()) {if(failed==null)failed=new IOException("Cannot revoke changed lyric identity");continue;}
                    bytes -= size; syncDirectory(file.getParentFile());
                }
            }
            if(failed!=null)throw failed;
        }
        synchronized ClearResult clearSelected(String account,String selection,Guard guard)throws IOException {
            check(guard);File directory=folder(account,selection);long removedFiles=0,removedBytes=0;
            IOException failure=null;long[] remaining={-1,-1};
            try{
                inspectNamespace(directory);bytes=total(root);
                File[] files=knownFiles(directory);Arrays.sort(files,Comparator.comparing(File::getName));
                for(File file:files){
                    check(guard);
                    if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)){
                        if(failure==null)failure=new IOException("Unexpected lyric cache entry; left untouched");continue;
                    }
                    long length=file.length();check(guard);
                    try{Files.delete(file.toPath());removedFiles++;removedBytes+=length;bytes=Math.max(0,bytes-length);syncDirectory(directory);}
                    catch(IOException blocked){if(failure==null)failure=new IOException("Cannot remove module lyric cache file",blocked);}
                    check(guard);
                }
                syncDirectory(directory);check(guard);
            }catch(IOException stopped){failure=stopped;}
            finally{
                // Counting is read-only even if cancellation occurs after one deletion.
                // Never report zero when the remaining namespace cannot be inspected.
                try{inspectNamespace(directory);remaining=remaining(directory);bytes=total(root);}
                catch(IOException uncountable){if(failure==null)failure=uncountable;}
            }
            ClearResult result=new ClearResult(removedFiles,removedBytes,remaining[0],remaining[1]);
            if(failure instanceof CancelledException)throw new CancelledException(result);
            if(failure!=null||remaining[0]!=0||remaining[1]!=0)throw new ClearException(result,failure);
            corruptRecords=0;return result;
        }
        private void inspectNamespace(File directory)throws IOException {
            for(File path:new File[]{root,directory.getParentFile(),directory}){
                if(Files.isSymbolicLink(path.toPath())||(path.exists()&&!path.isDirectory()))throw new IOException("Unexpected lyric namespace path");
            }
        }
        private static File[] knownFiles(File directory)throws IOException {
            File[] files=directory.listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.(lyrics|retained|stage)"));
            if(files==null){if(directory.exists())throw new IOException("Cannot inspect lyric cleanup namespace");return new File[0];}
            return files;
        }
        private static long[] remaining(File directory)throws IOException {
            File[] files=knownFiles(directory);long bytes=0;
            for(File file:files){if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))return new long[]{files.length,-1};bytes+=file.length();}
            return new long[]{files.length,bytes};
        }
        private File folder(String account, String selection) {
            if (!hex(account) || !hex(selection)) throw new IllegalArgumentException("Invalid lyric namespace");
            return new File(new File(root, account), selection);
        }
        @Override public synchronized void close() throws IOException { try { lock.release(); } finally { owner.close(); } }
    }
    static boolean librarySource(String source){return source!=null&&(source.startsWith("library:")||source.startsWith("cloud:"));}
    private static byte[] encode(Record record) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(payload)) {
            out.writeInt(MAGIC); out.writeInt(SCHEMA);
            for (String field : new String[]{record.account, record.selection, record.sourceId, record.catalogId,
                record.storefront, record.title, record.artist, record.album, record.ttml, record.localizations, record.lyricsId,
                record.translation, record.script, record.pronunciation, record.pronunciationScript,
                record.translationStatus, record.scriptStatus, record.pronunciationStatus}) write(out, field);
            out.writeBoolean(record.downloaded); out.writeLong(record.fetchedAt);
        }
        byte[] bytes = payload.toByteArray();
        if (bytes.length > MAX_GROUP) throw new IOException("Lyric group too large");
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        result.write(digest(bytes)); result.write(bytes); return result.toByteArray();
    }
    private static Record read(File file) throws IOException {
        long size = file.length();
        if (size < 40 || size > MAX_GROUP + 32) throw new IOException("Invalid lyric group length");
        byte[] bytes = Files.readAllBytes(file.toPath());
        if (bytes.length != size || !java.security.MessageDigest.isEqual(Arrays.copyOf(bytes, 32), digest(Arrays.copyOfRange(bytes,32,bytes.length))))
            throw new IOException("Lyric checksum mismatch");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes,32,bytes.length-32))) {
            if (input.readInt() != MAGIC || input.readInt() != SCHEMA) throw new IOException("Unsupported lyric group");
            String[] fields = new String[18];
            for (int i=0;i<fields.length;i++) fields[i] = read(input, i == 8 || i == 9 ? MAX_DOCUMENT_BYTES : 16384);
            boolean downloaded = input.readBoolean(); long fetchedAt = input.readLong();
            if (input.read() != -1) throw new IOException("Trailing lyric group data");
            return new Record(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], fields[6], fields[7],
                fields[8], fields[9], fields[10], fields[11], fields[12], fields[13], fields[14], fields[15], fields[16], fields[17], downloaded, fetchedAt);
        } catch (IllegalArgumentException e) { throw new IOException("Invalid persisted lyric data", e); }
    }
    private static String read(DataInputStream in, int max) throws IOException {
        int n = in.readInt(); if (n < 0 || n > max || n > in.available()) throw new IOException("Unbounded lyric field");
        byte[] bytes = new byte[n]; in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
    private static void write(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8); out.writeInt(bytes.length); out.write(bytes);
    }
    private static byte[] digest(byte[] bytes) {
        try { return java.security.MessageDigest.getInstance("SHA-256").digest(bytes); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static boolean hex(String s) { return s != null && s.matches("[a-f0-9]{64}"); }
    private static String safe(String value, int max) {
        if (value == null) return "";
        if (value.length() > max || value.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid lyric field"); return value;
    }
    private static String document(String value, boolean emptyAllowed) {
        String text = safe(value, MAX_DOCUMENT_BYTES);
        if ((!emptyAllowed && text.isEmpty()) || text.getBytes(StandardCharsets.UTF_8).length > MAX_DOCUMENT_BYTES)
            throw new IllegalArgumentException("Invalid lyric document size");
        return text;
    }
    private static String status(String value) {
        if (!Arrays.asList("FOLLOW_HOST", "AVAILABLE", "OFFICIAL_UNAVAILABLE", "NOT_REQUESTED", "SELECTION_REJECTED").contains(value))
            throw new IllegalArgumentException("Invalid lyric availability status"); return value;
    }
    private static void check(Guard guard) throws CancelledException { if (guard == null || !guard.current()) throw new CancelledException(); }
    private static void discardStages(File root) throws IOException {
        File[] files=root.listFiles();if(files==null)throw new IOException("Cannot inspect lyric staging");
        for(File file:files){
            if(Files.isSymbolicLink(file.toPath()))throw new IOException("Unexpected lyric cache link");
            if(file.isDirectory())discardStages(file);
            else if(file.getName().matches("[a-f0-9]{64}\\.stage")&&!file.delete())throw new IOException("Cannot recover abandoned lyric stage");
        }
    }
    private static long total(File root) throws IOException {
        long sum=0; File[] children = root.listFiles(); if (children == null) throw new IOException("Cannot enumerate lyric cache");
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) throw new IOException("Unexpected lyric cache link");
            sum += child.isDirectory() ? total(child) : child.length();
        }
        return sum;
    }
    private static void syncDirectory(File directory) {
        try (FileChannel channel=FileChannel.open(directory.toPath(),StandardOpenOption.READ)) { channel.force(true); }
        catch(IOException | UnsupportedOperationException ignored) { /* Atomic rename is still required. */ }
    }
}
