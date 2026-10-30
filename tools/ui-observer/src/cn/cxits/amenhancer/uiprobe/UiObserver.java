package cn.cxits.amenhancer.uiprobe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Separate self-targeted instrumentation. It observes, never injects input.
 * Root/list/field IDs are exact allowlists, and playback controls are excluded.
 * No screenshot, input, settings, host preference or media API is used.
 */
public final class UiObserver extends Instrumentation {
    private static final String TAG="AMEnhancerUIProbe", HOST="com.apple.android.music";
    private static final int INTERVAL_MS=150, MAX_NODES=1200, MAX_DEPTH=40, MAX_ROWS=64, MAX_FIELDS=16, LOG_CHARS=3500;
    private final AtomicBoolean finished=new AtomicBoolean();
    private final ProbeText text=new ProbeText();
    private final List<String> listIds=new ArrayList<>();
    private final Set<String> fieldIds=new LinkedHashSet<>();
    private long durationMs=45000, started, deadline, stableSince;
    private volatile long samples, skipped, errors, firstCjk=-1;
    private String run, previousFingerprint="";
    private UiAutomation automation;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        try {
            if(arguments==null) throw new IllegalArgumentException();
            durationMs=Long.parseLong(arguments.getString("duration_ms","45000"));
            if(durationMs<1000 || durationMs>90000) throw new IllegalArgumentException();
            listIds.addAll(ids(arguments.getString("list_ids",""),8));
            fieldIds.addAll(ids(arguments.getString("field_ids",""),8));
            if(listIds.isEmpty() || fieldIds.isEmpty()) throw new IllegalArgumentException();
            run=text.hash("run","observer");
            started=SystemClock.elapsedRealtime(); deadline=started+durationMs;
            // Own application main thread only. Even a stalled accessibility
            // Binder read cannot extend the requested observation indefinitely.
            new Handler(Looper.getMainLooper()).postDelayed(()->finishOnce("DEADLINE"),durationMs);
            start();
        } catch(Throwable invalid) { finishOnce("INVALID_ARGUMENTS"); }
    }

    private static Set<String> ids(String raw,int maximum) {
        Set<String> ids=new LinkedHashSet<>();
        for(String part:raw.split(",")) {
            String id=part.trim();
            if(!ProbeText.validId(id) || ProbeText.excluded(id)) throw new IllegalArgumentException();
            ids.add(id);
        }
        if(ids.size()>maximum) throw new IllegalArgumentException();
        return ids;
    }

    @Override public void onStart() {
        try {
            // Do not disable or suppress the user's accessibility services.
            automation=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo ownInfo=automation.getServiceInfo();
            ownInfo.flags|=AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(ownInfo);
            JSONObject start=new JSONObject();
            start.put("event","start").put("run",run).put("sampleElapsedMs",started)
                .put("durationMs",durationMs).put("intervalMs",INTERVAL_MS)
                .put("listIds",new JSONArray(listIds)).put("fieldIds",new JSONArray(fieldIds));
            emit(start);
            long next=SystemClock.elapsedRealtime();
            while(!finished.get() && SystemClock.elapsedRealtime()+INTERVAL_MS<deadline) {
                long now=SystemClock.elapsedRealtime();
                if(now<next) SystemClock.sleep(Math.min(INTERVAL_MS,next-now));
                if(finished.get()) break;
                sample();
                next+=INTERVAL_MS;
                long after=SystemClock.elapsedRealtime();
                if(after>next) { long missed=(after-next)/INTERVAL_MS+1; skipped+=missed; next+=missed*INTERVAL_MS; }
            }
            finishOnce("COMPLETE");
        } catch(Throwable failure) { errors++; finishOnce("OBSERVER_ERROR"); }
    }

    private static final class Frame {
        int visited, lists, progress, rowsWithCjk, fieldCount, chars, cjk, forwardLists, backwardLists;
        boolean partial;
        final List<JSONObject> rows=new ArrayList<>();
        final StringBuilder fingerprint=new StringBuilder();
    }
    private static final class Row {
        int chars,cjk,fieldCount,progress;
        boolean partial;
        final JSONArray fields=new JSONArray();
        final StringBuilder fingerprint=new StringBuilder();
    }

    private void sample() throws Exception {
        long at=SystemClock.elapsedRealtime(), number=++samples;
        AccessibilityNodeInfo root=null; Frame frame=new Frame(); String state="READY";
        try {
            root=automation.getRootInActiveWindow();
            if(root==null) state="NO_ROOT";
            else if(!HOST.contentEquals(root.getPackageName()==null?"":root.getPackageName())) state="FOREIGN_WINDOW";
            else {
                Rect screen=new Rect(); root.getBoundsInScreen(screen);
                discover(root,screen,frame,0);
                if(frame.lists==0) state="NO_ALLOWED_LIST";
            }
        } catch(Throwable failure) { errors++; frame.partial=true; state="READ_ERROR"; }
        finally { if(root!=null) root.recycle(); }
        long end=SystemClock.elapsedRealtime();
        String fingerprint=text.hash("screen",state+":"+frame.fingerprint);
        if(!fingerprint.equals(previousFingerprint) || frame.partial) { previousFingerprint=fingerprint; stableSince=end; }
        if(frame.rowsWithCjk>0 && firstCjk<0) firstCjk=at;
        JSONObject header=new JSONObject().put("event","sample").put("run",run).put("sample",number)
            .put("sampleElapsedMs",at).put("sampleEndElapsedMs",end).put("readDurationMs",end-at)
            .put("state",state).put("listCount",frame.lists).put("rowCount",frame.rows.size())
            .put("scrollForwardListCount",frame.forwardLists).put("scrollBackwardListCount",frame.backwardLists)
            .put("cjkRowCount",frame.rowsWithCjk).put("fieldCount",frame.fieldCount)
            .put("charCount",frame.chars).put("cjkCount",frame.cjk).put("progressBarCount",frame.progress)
            .put("fingerprint",fingerprint).put("stableMs",Math.max(0,end-stableSince))
            .put("partial",frame.partial).put("visitedNodes",frame.visited).put("skippedIntervals",skipped);
        emit(header);
        // Each row is split into bounded parts if needed. Reassemble by
        // run/sample/row/part. There is no raw text in any part.
        int rowIndex=0;
        for(JSONObject row:frame.rows) {
            row.put("event","row").put("run",run).put("sample",number).put("row",rowIndex++);
            JSONArray fields=row.getJSONArray("fields"); row.remove("fields");
            int parts=Math.max(1,(fields.length()+3)/4);
            for(int part=0;part<parts;part++) {
                JSONArray slice=new JSONArray();
                for(int i=part*4;i<Math.min(fields.length(),part*4+4);i++) slice.put(fields.get(i));
                emit(new JSONObject(row.toString()).put("part",part).put("parts",parts).put("fields",slice));
            }
        }
        emit(new JSONObject().put("event","sample_end").put("run",run).put("sample",number)
            .put("sampleElapsedMs",at).put("rows",frame.rows.size()).put("fingerprint",fingerprint));
    }

    private void discover(AccessibilityNodeInfo node,Rect screen,Frame frame,int depth) throws Exception {
        if(finished.get() || !visit(node,frame,depth,true)) return;
        String id=node.getViewIdResourceName();
        int list=listIds.indexOf(id);
        if(list>=0) {
            frame.lists++;
            int actions=node.getActions();
            if((actions&AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)!=0) frame.forwardLists++;
            if((actions&AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)!=0) frame.backwardLists++;
            for(int i=0;i<node.getChildCount();i++) {
                AccessibilityNodeInfo child=node.getChild(i);
                if(child==null) continue;
                try {
                    if(!child.isVisibleToUser() || ProbeText.excluded(child.getViewIdResourceName())) continue;
                    Rect bounds=new Rect(); child.getBoundsInScreen(bounds);
                    if(!bounds.intersect(screen)) continue;
                    if(frame.rows.size()>=MAX_ROWS) {frame.partial=true;break;}
                    Row row=new Row(); fields(child,screen,frame,row,depth+1);
                    frame.progress+=row.progress;
                    if(row.fieldCount==0) continue;
                    String fingerprint=text.hash("row",list+":"+bounds.toShortString()+":"+row.fingerprint);
                    AccessibilityNodeInfo.CollectionItemInfo itemInfo=child.getCollectionItemInfo();
                    JSONObject result=new JSONObject().put("list",list).put("bounds",rect(bounds))
                        .put("nativeRowIndex",itemInfo==null?-1:itemInfo.getRowIndex())
                        .put("charCount",row.chars).put("cjkCount",row.cjk).put("fieldCount",row.fieldCount)
                        .put("progressBarCount",row.progress).put("partial",row.partial)
                        .put("fingerprint",fingerprint).put("fields",row.fields);
                    frame.rows.add(result); frame.fieldCount+=row.fieldCount; frame.chars+=row.chars; frame.cjk+=row.cjk;
                    if(row.cjk>0) frame.rowsWithCjk++;
                    frame.partial|=row.partial; frame.fingerprint.append(list).append(':').append(fingerprint).append(';');
                } finally {child.recycle();}
            }
            return;
        }
        if(isProgress(node)) frame.progress++;
        for(int i=0;i<node.getChildCount();i++) {
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null) continue;
            try {discover(child,screen,frame,depth+1);} finally {child.recycle();}
            if(frame.visited>=MAX_NODES || finished.get()) break;
        }
    }

    private void fields(AccessibilityNodeInfo node,Rect screen,Frame frame,Row row,int depth) throws Exception {
        if(finished.get() || !visit(node,frame,depth,false)) {row.partial|=frame.partial;return;}
        if(isProgress(node)) row.progress++;
        String id=node.getViewIdResourceName();
        if(fieldIds.contains(id)) {
            if(row.fieldCount>=MAX_FIELDS) {row.partial=true;return;}
            Rect bounds=new Rect(); node.getBoundsInScreen(bounds);
            if(bounds.intersect(screen)) {
                // Only these explicit title/subtitle fields are ever read.
                ProbeText.Value value=text.measure(node.getText());
                row.fields.put(new JSONObject().put("id",ProbeText.safeId(id)).put("bounds",rect(bounds))
                    .put("charCount",value.chars).put("cjkCount",value.cjk).put("textHash",value.hash).put("truncated",value.truncated));
                row.chars+=value.chars; row.cjk+=value.cjk; row.fieldCount++; row.partial|=value.truncated;
                row.fingerprint.append(ProbeText.safeId(id)).append(':').append(bounds.toShortString()).append(':').append(value.hash).append(';');
            }
        }
        for(int i=0;i<node.getChildCount();i++) {
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null) continue;
            try {fields(child,screen,frame,row,depth+1);} finally {child.recycle();}
            if(frame.visited>=MAX_NODES || finished.get()) break;
        }
    }

    private boolean visit(AccessibilityNodeInfo node,Frame frame,int depth,boolean discovering) {
        if(depth>MAX_DEPTH || ++frame.visited>MAX_NODES) {frame.partial=true;return false;}
        return node.isVisibleToUser() && ProbeText.canTraverse(node.getViewIdResourceName(),discovering)
            && HOST.contentEquals(node.getPackageName()==null?"":node.getPackageName());
    }
    private static boolean isProgress(AccessibilityNodeInfo node) {
        CharSequence type=node.getClassName(); return type!=null && type.toString().endsWith("ProgressBar");
    }
    private static JSONArray rect(Rect r) {return new JSONArray().put(r.left).put(r.top).put(r.right).put(r.bottom);}
    private void emit(JSONObject value) {
        if(finished.get()) return;
        String line=value.toString();
        if(line.length()>LOG_CHARS) {errors++; return;}
        Log.i(TAG,line);
    }
    private void finishOnce(String state) {
        if(!finished.compareAndSet(false,true)) return;
        Bundle result=new Bundle();
        result.putString("state",state); result.putString("run",run==null?"":run);
        result.putLong("samples",samples); result.putLong("errors",errors);
        result.putLong("startedElapsedMs",started); result.putLong("finishedElapsedMs",SystemClock.elapsedRealtime());
        result.putLong("firstObservedCjkElapsedMs",firstCjk); result.putLong("skippedIntervals",skipped);
        result.putString("timelineTag",TAG); result.putBoolean("readOnly",true);
        try {
            Log.i(TAG,new JSONObject().put("event","finish").put("run",run==null?"":run).put("state",state)
                .put("samples",samples).put("errors",errors).put("sampleElapsedMs",SystemClock.elapsedRealtime())
                .put("firstObservedCjkElapsedMs",firstCjk).put("skippedIntervals",skipped).toString());
        } catch(Exception ignored) {}
        finish("INVALID_ARGUMENTS".equals(state)||"OBSERVER_ERROR".equals(state)?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
}
