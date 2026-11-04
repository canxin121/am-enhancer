package cn.cxits.amenhancer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Extra source rows and feedback for audited, user-initiated native toggles. */
final class ContentLanguageExternalLyricsUi {
    private static final Map<Object,PopupContext> attached=Collections.synchronizedMap(new WeakHashMap<>());
    // At most one user request per axis. Toasts use an application context;
    // guarded host callbacks live only until completion, invalidation, or the
    // bounded deadline. Popup map entries are removed just after detachment.
    private static final Map<Boolean,FeedbackSession> feedback=new HashMap<>();
    private ContentLanguageExternalLyricsUi(){}
    private static final class PopupContext {
        final WeakReference<Context> context;
        final Context application;
        final ContentLanguageCache.Item song;
        final BooleanSupplier current;
        final Runnable onUpdate;
        final Function<Boolean,String> nativeSource;
        final Function<Boolean,Boolean> appleAvailable;
        PopupContext(Context context,ContentLanguageCache.Item song,BooleanSupplier current,
                     Runnable onUpdate,Function<Boolean,String> nativeSource,
                     Function<Boolean,Boolean> appleAvailable){
            this.context=new WeakReference<>(context);
            Context app=context.getApplicationContext();
            this.application=app==null?context:app;
            this.song=song;this.current=current;this.onUpdate=onUpdate;
            this.nativeSource=nativeSource;this.appleAvailable=appleAvailable;
        }
    }
    static boolean isCurrent(BooleanSupplier current){
        try{return current!=null&&current.getAsBoolean();}
        catch(RuntimeException stale){return false;}
    }
    static String failureReason(String code){
        if(code==null)return "此来源暂未能应用";
        switch(code){
            case "FETCH_FAILED":return "歌词请求未完成";
            case "NETWORK_TIMEOUT":return "连接歌词平台超时";
            case "NETWORK_UNAVAILABLE":return "无法连接歌词平台";
            case "PROVIDER_RATE_LIMIT":return "平台暂时限制请求，请稍后再试";
            case "PROVIDER_UNAVAILABLE":return "歌词平台暂时不可用";
            case "PROVIDER_REJECTED":return "平台未提供此版本的歌词";
            case "SOURCE_RESPONSE_INVALID":return "平台返回的歌词数据无效";
            case "SOURCE_NO_LYRICS":return "此版本没有歌词内容";
            case "SOURCE_UNSYNCED":return "此版本没有可校验的同步原文";
            case "SOURCE_TRANSLATION_MISSING":return "此版本没有翻译";
            case "SOURCE_PRONUNCIATION_MISSING":return "此版本没有注音";
            case "SOURCE_DECODE_FAILED":return "此版本歌词格式暂不支持";
            case "FETCH_TIMEOUT":return "歌词下载超时";
            case "FETCH_QUEUE_FULL":return "歌词请求较多，请稍后重试";
            case "APPLY_TIMEOUT":return "应用歌词超时";
            case "SOURCE_UNAVAILABLE":return "此来源没有对应歌词内容";
            case "SOURCE_IDENTITY_MISMATCH":
            case "IDENTITY_CHANGED":return "歌曲信息已变化，无法应用";
            case "POINTER_UNAVAILABLE":return "原生歌词已重新载入，请重试";
            case "IDENTITY_PENDING":return "正在等待当前歌词绑定，请稍后重试";
            case "ALIGNMENT_REJECTED":return "歌词无法与原文可靠对齐";
            case "UNSUPPORTED_LANGUAGE":return "此来源的语言暂不支持";
            case "NATIVE_TRACK_MISSING":return "原生歌词未提供对应轨道";
            case "NATIVE_SELECTION_REJECTED":return "Apple Music 未接受此来源";
            case "NATIVE_CONTENT_UNVERIFIED":return "未确认到有效歌词内容";
            case "NATIVE_CONTENT_CHANGED":return "歌词内容已变化，需重新应用";
            case "NATIVE_PARSE_REJECTED":return "Apple Music 无法解析该歌词";
            case "NATIVE_BIND_REJECTED":return "此来源未能接入当前歌词";
            default:return "此来源暂未能应用";
        }
    }
    static boolean alreadyActive(ContentLanguageExternalLyrics.RequestState state,String selected,String actual){
        boolean realSource=ContentLanguageExternalLyrics.APPLE.equals(actual)
            ||actual!=null&&(actual.startsWith("qq:")&&actual.length()>3
                ||actual.startsWith("netease:")&&actual.length()>8);
        return state!=null&&realSource&&(actual.equals(selected)||ContentLanguageExternalLyrics.AUTO.equals(selected))
            &&("IDLE".equals(state.phase)||"APPLIED".equals(state.phase));
    }
    private static String actual(PopupContext binding,boolean translation){
        try{
            String source=binding.nativeSource.apply(translation);
            return source==null?"":source;
        }catch(RuntimeException stale){return "";}
    }
    /**
     * Called only after an audited native click changes this axis from off to
     * on successfully. The host has already dismissed the original popup.
     * Never call from a native setter observer or replace host listeners.
     */
    static void nativeToggle(Object popup,boolean translation){
        PopupContext binding=attached.get(popup);
        if(binding==null||!isCurrent(binding.current))return;
        Handler main=new Handler(Looper.getMainLooper());
        main.post(()->{
            if(!isCurrent(binding.current))return;
            FeedbackSession previous=feedback.get(translation);
            if(previous!=null)previous.close();
            ContentLanguageExternalLyrics.RequestState before=
                ContentLanguageExternalLyrics.requestState(binding.song,translation);
            String choice=ContentLanguageExternalLyrics.selected(binding.song,translation);
            String actual=actual(binding,translation);
            // AUTO keeps an available official track; an already verified
            // active source needs no new parse. Pending manual requests still
            // require their own source, never the previous Apple selection.
            if(alreadyActive(before,choice,actual)){
                Toast.makeText(binding.application,translation?"翻译已开启":"注音已开启",Toast.LENGTH_SHORT).show();
                return;
            }
            ContentLanguageExternalLyrics.observe(binding.song,binding.onUpdate);
            ContentLanguageExternalLyrics.RequestState state=
                ContentLanguageExternalLyrics.requestCurrent(binding.song,translation);
            if(state.requestId<=0){
                if(isCurrent(binding.current))
                    Toast.makeText(binding.application,"暂未找到可用的"+(translation?"翻译":"注音")
                        +"，可打开来源列表重试",Toast.LENGTH_LONG).show();
                return;
            }
            FeedbackSession session=new FeedbackSession(binding,translation,state.requestId,main);
            feedback.put(translation,session);
            session.start();
        });
    }
    /** A confirmed user disable only cancels notices; it changes no selection. */
    static void nativeToggleOff(Object popup,boolean translation){
        PopupContext binding=attached.get(popup);
        if(binding==null||!isCurrent(binding.current))return;
        new Handler(Looper.getMainLooper()).post(()->{
            if(!isCurrent(binding.current))return;
            FeedbackSession session=feedback.get(translation);
            if(session!=null&&ContentLanguageExternalLyrics.requestState(binding.song,translation).requestId==session.requestId)
                session.close();
        });
    }
    private static final class FeedbackSession {
        final PopupContext binding;
        final boolean translation;
        final long requestId;
        final Handler main;
        final Runnable timeout;
        final Runnable update;
        Runnable unsubscribe=()->{};
        ContentLanguageExternalLyrics.RequestState deadlineState;
        boolean closed,started;
        FeedbackSession(PopupContext binding,boolean translation,long requestId,Handler main){
            this.binding=binding;this.translation=translation;this.requestId=requestId;this.main=main;
            update=this::read;
            timeout=this::read;
        }
        void start(){
            unsubscribe=ContentLanguageExternalLyrics.observeRequest(binding.song,translation,state->{
                main.removeCallbacks(update);
                main.post(update);
            });
            read();
        }
        void read(){
            if(closed)return;
            if(!isCurrent(binding.current)){close();return;}
            // Read the newest state after dispatching to main, so a queued old
            // FETCHING event cannot overwrite a newer terminal notification.
            ContentLanguageExternalLyrics.RequestState state=
                ContentLanguageExternalLyrics.requestState(binding.song,translation);
            if(state.requestId!=requestId){close();return;}
            String track=translation?"翻译":"注音";
            if("FETCHING".equals(state.phase)||"APPLYING".equals(state.phase)){
                if(!started){
                    started=true;
                    Toast.makeText(binding.application,("FETCHING".equals(state.phase)?"正在获取":"正在应用")
                        +track+"…",Toast.LENGTH_SHORT).show();
                }
                if(state!=deadlineState){
                    deadlineState=state;
                    main.removeCallbacks(timeout);
                    // requestState owns the actual monotonic deadline. This
                    // one read exposes its timeout even with the popup closed.
                    main.postDelayed(timeout,"FETCHING".equals(state.phase)?45_250:30_250);
                }
                return;
            }
            String message;
            if("APPLIED".equals(state.phase)){
                String source=actual(binding,translation);
                message=!source.isEmpty()&&source.equals(state.requestedKey)
                    ?track+"已应用":track+"尚未在当前歌词生效，可打开来源列表重试";
            }else if("FAILED".equals(state.phase)){
                message=track+"未应用："+failureReason(state.reasonCode)+"，可在来源列表重试";
            }else{close();return;}
            close();
            if(isCurrent(binding.current))
                Toast.makeText(binding.application,message,"APPLIED".equals(state.phase)
                    ?Toast.LENGTH_SHORT:Toast.LENGTH_LONG).show();
        }
        void close(){
            if(closed)return;
            closed=true;
            main.removeCallbacks(timeout);main.removeCallbacks(update);
            unsubscribe.run();
            if(feedback.get(translation)==this)feedback.remove(translation);
        }
    }
    /**
     * Called while the audited host click constructs its PopupWindow. Keep its
     * weak context through dismissal; nativeToggle runs after host onClick.
     */
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current){
        return attach(popup,song,current,()->ContentLanguageLyricsHooks.externalResultReady(song),
            track->"",track->false);
    }
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,Runnable onUpdate){
        return attach(popup,song,current,onUpdate,track->"",track->false);
    }
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,
                          Runnable onUpdate,Function<Boolean,String> nativeSource){
        return attach(popup,song,current,onUpdate,nativeSource,track->false);
    }
    static boolean attach(Object popup,ContentLanguageCache.Item song,BooleanSupplier current,
                          Runnable onUpdate,Function<Boolean,String> nativeSource,
                          Function<Boolean,Boolean> appleAvailable){
        if(!(popup instanceof PopupWindow)||song==null||!isCurrent(current))return false;
        PopupWindow window=(PopupWindow)popup;
        View view=window.getContentView();
        if(!(view instanceof LinearLayout))return false;
        LinearLayout parent=(LinearLayout)view;
        if(parent.getChildCount()<2||parent.getChildCount()>16)return false;
        PopupContext binding=new PopupContext(parent.getContext(),song,current,onUpdate,nativeSource,appleAvailable);
        PopupContext previous=attached.put(window,binding);
        removeAfterDetach(view,window,binding);
        if(previous!=null)return true;
        try{
            parent.addView(button(parent,"选择翻译来源…",true,window));
            parent.addView(button(parent,"选择注音来源…",false,window));
            if(window.isShowing())window.update();
            return true;
        }catch(RuntimeException failure){attached.remove(window);return false;}
    }
    private static void removeAfterDetach(View view,PopupWindow window,PopupContext binding){
        WeakReference<PopupWindow> owner=new WeakReference<>(window);
        WeakReference<PopupContext> expected=new WeakReference<>(binding);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View attachedView){}
            @Override public void onViewDetachedFromWindow(View detachedView){
                detachedView.removeOnAttachStateChangeListener(this);
                // Native onClick dismisses first, then its after-hook obtains
                // this context. Remove it on the next main turn, not here.
                new Handler(Looper.getMainLooper()).post(()->{
                    PopupWindow popup=owner.get();
                    PopupContext context=expected.get();
                    if(popup!=null&&context!=null&&attached.get(popup)==context)
                        attached.remove(popup);
                });
            }
        });
    }
    private static int dp(Context ctx,int value){return (int)(ctx.getResources().getDisplayMetrics().density*value+.5f);}
    private static TextView button(LinearLayout parent,String text,boolean translation,PopupWindow popup){
        Context ctx=parent.getContext();TextView button=new TextView(ctx);
        button.setText(text);button.setTextSize(TypedValue.COMPLEX_UNIT_SP,14);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(ctx,18),dp(ctx,11),dp(ctx,18),dp(ctx,11));
        int nativeColor=findTextColor(parent);
        if(nativeColor!=0)button.setTextColor(nativeColor);
        TypedValue highlight=new TypedValue();
        if(ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,highlight,true)&&highlight.resourceId!=0)
            button.setBackgroundResource(highlight.resourceId);
        button.setOnClickListener(v->{
            PopupContext binding=attached.get(popup);
            if(binding==null)return;
            Context context=binding.context.get();
            if(context==null||!ensureModuleAccess(context))return;
            if(!isCurrent(binding.current)){
                Toast.makeText(context,"当前歌词正在刷新，请重新打开来源列表",Toast.LENGTH_SHORT).show();return;
            }
            FeedbackSession previous=feedback.get(translation);
            if(previous!=null)previous.close();
            popup.dismiss();
            ContentLanguageSourcePicker.show(context,binding.song,translation,binding.current,
                binding.onUpdate,binding.nativeSource,binding.appleAvailable);
        });
        button.setMinimumHeight(dp(ctx,45));
        button.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        return button;
    }
    /** The Android 11 package-visibility grant can be withdrawn by an APK
     * replacement. Reconnect only after this explicit foreground user click,
     * through the existing platform-verified host bootstrap. Never fake caller
     * identity, edit permission state, or silently change USB configuration. */
    private static boolean ensureModuleAccess(Context context){
        try{
            Class<?> access=Class.forName("cn.cxits.amenhancer.ModuleAccess");
            java.lang.reflect.Method read=access.getDeclaredMethod("call",Context.class,String.class,android.os.Bundle.class);
            read.setAccessible(true);read.invoke(null,context,"read",null);return true;
        }catch(java.lang.reflect.InvocationTargetException unavailable){
            Throwable cause=unavailable.getCause();
            try{
                Class<?> access=Class.forName("cn.cxits.amenhancer.ModuleAccess");
                java.lang.reflect.Method check=access.getDeclaredMethod("unavailable",Throwable.class);check.setAccessible(true);
                if(!Boolean.TRUE.equals(check.invoke(null,cause)))throw new IllegalStateException("Module read rejected");
                Context current=context;
                for(int i=0;i<10&&!(current instanceof android.app.Activity)&&current instanceof android.content.ContextWrapper;i++){
                    Context next=((android.content.ContextWrapper)current).getBaseContext();if(next==current)break;current=next;
                }
                if(!(current instanceof android.app.Activity))throw new IllegalStateException("No foreground host activity");
                java.lang.reflect.Method connect=access.getDeclaredMethod("connect",android.app.Activity.class);connect.setAccessible(true);
                connect.invoke(null,current);
                Toast.makeText(context,"正在连接模块，请再次打开来源列表",Toast.LENGTH_SHORT).show();
            }catch(Exception denied){Toast.makeText(context,"模块服务暂未连接，请在设置中重新连接",Toast.LENGTH_LONG).show();}
            return false;
        }catch(Exception unavailable){Toast.makeText(context,"模块服务暂未连接，请在设置中重新连接",Toast.LENGTH_LONG).show();return false;}
    }
    private static int findTextColor(View group){
        if(group instanceof TextView)return ((TextView)group).getCurrentTextColor();
        if(group instanceof ViewGroup){
            ViewGroup parent=(ViewGroup)group;
            for(int i=0;i<parent.getChildCount();i++){
                int color=findTextColor(parent.getChildAt(i));if(color!=0)return color;
            }
        }
        return 0;
    }
}
