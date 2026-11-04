package cn.cxits.amenhancer;

/**
 * Executes the production UI decisions without constructing Android views.
 * Android API classes stay on the classpath; no fake native track is used.
 */
public final class ContentLanguageLyricsFeedbackTests {
    private static int checks;
    private static void check(boolean condition,String message){
        checks++;if(!condition)throw new AssertionError(message);
    }
    private static ContentLanguageExternalLyrics.RequestState state(String key,String phase,String reason){
        return new ContentLanguageExternalLyrics.RequestState(17,key,phase,reason,0);
    }
    private static ContentLanguageSourcePicker.RowFeedback row(
            ContentLanguageExternalLyrics.RequestState state,String key,boolean actual,boolean translation){
        return ContentLanguageSourcePicker.feedback(state,key,actual,translation);
    }
    public static void main(String[] args){
        for(boolean translation:new boolean[]{true,false}){
            String axis=translation?"翻译":"注音";
            ContentLanguageExternalLyrics.RequestState fetching=state("qq:42","FETCHING","");
            ContentLanguageSourcePicker.RowFeedback pending=row(fetching,"qq:42",false,translation);
            check(pending.busy&&!pending.retry,"fetch is a pending request, not a retry");
            check(pending.message.equals("正在获取"+axis+"…"),"download phase names the correct axis");
            check(!ContentLanguageSourcePicker.canSelect(false,pending),"repeated taps do not duplicate a download");
            check(!ContentLanguageSourcePicker.canSelect(true,pending),"updating an active source also waits");
            check(row(fetching,"apple",true,translation)==ContentLanguageSourcePicker.RowFeedback.NONE,
                "the existing Apple row does not inherit the external request");
            check(row(fetching,"netease:42",false,translation)==ContentLanguageSourcePicker.RowFeedback.NONE,
                "another provider with the same numeric id is isolated");

            ContentLanguageSourcePicker.RowFeedback applying=row(state("qq:42","APPLYING",""),"qq:42",false,translation);
            check(applying.busy&&!applying.retry,"download completion still waits for native application");
            check(applying.message.equals("正在应用"+axis+"…"),"apply and download have distinct visible states");
            check(!ContentLanguageSourcePicker.canSelect(false,applying),"native apply is not started twice");

            ContentLanguageSourcePicker.RowFeedback failed=row(
                state("qq:42","FAILED","ALIGNMENT_REJECTED"),"qq:42",false,translation);
            check(!failed.busy&&failed.retry,"native alignment failure exits the spinner and permits retry");
            check(failed.message.contains("可靠对齐")&&failed.message.contains("轻点重试"),
                "alignment rejection is explained instead of silently returning to Apple");
            check(ContentLanguageSourcePicker.canSelect(false,failed),"failed external source can be retried");
            check(ContentLanguageSourcePicker.canSelect(true,failed),"failed refresh of an active source can be retried");

            ContentLanguageSourcePicker.RowFeedback applied=row(state("qq:42","APPLIED",""),"qq:42",true,translation);
            check(applied==ContentLanguageSourcePicker.RowFeedback.NONE,"a verified active row uses only its native checkmark");
            check(!ContentLanguageSourcePicker.canSelect(true,applied),"verified current source is not reloaded on every tap");
            ContentLanguageSourcePicker.RowFeedback stale=row(state("qq:42","APPLIED",""),"qq:42",false,translation);
            check(stale.retry&&!stale.busy,"an older success cannot hide loss of the actual native source");
            check(stale.message.contains("当前未生效"),"lost native confirmation remains visible");
            check(ContentLanguageSourcePicker.canSelect(false,stale),"a reparsed source without proof can be retried");
        }
        check(row(null,"qq:42",false,true)==ContentLanguageSourcePicker.RowFeedback.NONE,"missing request is idle");
        check(row(new ContentLanguageExternalLyrics.RequestState(0,"qq:42","FETCHING","",0),"qq:42",false,true)
            ==ContentLanguageSourcePicker.RowFeedback.NONE,"request zero never presents pending selection");
        check(row(state("qq:42","IDLE",""),"qq:42",false,true)
            ==ContentLanguageSourcePicker.RowFeedback.NONE,"idle has no fabricated feedback");

        ContentLanguageExternalLyrics.RequestState idle=state("","IDLE","");
        check(ContentLanguageExternalLyricsUi.alreadyActive(idle,"auto","apple"),"verified official AUTO source opens immediately");
        check(ContentLanguageExternalLyricsUi.alreadyActive(idle,"qq:42","qq:42"),"verified exact manual source opens immediately");
        check(ContentLanguageExternalLyricsUi.alreadyActive(state("netease:7","APPLIED",""),"auto","netease:7"),
            "AUTO may keep an already verified external source");
        check(!ContentLanguageExternalLyricsUi.alreadyActive(idle,"qq:42","apple"),
            "an old Apple track cannot satisfy a requested QQ source");
        check(!ContentLanguageExternalLyricsUi.alreadyActive(idle,"apple","qq:42"),
            "an old external track cannot satisfy an official selection");
        for(String phase:new String[]{"FETCHING","APPLYING","FAILED"}){
            check(!ContentLanguageExternalLyricsUi.alreadyActive(state("qq:42",phase,""),"qq:42","qq:42"),
                "pending or failed manual update cannot be suppressed by a previous active track");
            check(!ContentLanguageExternalLyricsUi.alreadyActive(state("auto",phase,""),"auto","apple"),
                "pending or failed AUTO update cannot be suppressed by a previous official track");
        }
        for(String unknown:new String[]{"","native","auto","off","qq:","netease:"}){
            check(!ContentLanguageExternalLyricsUi.alreadyActive(idle,"auto",unknown),
                "unverified provider marker is not evidence of an applied source");
        }
        check(!ContentLanguageExternalLyricsUi.alreadyActive(idle,"auto",null),"null source never bypasses a request");
        check(!ContentLanguageExternalLyricsUi.alreadyActive(null,"auto","apple"),"missing scoped request state is not enough");

        String[] reasons={"FETCH_FAILED","FETCH_TIMEOUT","FETCH_QUEUE_FULL","APPLY_TIMEOUT","SOURCE_UNAVAILABLE",
            "SOURCE_IDENTITY_MISMATCH","IDENTITY_CHANGED","ALIGNMENT_REJECTED","UNSUPPORTED_LANGUAGE",
            "NATIVE_TRACK_MISSING","NATIVE_SELECTION_REJECTED","NATIVE_CONTENT_UNVERIFIED",
            "NATIVE_CONTENT_CHANGED","NATIVE_PARSE_REJECTED","NATIVE_BIND_REJECTED",
            "POINTER_UNAVAILABLE","IDENTITY_PENDING","NETWORK_TIMEOUT","NETWORK_UNAVAILABLE",
            "SOURCE_NO_LYRICS","SOURCE_UNSYNCED","SOURCE_TRANSLATION_MISSING",
            "SOURCE_PRONUNCIATION_MISSING","SOURCE_DECODE_FAILED","PROVIDER_REJECTED","SOURCE_RESPONSE_INVALID"};
        for(String reason:reasons){
            String message=ContentLanguageExternalLyricsUi.failureReason(reason);
            check(!message.isEmpty()&&!message.equals("此来源暂未能应用")&&!message.contains(reason),
                "known failure has a user-facing reason without exposing internal codes");
        }
        check(!ContentLanguageExternalLyricsUi.failureReason("POINTER_UNAVAILABLE").contains("歌曲信息已变化"),
            "native pointer retirement is not mislabeled as the user changing songs");
        String unexpected="TOKEN=fixture-secret\nfull lyric text";
        check(ContentLanguageExternalLyricsUi.failureReason(unexpected).equals("此来源暂未能应用"),
            "unknown errors never expose tokens, content, or exception strings");
        check(ContentLanguageExternalLyricsUi.failureReason(null).equals("此来源暂未能应用"),"null failure is safe");
        check(ContentLanguageExternalLyricsUi.isCurrent(()->true),"valid current-song guard");
        check(!ContentLanguageExternalLyricsUi.isCurrent(()->false),"switched song suppresses feedback");
        check(!ContentLanguageExternalLyricsUi.isCurrent(null),"missing guard suppresses feedback");
        check(!ContentLanguageExternalLyricsUi.isCurrent(()->{throw new IllegalStateException("closed fixture");}),
            "released owner suppresses feedback instead of crashing the host");
        System.out.println("ContentLanguageLyricsFeedbackTests: "+checks+" checks passed");
    }
}
