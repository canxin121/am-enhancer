package cn.cxits.amenhancer;
import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.zip.*;
import dalvik.system.InMemoryDexClassLoader;
/** Loads only our bundled bridge DEX; no executable code is downloaded or written to storage. */
final class MemoryBridge {
 static final String NAME="cn.cxits.amenhancer.bridge.LegacyAudioSinkBridge";
 private static final Map<ClassLoader,Constructor<?>> cache=new LinkedHashMap<>();
 static synchronized Object create(InvocationHandler handler,ClassLoader host)throws Exception{
  Constructor<?> ctor=cache.get(host);
  if(ctor==null){
   if(HostRuntime.moduleApk==null)throw new IllegalStateException("No trusted module APK path");
   byte[] dex;
   try(ZipFile zip=new ZipFile(HostRuntime.moduleApk)){
    ZipEntry entry=zip.getEntry("assets/legacy-sink.dex");if(entry==null||entry.getSize()>131072)throw new IOException("Missing or invalid bridge asset");
    try(InputStream in=zip.getInputStream(entry);ByteArrayOutputStream out=new ByteArrayOutputStream()){
     byte[] b=new byte[4096];int n,total=0;while((n=in.read(b))!=-1){total+=n;if(total>131072)throw new IOException("Bridge too large");out.write(b,0,n);}dex=out.toByteArray();
    }
   }
   ClassLoader loader=new InMemoryDexClassLoader(ByteBuffer.wrap(dex),host);
   ctor=Class.forName(NAME,true,loader).getConstructor(InvocationHandler.class);
   if(cache.size()>=4)cache.clear();cache.put(host,ctor);
  }
  return ctor.newInstance(handler);
 }
}
