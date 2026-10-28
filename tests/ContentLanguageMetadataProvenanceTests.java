package cn.cxits.amenhancer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;

/** Pure-Java real key/storage/HMAC tests. All labels and identities are synthetic. */
public final class ContentLanguageMetadataProvenanceTests {
    private static int checks;
    private static final String[] RAW={"Official title","Official artist","Official album"};
    private static final String[] TARGET={"官方曲名","官方歌手","官方专辑"};
    private static void equal(Object expected,Object actual,String label) {
        checks++;if(!Objects.equals(expected,actual))throw new AssertionError(label+" expected="+expected+" actual="+actual);
    }
    private static ContentLanguageMetadataProvenance.Data data(String source,String[] raw,String[] target) {
        return new ContentLanguageMetadataProvenance.Data(81,"101",501,source,17,raw,target);
    }
    private static int child(String mode,Path root,Path token)throws Exception {
        Process process=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-cp",
            System.getProperty("java.class.path"),ContentLanguageMetadataProvenanceTests.class.getName(),mode,
            root.toString(),token.toString()).redirectErrorStream(true).start();
        java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();
        byte[] buffer=new byte[1024];int count;
        while((count=process.getInputStream().read(buffer))!=-1){output.write(buffer,0,count);if(output.size()>8192)throw new AssertionError("Unexpected child output size");}
        int code=process.waitFor();
        if(code!=0)throw new AssertionError("Cold process failed: "+new String(output.toByteArray(),StandardCharsets.UTF_8));
        return code;
    }
    public static void main(String[] args)throws Exception {
        if(args.length>0){
            if(args[0].equals("cold")){
                ContentLanguageMetadataProvenance.prepare(new File(args[1]));
                ContentLanguageMetadataProvenance.Data restored=ContentLanguageMetadataProvenance.open(new String(Files.readAllBytes(new File(args[2]).toPath()),StandardCharsets.US_ASCII));
                equal(true,restored!=null,"cold envelope read");equal(false,restored.currentRun(),"old run cannot grant current transient model origin");
                equal(true,Arrays.equals(RAW,restored.original),"cold originals");equal(true,Arrays.equals(TARGET,restored.projected),"cold projected fields");
                equal(true,ContentLanguageMetadataProvenance.matchesSource(restored.source,"library:501"),"cold source verification");
            }else if(args[0].equals("corrupt")){
                try{ContentLanguageMetadataProvenance.prepare(new File(args[1]));throw new AssertionError("corrupt key accepted");}catch(IOException expected){checks++;}
                equal(false,ContentLanguageMetadataProvenance.ready(),"corrupt key disables new envelopes");
                equal(1L,Files.size(new File(args[1],"metadata-provenance.key").toPath()),"corrupt existing key is never silently rotated");
            }else throw new AssertionError("unknown mode");
            return;
        }
        Path root=Files.createTempDirectory("ame-metadata-provenance-tests-");
        try{
            equal(false,ContentLanguageMetadataProvenance.ready(),"key not implicitly loaded on display path");
            equal(null,ContentLanguageMetadataProvenance.seal(data("library:501",RAW,TARGET)),"missing key rejects sealing");
            ContentLanguageMetadataProvenance.Data beforePrepare=data("library:501",RAW,TARGET);
            ContentLanguageMetadataProvenance.prepare(root.toFile());
            equal(true,ContentLanguageMetadataProvenance.ready(),"worker key prepared");
            equal(32L,Files.size(root.resolve("metadata-provenance.key")),"generated key size");
            equal(null,ContentLanguageMetadataProvenance.seal(beforePrepare),"source hashing failure cannot become catalog authorization");
            String sealed=ContentLanguageMetadataProvenance.seal(data("library:501",RAW,TARGET));
            equal(true,sealed!=null && sealed.length()<=32768,"bounded envelope created");
            ContentLanguageMetadataProvenance.Data opened=ContentLanguageMetadataProvenance.open(sealed);
            equal(true,opened!=null,"authentic envelope verifies");
            equal(true,opened.currentRun(),"current run binding");
            equal(81L,opened.queue,"queue retained");equal(501L,opened.pid,"persistent identity retained");equal("101",opened.catalog,"catalog retained");equal(17L,opened.generation,"generation retained");
            equal(true,Arrays.equals(RAW,opened.original),"full raw group retained");equal(true,Arrays.equals(TARGET,opened.projected),"full target group retained");
            equal(true,opened.source.startsWith("opaque:"),"source alias is opaque");
            equal(true,ContentLanguageMetadataProvenance.matchesSource(opened.source,"library:501"),"correct current alias matches");
            equal(false,ContentLanguageMetadataProvenance.matchesSource(opened.source,"library:502"),"other alias rejected");
            equal(false,ContentLanguageMetadataProvenance.matchesSource(opened.source,opened.source),"opaque handle is not itself a raw alias");
            equal(false,ContentLanguageMetadataProvenance.matchesSource("opaque:"+new String(new char[64]).replace('\0','0'),"library:501"),"forged source handle rejected");
            equal(false,new String(java.util.Base64.getUrlDecoder().decode(sealed),StandardCharsets.UTF_8).contains("library:501"),"envelope does not expose source alias");
            byte[] tampered=java.util.Base64.getUrlDecoder().decode(sealed);tampered[20]^=1;
            equal(null,ContentLanguageMetadataProvenance.open(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(tampered)),"payload tampering rejected");
            tampered=java.util.Base64.getUrlDecoder().decode(sealed);tampered[tampered.length-1]^=1;
            equal(null,ContentLanguageMetadataProvenance.open(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(tampered)),"MAC tampering rejected");
            equal(null,ContentLanguageMetadataProvenance.open(sealed.substring(1)),"truncated envelope rejected");
            equal(null,ContentLanguageMetadataProvenance.open("not-valid-base64!"),"malformed encoding rejected");
            equal(null,ContentLanguageMetadataProvenance.open(new String(new char[32769]).replace('\0','A')),"oversized input rejected before decode");
            String longLabel=new String(new char[4097]).replace('\0','x');
            equal(null,ContentLanguageMetadataProvenance.seal(data(null,new String[]{longLabel,"artist","album"},TARGET)),"oversized field is skipped instead of truncated");
            String multiByte=new String(new char[4096]).replace('\0','曲');
            equal(null,ContentLanguageMetadataProvenance.seal(data(null,new String[]{multiByte,multiByte,multiByte},new String[]{multiByte,multiByte,multiByte})),"UTF encoded envelope limit enforced");
            equal(null,ContentLanguageMetadataProvenance.seal(data("x"+new String(new char[209]).replace('\0','x'),RAW,TARGET)),"unrepresentable source does not become public catalog");
            Path token=root.resolve("synthetic-envelope.txt");Files.write(token,sealed.getBytes(StandardCharsets.US_ASCII));
            equal(0,child("cold",root,token),"separate JVM restores with persisted key");
            ContentLanguageMetadataProvenance.prepare(root.toFile());
            equal(true,ContentLanguageMetadataProvenance.open(sealed)!=null,"preparation is idempotent");
            Path corrupt=Files.createDirectory(root.resolve("corrupt"));Files.write(corrupt.resolve("metadata-provenance.key"),new byte[]{0});
            equal(0,child("corrupt",corrupt,token),"cold corrupted key disables projection without rotation");
            Path invalid=root.resolve("not-directory");Files.write(invalid,new byte[]{1});
            try{ContentLanguageMetadataProvenance.prepare(invalid.toFile());throw new AssertionError("invalid storage accepted");}catch(IOException expected){checks++;}
            equal(false,ContentLanguageMetadataProvenance.ready(),"storage failure withdraws key readiness");
            equal(null,ContentLanguageMetadataProvenance.open(sealed),"no verification without prepared key");
            ContentLanguageMetadataProvenance.prepare(root.toFile());
            equal(true,ContentLanguageMetadataProvenance.open(sealed)!=null,"safe storage recovery restores original key");
            System.out.println(checks+" provenance assertions passed including separate cold JVM checks; no Android/LSPosed validation");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(root)){for(Path path:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(path);}
        }
    }
}
