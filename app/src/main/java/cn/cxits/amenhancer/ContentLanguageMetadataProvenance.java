package cn.cxits.amenhancer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Authenticated, bounded provenance for an exact host-origin label group. An
 * unchanged origin-only envelope permits acquisition, never official-name or
 * native-source authorization. Runtime independently verifies the entire raw
 * group, account, source alias and edition before activating target fields.
 * The private key is generated on the runtime worker and never logged/exported.
 * Verification and source-alias matching are memory-only on display threads.
 */
final class ContentLanguageMetadataProvenance {
    static final String EXTRA = "cn.cxits.amenhancer.content_language.provenance.v1";
    private static final int MAGIC = 0x414d4550;
    private static final int MAX_ENCODED = 32768;
    private static final int MAX_LABEL = 4096;
    private static final String RUN = UUID.randomUUID().toString();
    private static volatile byte[] key;
    private static volatile String preparedPath;

    private ContentLanguageMetadataProvenance() { }

    /** Worker-only. Corrupt/missing storage never silently rotates an existing key. */
    static synchronized void prepare(File root) throws IOException {
        String path = root.getCanonicalPath();
        if (key != null && path.equals(preparedPath)) return;
        key = null; preparedPath = null;
        if (Files.isSymbolicLink(root.toPath()) || (!root.isDirectory() && !root.mkdirs()))
            throw new IOException("Provenance storage unavailable");
        File lockFile = new File(root, "metadata-provenance.lock");
        if (Files.isSymbolicLink(lockFile.toPath())) throw new IOException("Invalid provenance lock");
        try (FileChannel channel = FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            FileLock lock;
            try { lock = channel.tryLock(); }
            catch (java.nio.channels.OverlappingFileLockException failure) { throw new IOException("Provenance writer unavailable", failure); }
            if (lock == null) throw new IOException("Provenance writer unavailable");
            try (FileLock owned = lock) {
            File target = new File(root, "metadata-provenance.key");
            if (Files.isSymbolicLink(target.toPath())) throw new IOException("Invalid provenance key storage");
            if (!target.exists()) {
                byte[] fresh = new byte[32]; new SecureRandom().nextBytes(fresh);
                File stage = new File(root, "metadata-provenance-" + UUID.randomUUID() + ".stage");
                try {
                    if (!stage.createNewFile()) throw new IOException("Cannot create provenance stage");
                    if (!stage.setReadable(false, false) || !stage.setWritable(false, false)
                            || !stage.setReadable(true, true) || !stage.setWritable(true, true))
                        throw new IOException("Cannot restrict provenance key");
                    try (FileOutputStream stream = new FileOutputStream(stage)) {
                        stream.write(fresh); stream.flush(); stream.getFD().sync();
                    }
                    Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
                    try (FileChannel directory = FileChannel.open(root.toPath(), StandardOpenOption.READ)) { directory.force(true); }
                    catch (UnsupportedOperationException | IOException ignored) { }
                } finally {
                    Arrays.fill(fresh, (byte) 0);
                    if (stage.exists() && !stage.delete()) stage.deleteOnExit();
                }
            }
            if (!Files.isRegularFile(target.toPath(), LinkOption.NOFOLLOW_LINKS) || target.length() != 32)
                throw new IOException("Invalid provenance key");
            byte[] loaded = new byte[32];
            try (FileInputStream input = new FileInputStream(target)) {
                int offset = 0;
                while (offset < loaded.length) {
                    int count = input.read(loaded, offset, loaded.length - offset);
                    if (count < 0) throw new IOException("Truncated provenance key");
                    offset += count;
                }
                if (input.read() != -1) throw new IOException("Oversized provenance key");
            }
            key = loaded; preparedPath = path;
            }
        }
    }

    static boolean ready() { return key != null; }

    static final class Data {
        final long queue, pid, generation;
        final String catalog, source, run;
        final String[] original, projected;
        Data(long queue, String catalog, long pid, String source, long generation, String[] original, String[] projected) {
            this(queue, catalog, pid, encodedSource(source), generation, RUN, original, projected);
        }
        private Data(long queue, String catalog, long pid, String source, long generation, String run, String[] original, String[] projected) {
            this.queue=queue;this.catalog=catalog;this.pid=pid;this.source=source;this.generation=generation;this.run=run;
            this.original=original.clone();this.projected=projected.clone();
        }
        boolean currentRun() { return RUN.equals(run); }
    }

    /** The caller validates exact host identity, complete raw group and epoch first.
     * Sealing does not turn host labels into verified official catalog material. */
    static String seal(Data data) {
        if (key == null || !valid(data)) return null;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.writeInt(MAGIC);output.writeInt(1);output.writeInt(1); // schema + song type
                output.writeLong(data.queue);output.writeLong(data.pid);output.writeLong(data.generation);
                output.writeUTF(data.catalog);output.writeUTF(data.run);nullable(output,data.source);
                for(String value:data.original) nullable(output,value);
                for(String value:data.projected) nullable(output,value);
            }
            byte[] payload=bytes.toByteArray();
            byte[] mac=mac("metadata-envelope-v1",payload);
            if(mac==null)return null;
            bytes.write(mac);
            String encoded=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
            return encoded.length()<=MAX_ENCODED?encoded:null;
        } catch(Exception ignored) { return null; }
    }

    static Data open(String encoded) {
        if(key==null || encoded==null || encoded.isEmpty() || encoded.length()>MAX_ENCODED)return null;
        try {
            byte[] complete=Base64.getUrlDecoder().decode(encoded);
            if(complete.length<64)return null;
            byte[] payload=Arrays.copyOf(complete,complete.length-32);
            byte[] tag=Arrays.copyOfRange(complete,complete.length-32,complete.length);
            byte[] expected=mac("metadata-envelope-v1",payload);
            if(expected==null || !MessageDigest.isEqual(tag,expected))return null;
            try(DataInputStream input=new DataInputStream(new ByteArrayInputStream(payload))) {
                if(input.readInt()!=MAGIC || input.readInt()!=1 || input.readInt()!=1)return null;
                long queue=input.readLong(),pid=input.readLong(),generation=input.readLong();
                String catalog=input.readUTF(),run=input.readUTF(),source=nullable(input);
                String[] original=new String[3],projected=new String[3];
                for(int i=0;i<3;i++)original[i]=nullable(input);
                for(int i=0;i<3;i++)projected[i]=nullable(input);
                if(input.read()!=-1)return null;
                Data data=new Data(queue,catalog,pid,source,generation,run,original,projected);
                return valid(data)?data:null;
            }
        } catch(Exception ignored) { return null; }
    }

    /** Handle includes the opaque: prefix. Does not expose the underlying alias. */
    static boolean matchesSource(String handle,String alias) {
        if(handle==null || !handle.matches("opaque:[a-f0-9]{64}") || alias==null || alias.startsWith("opaque:"))return false;
        String expected=opaque(alias);
        return expected!=null && MessageDigest.isEqual(handle.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
            expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static String encodedSource(String source) {
        String encoded=opaque(source);return source!=null && encoded==null ? "invalid" : encoded;
    }

    private static String opaque(String source) {
        if(source==null)return null;
        if(source.matches("opaque:[a-f0-9]{64}"))return source;
        if(source.length()>208)return null;
        byte[] digest=mac("source-alias-v1",source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(digest==null)return null;
        StringBuilder result=new StringBuilder("opaque:");
        for(byte value:digest)result.append(Character.forDigit((value>>>4)&15,16)).append(Character.forDigit(value&15,16));
        return result.toString();
    }

    private static byte[] mac(String domain,byte[] payload) {
        byte[] current=key;if(current==null)return null;
        try {
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(current,"HmacSHA256"));
            mac.update(domain.getBytes(java.nio.charset.StandardCharsets.US_ASCII));mac.update((byte)0);return mac.doFinal(payload);
        } catch(Exception ignored) { return null; }
    }
    private static boolean valid(Data data) {
        if(data==null || data.catalog==null || !data.catalog.matches("[1-9][0-9]{0,19}") || data.catalog.matches("0+")
                || data.generation<0 || data.run==null || !data.run.matches("[a-f0-9-]{36}")
                || (data.source!=null && !data.source.matches("opaque:[a-f0-9]{64}"))
                || data.original.length!=3 || data.projected.length!=3
                || data.original[0]==null || data.original[0].isEmpty())return false;
        for(int i=0;i<3;i++)if((data.original[i]!=null && data.original[i].length()>MAX_LABEL)
                || (data.projected[i]!=null && data.projected[i].length()>MAX_LABEL))return false;
        return true;
    }
    private static void nullable(DataOutputStream out,String value)throws IOException {out.writeBoolean(value!=null);if(value!=null)out.writeUTF(value);}
    private static String nullable(DataInputStream in)throws IOException {return in.readBoolean()?in.readUTF():null;}
}
