package org.research.amhifi;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Native Apple Settings -> USB HiFi category. All storage/USB authorization still belongs to module broker. */
final class AppleSettings {
    private static final String CATEGORY="org.research.amhifi.settings";
    private static final Map<Object,Page> pages=Collections.synchronizedMap(new WeakHashMap<>());
    private static final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"AMHiFi-host-settings");t.setDaemon(true);return t;});
    private static final Handler main=new Handler(Looper.getMainLooper());
    private AppleSettings(){}
    static void opened(Object fragment){
        if(pages.containsKey(fragment)){Page old=pages.get(fragment);if(old.attached(fragment)){old.resume();return;}pages.remove(fragment);old.close();}
        try{ApplePreferences api=new ApplePreferences(fragment.getClass().getClassLoader());Object root=api.root(fragment);if(root==null){HostRuntime.log("HOST_SETTINGS_NOT_READY","preference screen absent");return;}
            Activity activity=(Activity)fragment.getClass().getMethod("getActivity").invoke(fragment);if(activity==null||activity.isFinishing())return;
            Page page=new Page(activity,api,root);page.fragment=new WeakReference<>(fragment);pages.put(fragment,page);page.resume();HostRuntime.log("HOST_SETTINGS_INSERTED","native preference category; no standalone module settings UI");
        }catch(Throwable e){HostRuntime.log("HOST_SETTINGS_UNSUPPORTED",e.getClass().getSimpleName()+": "+e.getMessage());}
    }
    static void paused(Object fragment){Page p=pages.get(fragment);if(p!=null)p.pause();}
    static void closed(Object fragment){Page p=pages.remove(fragment);if(p!=null)p.close();}
    static Bundle request(Context context,String op,Bundle input){Bundle command=input==null?new Bundle():new Bundle(input);command.putString("op",op);ModuleAccess.call(context,"runtimeHello",RuntimeIdentity.hello());Bundle next=ModuleAccess.call(context,"hostSettings",command);if("stop".equals(op))HostRuntime.applyConfiguration(next);return next;}
    static final class Page {
        final WeakReference<Activity> activity;final ApplePreferences api;final Object root,section,device,volume,quality,logs;final AtomicBoolean loading=new AtomicBoolean();
        WeakReference<Object> fragment=new WeakReference<>(null);Bundle state=Bundle.EMPTY;Dialog visibleDialog;boolean resumed,closed,needsAccess,stopping;final Runnable poll=new Runnable(){public void run(){if(!resumed||closed)return;Object owner=fragment.get();if(owner!=null&&!attached(owner)){closed(owner);opened(owner);return;}refresh();main.postDelayed(this,2000);}};
        Page(Activity a,ApplePreferences api,Object root)throws Exception{
            activity=new WeakReference<>(a);this.api=api;this.root=root;Context c=api.context(root);
            Object previous=api.find.invoke(root,CATEGORY);if(previous!=null)api.remove.invoke(root,previous);
            section=api.category(c,CATEGORY,"USB HiFi",api.insertionOrder(root,c));
            device=api.item(c,CATEGORY+".device","USB 独占播放",0,this::devices);
            volume=api.item(c,CATEGORY+".volume","USB 音量",1,this::volume);
            quality=api.item(c,CATEGORY+".quality","音质与信号路径",2,this::quality);
            logs=api.item(c,CATEGORY+".logs","诊断与日志",3,this::logs);
            api.add.invoke(root,section); // Parent attachment supplies the host PreferenceManager before adding children.
            api.add.invoke(section,device);api.add.invoke(section,volume);api.add.invoke(section,quality);api.add.invoke(section,logs);
            api.summary(device,"读取设备状态…");api.summary(volume,"音量键与播放页内滑块");api.summary(quality,"原采样率整数 PCM · 不强制转 DSD");api.summary(logs,"导出日志 · 版本 0.1.0");
        }
        boolean attached(Object owner){try{return api.root(owner)==root&&api.find.invoke(root,CATEGORY)==section;}catch(Throwable e){return false;}}
        Activity alive(){Activity a=activity.get();return a==null||a.isFinishing()||a.isDestroyed()?null:a;}
        void resume(){if(resumed||closed)return;resumed=true;main.post(poll);}
        void pause(){resumed=false;main.removeCallbacks(poll);}
        void close(){closed=true;pause();if(visibleDialog!=null){visibleDialog.dismiss();visibleDialog=null;}try{api.remove.invoke(root,section);}catch(Exception ignored){}}
        void refresh(){Activity a=alive();if(a==null||!loading.compareAndSet(false,true))return;Context context=a.getApplicationContext();io.execute(()->{try{Bundle next=request(context,"state",null);main.post(()->{loading.set(false);if(closed||alive()==null)return;state=next;needsAccess=false;render();});}catch(Throwable e){main.post(()->{loading.set(false);if(!closed){needsAccess=ModuleAccess.unavailable(e);api.summary(device,needsAccess?"点击连接模块服务（首次使用或系统可见性限制）":"读取模块服务失败，点此重试或查看诊断");if(needsAccess)api.summary(logs,"先连接模块服务，再导出诊断日志");}});}});}
        void render(){boolean fault=state.getBoolean("faultBlocking"),armed=state.getBoolean("armed"),leased=state.getBoolean("leased");ArrayList<Bundle> list=state.getParcelableArrayList("usbDevices");
            try{api.title.invoke(device,"usb".equals(state.getString("mode"))||armed||leased||fault?"关闭 USB 独占":"USB 独占播放");}catch(Exception ignored){}
            String status=stopping?"正在关闭…":fault?state.getString("faultSummary","输出已暂停"):leased?"独占输出已连接":armed?"已授权，等待播放":"usb".equals(state.getString("mode"))?"设备已断开，点此关闭独占":"已关闭，跟随系统输出";api.summary(device,LogPrivacy.clean(status,180));
            Bundle v=state.getBundle("usbVolume");api.summary(volume,v!=null&&v.getBoolean("ready")?v.getInt("level")+" / 100 · 按音量键或点此调整":"连接后可在 Apple Music 内使用音量键");
            Bundle audio=state.getBundle("audio");Bundle process=state.getBundle("processing");boolean processing=process!=null&&process.getBoolean("soundCheck");float gain=audio==null?1:audio.getFloat("gain",1);api.summary(quality,leased?(processing||gain!=1f?"PCM 原采样率 · 当前有数字增益处理":"PCM 原采样率 · 单位增益不等于物理位完美证明"):"Apple 无损解码为 PCM · 不进行格式升频包装");
            api.summary(logs,(state.getLong("logsBytes")/1024)+" KiB · 构建 "+BuildStamp.ID.substring(0,8));
        }
        void task(String op,Bundle extras,java.util.function.Consumer<Bundle> done){Activity a=alive();if(a==null)return;Context c=a.getApplicationContext();io.execute(()->{try{Bundle result=request(c,op,extras);main.post(()->{if(alive()==null||closed)return;if(done!=null)done.accept(result);refresh();});}catch(Throwable e){main.post(()->{if("stop".equals(op))stopping=false;if(ModuleAccess.unavailable(e)){needsAccess=true;connectService();}else message("操作未完成",LogPrivacy.clean(e.getMessage(),800));});}});}
        void message(String title,String text){Activity a=alive();if(a!=null)new AlertDialog.Builder(a).setTitle(title).setMessage(text).setPositiveButton("知道了",null).show();}
        void text(String title,String value){Activity a=alive();if(a==null)return;ScrollView scroll=new ScrollView(a);TextView t=new TextView(a);t.setText(value);t.setTextSize(13);t.setTextIsSelectable(true);t.setPadding(dp(a,20),dp(a,12),dp(a,20),dp(a,12));scroll.addView(t);visibleDialog=new AlertDialog.Builder(a).setTitle(title).setView(scroll).setPositiveButton("关闭",null).show();}
        void devices(){Activity a=alive();if(a==null||stopping)return;if(needsAccess){connectService();return;}
            if("usb".equals(state.getString("mode"))||state.getBoolean("armed")||state.getBoolean("leased")||state.getBoolean("faultBlocking")){
                stopping=true;api.summary(device,"正在关闭…");task("stop",null,b->{stopping=false;state=b;render();Activity alive=alive();if(alive!=null)Toast.makeText(alive,"USB 已关闭，点播放使用系统输出",Toast.LENGTH_SHORT).show();});return;
            }

            task("state",null,b->{state=b;ArrayList<Bundle> list=b.getParcelableArrayList("usbDevices");Activity current=alive();if(current==null)return;if(list==null||list.isEmpty()){message("未找到 USB DAC","连接 USB 音频设备后再试。无需打开单独的模块设置应用。");return;}
                String[] names=new String[list.size()];for(int i=0;i<names.length;i++)names[i]=list.get(i).getString("name","USB DAC");new AlertDialog.Builder(current).setTitle("选择 USB DAC").setItems(names,(dialog,index)->confirmDevice(list.get(index))).setNegativeButton("取消",null).show();});
        }
        void confirmDevice(Bundle device){Activity a=alive();if(a==null)return;LinearLayout view=new LinearLayout(a);view.setOrientation(LinearLayout.VERTICAL);view.setPadding(dp(a,24),0,dp(a,24),0);TextView t=new TextView(a);t.setText("先摘下耳机，并调低已有硬件音量。USB 数字音量从低值开始，连接后可用 Apple Music 内的音量键调节。");t.setTextSize(14);view.addView(t);CheckBox check=new CheckBox(a);check.setText("已确认从低音量开始");check.setMinHeight(dp(a,48));view.addView(check);
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(device.getString("name","USB DAC")).setView(view).setNegativeButton("取消",null).setPositiveButton("授权",null).create();dialog.setOnShowListener(v->{Button button=dialog.getButton(-1);button.setEnabled(false);check.setOnCheckedChangeListener((c,on)->button.setEnabled(on));button.setOnClickListener(v2->{dialog.dismiss();Bundle command=new Bundle();command.putString("device",device.getString("id"));command.putBoolean("safetyConfirmed",true);task("prepareUsb",command,this::launch);});});dialog.show();
        }
        void launch(Bundle reply){Activity a=alive();if(a==null)return;PendingIntent intent=reply.getParcelable("action");if(intent==null){message("操作不可用","系统授权请求未创建。");return;}try{HostUiLaunch.send(a,intent);}catch(Exception e){message("无法打开系统授权",e.getMessage());}}
        void connectService(){Activity a=alive();if(a==null)return;try{api.summary(device,"正在连接模块服务…");ModuleAccess.connect(a);}catch(Exception e){message("无法连接模块",e.getMessage());}}
        void volume(){if(needsAccess){connectService();return;}if(UsbVolumeController.available()){Activity a=alive();if(a!=null)UsbVolumeHud.foreground(a);UsbVolumeController.show();}else message("USB 音量","连接并开始 USB 播放后，可用音量键调节。Sound Check 继续生效；数字音量低于单位增益时不标为位完美。");}
        void quality(){Bundle audio=state.getBundle("audio"),process=state.getBundle("processing"),v=state.getBundle("usbVolume");String format=state.getString("status","");String signal=audio==null?"尚无真实输出记录":"解码 PCM："+audio.getLong("sourceRate")+" Hz / "+audio.getLong("sourceBits")+" bit\nDAC 协商："+audio.getLong("outputRate")+" Hz / "+audio.getLong("outputBits")+" bit（槽宽 "+audio.getLong("outputSlotBytes")+" 字节）";
            text("音质与信号路径",signal+"\n\n输出策略：原采样率整数 PCM\n不强制升频，不降位深，不进行 PCM→DSD 转换。DAC 支持时优先使用 24/32 位整数输出，减少数字音量处理的舍入；位宽填充不会增加源信息。\n\nApple Music 公开无损格式是 ALAC，最高 24-bit/192 kHz；解码得到 PCM。没有已公布的 Apple Music 原生 DSD 音源选项。转换格式不会还原源中不存在的信息。\n\n建议在 Apple Music 的“音频质量”选择高解析度无损；既有有损下载需要由用户重新下载，模块不会擅自清除。\n\nSound Check="+(process!=null&&process.getBoolean("soundCheck"))+"\nUSB 音量="+(v==null?"未连接":v.getInt("level")+"/100")+"\n实际数字增益="+(audio==null?"未观察":audio.getFloat("gain",1f))+"\n\n单位增益且未做其他处理时，模块保留输入 PCM；不等于独立测量了 DAC 模拟端或整条链路的位完美。不要为了追求单位增益突然提高音量。\n\n"+LogPrivacy.clean(format,1800));
        }
        void logs(){Activity a=alive();if(a==null)return;if(needsAccess){connectService();return;}boolean detailed=state.getLong("detailedUntil")>System.currentTimeMillis();String[] options={"导出完整日志 ZIP",detailed?"关闭详细记录":"详细记录 15 分钟","查看近期日志","复制诊断摘要","清除历史日志","版本兼容"};
            visibleDialog=new AlertDialog.Builder(a).setTitle("USB HiFi · 诊断").setItems(options,(d,index)->{switch(index){
                case 0:Activity current=alive();if(current!=null)new AlertDialog.Builder(current).setTitle("导出日志").setMessage("包含设备/应用版本、首个错误和脱敏事件；不保存歌曲 PCM。系统将要求选择保存位置，分享前请检查。").setNegativeButton("取消",null).setPositiveButton("保存",(x,w)->task("export",null,this::launch)).show();break;
                case 1:Bundle q=new Bundle();q.putBoolean("enabled",!detailed);task("detailed",q,b->message("日志记录",detailed?"已恢复普通频率":"已启用，将在 15 分钟后自动恢复"));break;
                case 2:task("logTail",null,b->text("近期日志",b.getString("tail","暂无记录")));break;
                case 3:task("summary",null,b->{Activity alive=alive();if(alive!=null){((ClipboardManager)alive.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("AM HiFi 诊断",b.getString("text","")));Toast.makeText(alive,"已复制诊断摘要",Toast.LENGTH_SHORT).show();}});break;
                case 4:Activity alive=alive();if(alive!=null)new AlertDialog.Builder(alive).setTitle("清除历史日志？").setMessage("不修改播放设置、不解除故障保护，也不删除已导出的文件。").setNegativeButton("取消",null).setPositiveButton("清除",(x,w)->task("clearLogs",null,b->message("已清理","本地滚动历史已清除。"))).show();break;
                case 5:compatibility();break;
            }}).setNegativeButton("关闭",null).show();
        }
        void compatibility(){Activity a=alive();if(a==null)return;CheckBox option=new CheckBox(a);option.setText("尝试未验证版本");option.setChecked(state.getBoolean("compatibleOptIn"));option.setPadding(dp(a,20),dp(a,8),dp(a,20),dp(a,8));new AlertDialog.Builder(a).setTitle("兼容性 · "+state.getString("appleVersion","")).setView(option).setMessage("不限制签名或商店。未知版本仍检查实际音频接口；允许尝试不代表已验证兼容。版本固定为 0.1.0。").setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{Bundle q=new Bundle();q.putBoolean("allowUnknown",option.isChecked());task("compatibility",q,null);}).show();}
    }
    private static int dp(Context c,int value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
}
