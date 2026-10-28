package cn.cxits.amenhancer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Module-owned, bounded scan evidence. Contains salted source hashes, never credentials. */
final class ContentLanguageInventoryIndex {
    private static final long LIMIT=32L*1024*1024;
    static final class SpaceException extends IOException { SpaceException(){super("Inventory storage full; existing display versions retained");} }
    static final class LimitException extends IOException { LimitException(){super("Inventory safety bound reached; scan is incomplete");} }
    static final class ChangedException extends IOException { ChangedException(){super("Inventory changed; start a fresh scan before activation");} }
    private final File root;
    private final Map<String,Integer> seen=new HashMap<>();
    private String loaded="";
    ContentLanguageInventoryIndex(File root) { this.root=root; }

    static final class Cleanup {
        long directories,files,bytes,retained;
    }

    /**
     * Called only after a new, empty-cursor job has durably superseded the old
     * current job. These files are inventory evidence, never display records.
     * Resume does not call this method. Unknown nodes and symlinks are retained.
     */
    synchronized Cleanup discardSuperseded() throws IOException {
        Cleanup result=new Cleanup();
        if(root==null)throw new IOException("Persistent inventory checkpoint unavailable");
        Path directory=root.toPath();
        if(!Files.exists(directory,LinkOption.NOFOLLOW_LINKS))return result;
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("Inventory root is not a private directory");
        long inspected=0;
        try(DirectoryStream<Path> accounts=Files.newDirectoryStream(directory)) {
            for(Path account:accounts) {
                if(++inspected>200000)throw new LimitException();
                if(!account.getFileName().toString().matches("[a-f0-9]{64}") || !Files.isDirectory(account,LinkOption.NOFOLLOW_LINKS)) {result.retained++;continue;}
                try(DirectoryStream<Path> tokens=Files.newDirectoryStream(account)) {
                    for(Path token:tokens) {
                        if(++inspected>200000)throw new LimitException();
                        String name=token.getFileName().toString();boolean snapshot=name.startsWith("cache-");
                        String id=snapshot?name.substring(6):name;
                        if(!id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}") || !Files.isDirectory(token,LinkOption.NOFOLLOW_LINKS)) {result.retained++;continue;}
                        ArrayList<Path> files=new ArrayList<>();boolean known=true;
                        try(DirectoryStream<Path> contents=Files.newDirectoryStream(token)) {
                            for(Path file:contents) {
                                if(++inspected>200000)throw new LimitException();
                                String fileName=file.getFileName().toString();
                                boolean allowed=snapshot?fileName.matches("[0-9]{1,6}\\.page(?:\\.stage)?|complete\\.properties(?:\\.stage)?")
                                    :fileName.matches("[0-9]{1,6}\\.(?:page|stage)|complete\\.(?:checkpoint|stage)");
                                if(!allowed || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){known=false;break;}
                                files.add(file);
                            }
                        }
                        // Do not partially empty a directory whose ownership shape
                        // is uncertain. A foreign filename is never a cleanup target.
                        if(!known){result.retained++;continue;}
                        for(Path file:files) {
                            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Inventory evidence changed during cleanup");
                            long bytes=Files.size(file);Files.delete(file);result.files++;result.bytes+=bytes;
                        }
                        Files.delete(token);result.directories++;
                    }
                }
                // Empty account folders are module-owned too; leave ones containing
                // any unrecognized node in place, without recursing through them.
                try {Files.delete(account);}catch(DirectoryNotEmptyException retained){}
            }
        }
        seen.clear();loaded="";
        try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(directory,StandardOpenOption.READ)){channel.force(true);}catch(IOException|UnsupportedOperationException ignored){}
        return result;
    }

    synchronized void seal(String account,String token,int pages,int records) throws IOException {
        File directory=directory(account,token);
        if(pages<1 || pages>100001 || records<0 || records>10000000)throw new IOException("Invalid inventory completion");
        int count=0;
        for(int page=0;page<pages;page++)count+=read(new File(directory,page+".page")).size();
        File[] existing=directory.listFiles((dir,name)->name.matches("[0-9]{1,6}\\.page"));
        if(existing==null || existing.length!=pages || count!=records)throw new ChangedException();
        File target=new File(directory,"complete.checkpoint");
        if(target.isFile()){verifyComplete(account,token,pages,records);return;}
        byte[] bytes=(pages+"\n"+records+"\n").getBytes(StandardCharsets.US_ASCII);
        if(size(root)+bytes.length>LIMIT)throw new SpaceException();
        File stage=new File(directory,"complete.stage");
        try(FileOutputStream out=new FileOutputStream(stage)){out.write(bytes);out.getFD().sync();}
        catch(IOException error){throw storageFailure(error);}
        Files.move(stage.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(directory.toPath(),StandardOpenOption.READ)){channel.force(true);}catch(IOException|UnsupportedOperationException ignored){}
    }
    synchronized void verifyPage(String account,String token,int page,List<String> identities) throws IOException {
        File directory=directory(account,token);int[] sealed=sealValues(directory);
        if(page<0 || page>=sealed[0] || identities.size()>100)throw new ChangedException();
        List<String> hashes=new ArrayList<>();for(String identity:identities)hashes.add(ContentLanguageCache.digest(account+"\n"+identity));
        if(!read(new File(directory,page+".page")).equals(hashes))throw new ChangedException();
    }
    synchronized void verifyComplete(String account,String token,int pages,int records) throws IOException {
        int[] sealed=sealValues(directory(account,token));
        if(pages!=sealed[0] || records!=sealed[1])throw new ChangedException();
    }
    private File directory(String account,String token) throws IOException {
        if(root==null || !account.matches("[a-f0-9]{64}") || !token.matches("[a-f0-9-]{36}"))throw new IOException("Invalid inventory namespace");
        return new File(new File(root,account),token);
    }
    private static int[] sealValues(File directory) throws IOException {
        File seal=new File(directory,"complete.checkpoint");
        if(!seal.isFile() || seal.length()>64)throw new IOException("Unsealed inventory phase");
        List<String> lines=Files.readAllLines(seal.toPath(),StandardCharsets.US_ASCII);
        if(lines.size()!=2 || !lines.get(0).matches("[0-9]{1,6}") || !lines.get(1).matches("[0-9]{1,8}"))throw new IOException("Invalid inventory seal");
        int pages=Integer.parseInt(lines.get(0)),records=Integer.parseInt(lines.get(1));
        if(pages<1 || pages>100001 || records<0 || records>10000000)throw new IOException("Invalid inventory seal bounds");
        return new int[]{pages,records};
    }

    synchronized void page(String account,String token,int page,List<String> identities) throws IOException {
        if(root==null)throw new IOException("Persistent inventory checkpoint unavailable");
        if(!account.matches("[a-f0-9]{64}") || !token.matches("[a-f0-9-]{36}") || page<0 || page>100000 || identities.size()>100)
            throw new IOException("Invalid inventory checkpoint");
        File directory=new File(new File(root,account),token);
        if(new File(directory,"complete.checkpoint").isFile() && page>=sealValues(directory)[0])throw new ChangedException();
        String key=account+":"+token;
        if(!key.equals(loaded)) {
            seen.clear();
            File[] pages=directory.listFiles((dir,name)->name.matches("[0-9]{1,6}\\.page"));
            if(pages!=null)for(File existing:pages) {
                int previous=Integer.parseInt(existing.getName().substring(0,existing.getName().length()-5));
                for(String hash:read(existing)) {
                    Integer old=seen.put(hash,previous);
                    if(old!=null && old!=previous)throw new IOException("Duplicate identity in inventory checkpoint");
                }
            }
            loaded=key;
        }
        LinkedHashSet<String> hashes=new LinkedHashSet<>();
        for(String identity:identities) {
            String hash=ContentLanguageCache.digest(account+"\n"+identity);
            if(!hashes.add(hash))throw new ChangedException();
            Integer old=seen.get(hash);
            if(old!=null && old!=page)throw new ChangedException();
        }
        File destination=new File(directory,page+".page");
        if(destination.isFile()) {
            if(!read(destination).equals(new ArrayList<>(hashes)))throw new ChangedException();
            return;
        }
        if(!directory.isDirectory() && !directory.mkdirs())throw new IOException("Cannot persist inventory page");
        byte[] bytes=(String.join("\n",hashes)+(hashes.isEmpty()?"":"\n")).getBytes(StandardCharsets.US_ASCII);
        if(size(root)+bytes.length>LIMIT)throw new SpaceException();
        File stage=new File(directory,page+".stage");
        try(FileOutputStream out=new FileOutputStream(stage)) {out.write(bytes);out.getFD().sync();}
        catch(IOException error){throw storageFailure(error);}
        try {Files.move(stage.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException e){throw new IOException("Atomic inventory checkpoint unavailable",e);}
        try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(directory.toPath(),StandardOpenOption.READ)){channel.force(true);}catch(IOException|UnsupportedOperationException ignored){}
        for(String hash:hashes)seen.put(hash,page);
    }
    private static List<String> read(File file) throws IOException {
        if(file.length()>6600)throw new IOException("Oversized inventory page");
        List<String> lines=Files.readAllLines(file.toPath(),StandardCharsets.US_ASCII);
        if(lines.size()>100)throw new IOException("Oversized inventory page");
        Set<String> unique=new HashSet<>();
        for(String hash:lines)if(!hash.matches("[a-f0-9]{64}") || !unique.add(hash))throw new IOException("Corrupt inventory checkpoint");
        return lines;
    }
    private static long size(File file) throws IOException {
        if(!file.exists())return 0;
        if(file.isFile())return file.length();
        File[] children=file.listFiles();if(children==null)throw new IOException("Cannot inspect inventory storage");
        long count=0;for(File child:children){count+=size(child);if(count>LIMIT)return count;}return count;
    }
    static IOException storageFailure(IOException error) {
        for(Throwable cause=error;cause!=null;cause=cause.getCause()) {
            String message=cause.getMessage();
            if(message!=null && (message.contains("ENOSPC") || message.contains("EDQUOT") || message.contains("No space left on device"))) {
                SpaceException full=new SpaceException();full.initCause(error);return full;
            }
        }
        return error;
    }
}
