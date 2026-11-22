package cn.cxits.amenhancer;
import android.app.*;
import android.content.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Readable, bounded log viewer in Apple Music. Search and filters are local; export uses existing SAF handoff. */
final class LogPanel {
 private final Activity activity;private final UiStyle style;private final TextView count;private final EditText search;private final ListView list;private final Rows adapter;
 private final ArrayList<LogEntry> visible=new ArrayList<>();private List<LogEntry> entries=Collections.emptyList();private final ArrayList<TextView> filters=new ArrayList<>();
 private String filter="全部",query="",lastTail="";private boolean disposed,loading,firstRead=true;private long detailedUntil;private Dialog dialog,detailsDialog;private final Runnable poll=this::refresh;
 private LogPanel(Activity a){activity=a;style=new UiStyle(a);count=style.text("正在读取…",12,false);search=new EditText(a);list=new ListView(a);adapter=new Rows();}
 static Dialog show(Activity a){LogPanel panel=new LogPanel(a);return panel.open();}
 private Dialog open(){
  LinearLayout body=style.column();body.setFocusableInTouchMode(true);body.requestFocus();LinearLayout segmented=new LinearLayout(activity);segmented.setPadding(style.dp(3),style.dp(3),style.dp(3),style.dp(3));segmented.setBackground(style.shape(style.card,12));
  for(String label:new String[]{"全部","异常","播放"}){TextView button=style.text(label,14,true);button.setGravity(Gravity.CENTER);button.setMinHeight(style.dp(38));button.setContentDescription(label+"日志");button.setOnClickListener(v->{filter=label;applyFilter(false);});segmented.addView(button,new LinearLayout.LayoutParams(0,-2,1));filters.add(button);}body.addView(segmented);
  search.setTag("amhifi.log.search");search.setSingleLine(true);search.setTextSize(15);search.setTextColor(style.text);search.setHintTextColor(style.secondary);search.setHint("搜索日志");search.setPadding(style.dp(14),0,style.dp(14),0);search.setBackground(style.shape(style.card,12));search.setMinHeight(style.dp(44));search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
  LinearLayout.LayoutParams searchLp=new LinearLayout.LayoutParams(-1,style.dp(44));searchLp.topMargin=style.dp(12);body.addView(search,searchLp);search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString().trim();applyFilter(false);}public void afterTextChanged(Editable e){}});
  LinearLayout sub=new LinearLayout(activity);sub.setGravity(Gravity.CENTER_VERTICAL);count.setTextColor(style.secondary);sub.addView(count,new LinearLayout.LayoutParams(0,style.dp(42),1));TextView more=style.action("更多",()->more(sub));more.setTextColor(style.secondary);sub.addView(more);body.addView(sub);
  FrameLayout area=new FrameLayout(activity);list.setTag("amhifi.log.list");list.setDivider(style.shape(style.line,0));list.setDividerHeight(style.dp(1));list.setSelector(style.shape((style.accent&0xffffff)|0x10000000,10));list.setClipToPadding(false);list.setAdapter(adapter);list.setOnItemClickListener((parent,view,position,id)->details(visible.get(position)));
  TextView empty=style.text("暂无日志",15,false);empty.setTextColor(style.secondary);empty.setGravity(Gravity.CENTER);empty.setTag("amhifi.log.empty");area.addView(list,new FrameLayout.LayoutParams(-1,-1));area.addView(empty,new FrameLayout.LayoutParams(-1,-1));list.setEmptyView(empty);body.addView(area,new LinearLayout.LayoutParams(-1,0,1));
  dialog=HostPanel.show(activity,"日志",body,"导出",this::export,true,()->{disposed=true;UiCalls.main.removeCallbacks(poll);if(detailsDialog!=null){detailsDialog.dismiss();detailsDialog=null;}});applyFilter(false);UiCalls.main.post(poll);
  UiCalls.run(activity,"state",null,b->{detailedUntil=b.getLong("detailedUntil");},e->{});return dialog;
 }
 private void applyFilter(boolean preserve){int first=list.getFirstVisiblePosition(),offset=list.getChildCount()>0?list.getChildAt(0).getTop():0;String anchor=first<visible.size()?visible.get(first).key:null;visible.clear();String match=filter.equals("异常")?"错误":filter;for(LogEntry entry:entries)if(entry.matches(match,query))visible.add(entry);adapter.notifyDataSetChanged();
  for(TextView button:filters){boolean chosen=button.getText().toString().equals(filter);button.setTextColor(chosen?style.text:style.secondary);button.setBackground(chosen?style.shape(style.background,9):null);button.setSelected(chosen);}
  count.setText(visible.size()+" 条 · 最新在上");TextView empty=dialog==null?null:dialog.getWindow().getDecorView().findViewWithTag("amhifi.log.empty");if(empty!=null)empty.setText(query.isEmpty()&&filter.equals("全部")?"暂无日志":"没有匹配记录");
  if(preserve&&first>0&&anchor!=null){for(int i=0;i<visible.size();i++)if(visible.get(i).key.equals(anchor)){list.setSelectionFromTop(i,offset);break;}}
 }
 private void refresh(){if(disposed||loading||!UiStyle.alive(activity))return;if(dialog==null||!dialog.isShowing()||dialog.getWindow()==null)return;
  // The first visible log panel must load once even if Android has not yet delivered
  // window focus; subsequent 1.8s polling is restricted to the foreground dialog.
  if(!firstRead&&!dialog.getWindow().getDecorView().hasWindowFocus()){UiCalls.main.postDelayed(poll,1800);return;}
  firstRead=false;loading=true;UiCalls.run(activity,"logTail",null,b->{loading=false;if(disposed)return;String tail=b.getString("tail","");if(!tail.equals(lastTail)){lastTail=tail;entries=LogEntry.parse(tail);applyFilter(true);}UiCalls.main.postDelayed(poll,1800);},e->{loading=false;if(disposed)return;count.setText("读取失败，稍后重试");UiCalls.main.postDelayed(poll,4000);});}
 private void export(){if(disposed)return;new AlertDialog.Builder(activity).setTitle("导出日志").setMessage("包含设备和播放诊断，不含歌曲音频。").setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->UiCalls.run(activity,"export",null,b->{try{PendingIntent p=b.getParcelable("action");if(p==null)throw new IllegalStateException("未创建保存请求");HostUiLaunch.send(activity,p);}catch(Throwable error){message("无法导出",error.getMessage());}},e->message("无法导出",e.getMessage()))).show();}
 private void more(View anchor){PopupMenu menu=new PopupMenu(activity,anchor);menu.getMenu().add(0,1,0,"立即刷新");menu.getMenu().add(0,2,1,"详细记录 15 分钟").setCheckable(true).setChecked(detailedUntil>System.currentTimeMillis());menu.getMenu().add(0,3,2,"复制诊断摘要");menu.getMenu().add(0,4,3,"清除日志");menu.getMenu().add(0,5,4,"兼容性");menu.getMenu().add(0,6,5,"构建 "+BuildStamp.ID.substring(0,8)).setEnabled(false);menu.setOnMenuItemClickListener(item->{switch(item.getItemId()){
  case 1:UiCalls.main.removeCallbacks(poll);refresh();return true;
  case 2:Bundle b=new Bundle();boolean enable=detailedUntil<=System.currentTimeMillis();b.putBoolean("enabled",enable);UiCalls.run(activity,"detailed",b,value->{detailedUntil=enable?System.currentTimeMillis()+15*60000:0;Toast.makeText(activity,enable?"已启用详细记录":"已恢复普通记录",Toast.LENGTH_SHORT).show();},e->message("操作失败",e.getMessage()));return true;
  case 3:UiCalls.run(activity,"summary",null,value->{copy(value.getString("text",""));},e->message("复制失败",e.getMessage()));return true;
  case 4:new AlertDialog.Builder(activity).setTitle("清除日志？").setMessage("不影响播放设置和已导出的文件。").setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->UiCalls.run(activity,"clearLogs",null,value->{lastTail="";entries=Collections.emptyList();applyFilter(false);UiCalls.main.removeCallbacks(poll);refresh();},e->message("清理失败",e.getMessage()))).show();return true;
  case 5:UiCalls.run(activity,"state",null,settings->{
   String version=settings.getString("appleVersion", "未知");
   String policy;
   switch(settings.getString("compatibilityPolicy","")){
    case Compatibility.PROFILE: policy="已匹配版本适配，功能由实际接口检查决定";break;
    case Compatibility.PROBE: policy="在维护范围内，此构建的部分功能仍待适配验证";break;
    case Compatibility.OUTSIDE_RANGE: policy="此 Apple Music 版本已退出维护范围";break;
    default: policy="未读取到 Apple Music 版本";
   }
   String actual=settings.getBoolean("sinkObserved")?"曾观测到透明路由成功安装（不代表 DAC 已验证）":settings.getBoolean("hookObserved")?"模块已注入，尚未确认音频路由":"尚未观测到模块注入";
   String message="Apple Music "+version+"（构建 "+settings.getLong("appleCode")+"）\n"+policy+"\n\n"+actual+"\n\n"+
       "维护范围为 Apple Music "+Compatibility.LAST_SIX+" 和 7.0.0 起的版本。USB 独占在音频接口与保护字段匹配后接管。";
   new AlertDialog.Builder(activity).setTitle("版本兼容性").setMessage(message).setNegativeButton("关闭",null)
       .setPositiveButton("复制诊断摘要",(d,w)->UiCalls.run(activity,"summary",null,value->copy(value.getString("text","")),e->message("复制失败",e.getMessage()))).show();
  },e->message("读取失败",e.getMessage()));return true;
 }return false;});menu.show();}
 private void details(LogEntry entry){TextView text=style.text(entry.time+"\n"+entry.level+" · "+entry.event+"\n\n"+entry.detail,14,false);text.setTextIsSelectable(true);text.setPadding(style.dp(22),style.dp(16),style.dp(22),style.dp(16));ScrollView scroll=new ScrollView(activity);scroll.addView(text);detailsDialog=new AlertDialog.Builder(activity).setTitle(entry.title()).setView(scroll).setNegativeButton("关闭",null).setPositiveButton("复制",(d,w)->copy(entry.time+"\n"+entry.level+" "+entry.event+"\n"+entry.detail)).show();}
 private void copy(String text){((android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("AM Enhancer 日志",text));Toast.makeText(activity,"已复制",Toast.LENGTH_SHORT).show();}
 private void message(String title,String text){if(UiStyle.alive(activity))new AlertDialog.Builder(activity).setTitle(title).setMessage(UiStyle.clean(text,300)).setPositiveButton("知道了",null).show();}
 private final class Rows extends BaseAdapter {
  public int getCount(){return visible.size();}public Object getItem(int i){return visible.get(i);}public long getItemId(int i){return visible.get(i).key.hashCode();}
  public View getView(int position,View old,android.view.ViewGroup parent){LogEntry item=visible.get(position);LinearLayout row=style.column();row.setPadding(style.dp(2),style.dp(14),style.dp(2),style.dp(14));LinearLayout top=new LinearLayout(activity);top.setGravity(Gravity.CENTER_VERTICAL);
   TextView level=style.text(item.level,10,true);level.setGravity(Gravity.CENTER);int color=item.level.equals("E")?0xffe34949:item.level.equals("W")?0xffb87b15:style.secondary;level.setTextColor(color);level.setBackground(style.shape((color&0xffffff)|0x18000000,5));LinearLayout.LayoutParams label=new LinearLayout.LayoutParams(style.dp(22),style.dp(22));label.rightMargin=style.dp(8);top.addView(level,label);
   TextView title=style.text(item.title(),14,true);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));TextView time=style.text(item.clock(),11,false);time.setTextColor(style.secondary);time.setPadding(style.dp(8),0,0,0);top.addView(time);row.addView(top);
   TextView detail=style.text(item.detail.replace('\n',' '),12,false);detail.setTextColor(style.secondary);detail.setMaxLines(2);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);detail.setLineSpacing(style.dp(2),1);LinearLayout.LayoutParams lower=new LinearLayout.LayoutParams(-1,-2);lower.topMargin=style.dp(7);row.addView(detail,lower);row.setContentDescription(item.title()+"，"+item.clock()+"，点按查看详情");return row;
  }
 }
}
