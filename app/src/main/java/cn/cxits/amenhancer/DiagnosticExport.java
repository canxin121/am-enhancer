package cn.cxits.amenhancer;
import android.content.*;
import android.net.Uri;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Explicit user-initiated export via SAF. No broad storage or network permissions. */
final class DiagnosticExport {
    private DiagnosticExport(){}
    static JSONObject selected(Bundle b,String... keys)throws JSONException{
        JSONObject out=new JSONObject();if(b==null)return out;
        for(String key:keys){Object value=b.get(key);if(value==null)continue;if(value instanceof String)out.put(key,LogPrivacy.clean((String)value,8192));else if(value instanceof Number||value instanceof Boolean)out.put(key,value);}
        return out;
    }
    static JSONObject state(Bundle b)throws JSONException{
        JSONObject out=selected(b,"mode","armed","leased","revision","outputConfigRevision","api","appleInstalled","appleVersion","appleCode","versionMatchBasis","compatibilityPolicy","hostSignaturePolicy","hookObserved","sinkObserved","faultBlocking","faultStage","faultSummary","faultAt","audioAgeMs","statusAgeMs","detailedUntil","logsBytes","logsDropped","logsWriteErrors");
        out.put("audio",selected(b==null?null:b.getBundle("audio"),"sourceRate","sourceBits","outputRate","outputBits","resampled","outputConfigRevision","requestedOutputRate","outputRateFallback","outputSlotBytes","accepted","completed","delta","queued","gain","gainMode","playing","running","signalFrames","silenceFrames","peakPpm","hardwareState"));
        out.put("processing",selected(b==null?null:b.getBundle("processing"),"soundCheck","requestedGain","appliedGain","gainCapped","outputBitPerfectClaim","updatedMs"));
        out.put("usb_volume",selected(b==null?null:b.getBundle("usbVolume"),"ready","level","gain","sequence","connection","origin"));
        Bundle runtime=b==null?null:b.getBundle("runtime");JSONObject runtimeJson=selected(runtime,"installedBuildId","installedCommit","installedApkSha256","installedBuildEpoch","protocol");org.json.JSONArray peers=new org.json.JSONArray();if(runtime!=null){java.util.ArrayList<Bundle> list=runtime.getParcelableArrayList("hosts");if(list!=null)for(Bundle peer:list){JSONObject p=selected(peer,"buildId","commit","buildEpoch","protocol","process","pid","uid","seenElapsedMs","matchesInstalled","liveRouteHook","playerHook","foregroundHook","focusHook");p.put("foregroundState",selected(peer.getBundle("foregroundState"),"visible","serviceCreated","foreground","nativePlaying","playIntent","retaining","preparing","lastError"));p.put("platformAudio",selected(peer.getBundle("platformAudio"),"phase","type","piid","uid","pid","registered","observedActive","systemGain","error","audioTrackCreated","freezerPolicyChanged","progressAgeMs"));p.put("outputHandoff",selected(peer.getBundle("outputHandoff"),"localRequested","revision","usbSinkCount","usbSessionCount","systemAudioBlocked","usbVolumeActive","usbVolumeSessionCount","restoreError"));p.put("systemRoute",selected(peer.getBundle("systemRoute"),"usbActive","restorePending","previousType"));p.put("rendererQueue",selected(peer.getBundle("rendererQueue"),"physicalOwners","renderers"));peers.put(p);}}runtimeJson.put("hosts",peers);out.put("runtime",runtimeJson);
        out.put("automaticUsb",selected(b,"usbAutoEnabled","autoUsbState","autoSafetyApproved"));out.put("outputPreferences",selected(b==null?null:b.getBundle("outputPreferences"),"rate","bits","bufferMs"));
        out.put("physical_dac_verified",false);out.put("status",LogPrivacy.clean(b==null?"":b.getString("status",""),8192));return out;
    }
    static String summary(Bundle b){
        try{return "AM Enhancer "+Compatibility.VERSION+"\nAndroid API: "+Build.VERSION.SDK_INT+"\nThis snapshot is not proof of physical DAC output.\n\n"+state(b).toString(2)+"\n\nFIRST ERROR\n"+LogPrivacy.clean(b==null?"":b.getString("faultDetail",""),8192)+"\n";}
        catch(JSONException e){return "Diagnostic serialization failed: "+e.getClass().getSimpleName();}
    }
    static String write(Context c,Uri target)throws Exception{
        Bundle b=c.getContentResolver().call(ConfigProvider.URI,"read",null,null);if(b==null)b=Bundle.EMPTY;
        try(OutputStream out=c.getContentResolver().openOutputStream(target,"wt")){if(out==null)throw new IOException("Document provider returned no output stream");return writeTo(c,out,b);}
    }
    static String writeTo(Context c,OutputStream destination,Bundle b)throws Exception{
        DiagnosticLog log=DiagnosticLog.get(c);log.record("EXPORT_REQUEST","User requested a local redacted diagnostic archive.","I","module",android.os.Process.myUid(),android.os.Process.myPid());
        DiagnosticLog.Snapshot snap=log.snapshot();String id=UUID.randomUUID().toString();
        LinkedHashMap<String,byte[]> entries=new LinkedHashMap<>();
        entries.put("summary.txt",summary(b).getBytes(StandardCharsets.UTF_8));
        JSONObject environment=new JSONObject();environment.put("module_version",Compatibility.VERSION);environment.put("module_build_id",BuildStamp.ID);environment.put("module_source_commit",BuildStamp.COMMIT);environment.put("runtime_protocol",BuildStamp.PROTOCOL);environment.put("module_version_code",Compatibility.MODULE_VERSION_CODE);environment.put("android_api",Build.VERSION.SDK_INT);environment.put("android_release",LogPrivacy.clean(Build.VERSION.RELEASE,64));environment.put("manufacturer",LogPrivacy.clean(Build.MANUFACTURER,100));environment.put("model",LogPrivacy.clean(Build.MODEL,100));environment.put("supported_abis",new JSONArray(Arrays.asList(Build.SUPPORTED_ABIS)));environment.put("test_coverage_note","Hardware and API37 validation must not be inferred from emulator checks.");environment.put("export_id",id);
        entries.put("environment.json",environment.toString(2).getBytes(StandardCharsets.UTF_8));entries.put("state.json",state(b).toString(2).getBytes(StandardCharsets.UTF_8));
        JSONObject fault=selected(b,"faultBlocking","faultStage","faultSummary","faultAt");fault.put("detail",LogPrivacy.clean(b.getString("faultDetail",""),8192));entries.put("first_error.json",fault.toString(2).getBytes(StandardCharsets.UTF_8));
        for(Map.Entry<String,byte[]> e:snap.files.entrySet())entries.put("events/"+e.getKey(),e.getValue());
        entries.put("README.txt",("AM Enhancer local diagnostic archive\nContains: bounded module/host events, settings/output snapshot and first failure.\nNo global logcat, raw PCM, track names, account credentials, USB serial, device fingerprint or arbitrary application files are collected. URL/email/token/path patterns are scrubbed, but review before sharing. Model/version/UID/PID and event timing are intentionally retained.\nFour 256 KiB JSONL segments, seven-day rolling retention. Detailed mode automatically ends after 15 minutes. Exports stay wherever you chose to save them; deleting module logs does not delete exported files.\nSound Check is accepted; applied gain is capped at 1.0 for safety. Normalization/attenuation is not claimed bit-perfect.\n").getBytes(StandardCharsets.UTF_8));
        JSONObject manifest=new JSONObject();manifest.put("schema",1);manifest.put("export_id",id);manifest.put("created_ms",System.currentTimeMillis());manifest.put("logs",selected(snap.stats,"session","bytes","recordedThisProcess","dropped","writeErrors","lastWriteError","queueDepth","diskLimit"));JSONArray items=new JSONArray();
        for(Map.Entry<String,byte[]> e:entries.entrySet()){JSONObject item=new JSONObject();item.put("name",e.getKey());item.put("bytes",e.getValue().length);item.put("sha256",hex(MessageDigest.getInstance("SHA-256").digest(e.getValue())));items.put(item);}manifest.put("entries",items);entries.put("manifest.json",manifest.toString(2).getBytes(StandardCharsets.UTF_8));
        try(ZipOutputStream zip=new ZipOutputStream(destination)){for(Map.Entry<String,byte[]> e:entries.entrySet()){zip.putNextEntry(new ZipEntry(e.getKey()));zip.write(e.getValue());zip.closeEntry();}}
        log.record("EXPORT_COMPLETE","export_id="+id+" entries="+entries.size(),"I","module",android.os.Process.myUid(),android.os.Process.myPid());return id;
    }
    private static String hex(byte[] data){StringBuilder s=new StringBuilder();for(byte b:data)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
}
