package cn.cxits.amenhancer;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Durable module-owned inventory copies, activated only after a complete read snapshot. */
final class ContentLanguageInventorySnapshot {
    private static final long QUOTA=32L*1024*1024;
    private final File root;
    ContentLanguageInventorySnapshot(File root){this.root=root;}
    String save(String account,List<ContentLanguageCache.Item> items) throws IOException {
        if(root==null || !account.matches("[a-f0-9]{64}") || items.size()>100000)throw new IOException("Inventory snapshot unavailable");
        String token=UUID.randomUUID().toString();File dir=directory(account,token);
        if(!dir.mkdirs())throw new IOException("Cannot create inventory snapshot");
        boolean committed=false;
        try {
          long used=size(root);
          for(int begin=0;begin<items.size();begin+=100) {
            Properties page=new Properties();int count=Math.min(100,items.size()-begin);page.setProperty("count",Integer.toString(count));
            for(int n=0;n<count;n++) {
                ContentLanguageCache.Item i=items.get(begin+n);String prefix=n+".";
                page.setProperty(prefix+"source",i.sourceId);page.setProperty(prefix+"catalog",i.catalogId);page.setProperty(prefix+"type",i.resourceType);
                page.setProperty(prefix+"storefront",i.storefront);page.setProperty(prefix+"title",i.originalTitle);page.setProperty(prefix+"artist",i.originalArtist);
                page.setProperty(prefix+"album",i.originalAlbum);page.setProperty(prefix+"preserve",Boolean.toString(i.preserveOriginal));
                page.setProperty(prefix+"downloaded",Boolean.toString(i.downloaded));
            }
              used+=write(new File(dir,(begin/100)+".page"),page,QUOTA-used);
          }
          Properties manifest=new Properties();manifest.setProperty("account",account);manifest.setProperty("count",Integer.toString(items.size()));manifest.setProperty("complete","true");
          write(new File(dir,"complete.properties"),manifest,QUOTA-used);
          committed=true;return token+":0";
        } finally {if(!committed)removeNewDirectory(dir);}
    }
    ContentLanguageCache.Page read(String account,String cursor,int limit) throws IOException {
        if(limit<1 || limit>100)throw new IOException("Invalid inventory limit");
        String[] parts=cursor.split(":",-1);
        if(parts.length!=2 || !parts[0].matches("[a-f0-9-]{36}"))throw new IOException("Invalid inventory checkpoint");
        int offset;
        try{offset=Integer.parseInt(parts[1]);}catch(NumberFormatException e){throw new IOException("Invalid inventory offset");}
        File dir=directory(account,parts[0]);Properties manifest=read(new File(dir,"complete.properties"));
        if(!account.equals(manifest.getProperty("account")) || !"true".equals(manifest.getProperty("complete")))throw new IOException("Incomplete inventory snapshot");
        int total=Integer.parseInt(manifest.getProperty("count"));
        if(offset<0 || total<0 || total>100000 || offset>total)throw new IOException("Invalid inventory size");
        ArrayList<ContentLanguageCache.Item> result=new ArrayList<>();int lastPage=-1;Properties page=null;
        for(int i=offset;i<total && result.size()<limit;i++) {
            if(i/100!=lastPage){page=read(new File(dir,(i/100)+".page"));lastPage=i/100;}
            int n=i%100,count=Integer.parseInt(page.getProperty("count","0"));
            if(count<1 || count>100 || n>=count)throw new IOException("Incomplete inventory page");
            String prefix=n+".";
            result.add(new ContentLanguageCache.Item(page.getProperty(prefix+"source",""),page.getProperty(prefix+"catalog",""),page.getProperty(prefix+"storefront",""),
                requiredFlag(page,prefix+"downloaded"),requiredFlag(page,prefix+"preserve"),page.getProperty(prefix+"title",""),
                page.getProperty(prefix+"artist",""),page.getProperty(prefix+"album",""),page.getProperty(prefix+"type","songs")));
        }
        boolean complete=offset+result.size()==total;
        return new ContentLanguageCache.Page(result,complete?"":parts[0]+":"+(offset+result.size()),complete);
    }
    // save() has always written both flags, including false. Missing or malformed
    // fields are damaged evidence, never permission to clear preservation or pin.
    private static boolean requiredFlag(Properties values,String key) throws IOException {
        String value=values.getProperty(key);
        if("true".equals(value))return true;
        if("false".equals(value))return false;
        throw new IOException("Invalid inventory flag");
    }
    private File directory(String account,String token) throws IOException {
        if(root==null || !account.matches("[a-f0-9]{64}"))throw new IOException("Invalid inventory account");
        return new File(new File(root,account),"cache-"+token);
    }
    void discardUnpublished(String account,String cursor) throws IOException {
        String[] parts=cursor.split(":",-1);
        if(parts.length!=2 || !parts[0].matches("[a-f0-9-]{36}") || !parts[1].equals("0"))throw new IOException("Invalid unpublished snapshot");
        removeNewDirectory(directory(account,parts[0]));
    }
    private static void removeNewDirectory(File directory) {
        File[] files=directory.listFiles();if(files!=null)for(File file:files)if(file.isFile())file.delete();directory.delete();
    }
    private static Properties read(File file) throws IOException {
        if(!file.isFile() || file.length()>2*1024*1024)throw new IOException("Inventory file unavailable");
        Properties result=new Properties();try(FileInputStream in=new FileInputStream(file)){result.load(in);}return result;
    }
    private static long write(File file,Properties values,long available) throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();values.store(data,"AM Enhancer inventory snapshot");byte[] bytes=data.toByteArray();
        if(bytes.length>2*1024*1024)throw new ContentLanguageInventoryIndex.LimitException();
        if(bytes.length>available)throw new ContentLanguageInventoryIndex.SpaceException();
        File stage=new File(file.getParentFile(),file.getName()+".stage");
        try(FileOutputStream out=new FileOutputStream(stage)){out.write(bytes);out.getFD().sync();}
        catch(IOException error){throw ContentLanguageInventoryIndex.storageFailure(error);}
        try{Files.move(stage.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){throw new IOException("Atomic inventory activation unavailable",e);}
        try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(file.getParentFile().toPath(),StandardOpenOption.READ)){channel.force(true);}catch(IOException|UnsupportedOperationException ignored){}
        return bytes.length;
    }
    private static long size(File f) throws IOException {
        if(!f.exists())return 0;if(f.isFile())return f.length();File[] children=f.listFiles();if(children==null)throw new IOException("Cannot inspect inventory storage");
        long bytes=0;for(File child:children){bytes+=size(child);if(bytes>QUOTA)return bytes;}return bytes;
    }
}
