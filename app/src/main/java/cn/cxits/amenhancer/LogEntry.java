package cn.cxits.amenhancer;
import org.json.*;import java.util.*;
final class LogEntry {
 final String time,level,event,detail,key;final long seq;
 LogEntry(JSONObject value){time=value.optString("time_utc","");level=value.optString("level","I");event=value.optString("event","EVENT");detail=UiStyle.clean(value.optString("detail",""),12000);seq=value.optLong("seq");key=value.optString("session","")+":"+seq+":"+time;}
 String clock(){return time.length()>=19?time.substring(11,19):time;}
 String title(){switch(event){case "USB_OPEN":return "USB 已连接";case "USB_EXIT_RESTORED":return "已恢复系统输出";case "USB_CLOSE_COMPLETE":return "USB 已释放";case "LIVE_ROUTE_APPLIED":return "输出已切换";case "SINK_PAUSE":return "播放暂停";case "SINK_PLAY":return "开始播放";case "FIRST_OUTPUT_FAILURE":return "输出异常";case "HOST_ACCESS_GRANTED":return "模块已连接";case "RUNTIME_BOUND":return "模块已加载";case "PLATFORM_PLAYER_REGISTERED":return "系统播放登记";default:return event.replace('_',' ');}}
 boolean matches(String filter,String query){if("错误".equals(filter)&&!(level.equals("E")||level.equals("W")))return false;if("播放".equals(filter)&&!(event.contains("SINK")||event.contains("PLAY")||event.contains("ROUTE")||event.contains("PCM")||event.contains("FOCUS")))return false;return query.isEmpty()||(event+" "+detail+" "+time+" "+title()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));}
 static List<LogEntry> parse(String tail){ArrayList<LogEntry> result=new ArrayList<>();if(tail==null)return result;String[] lines=tail.split("\n");for(int i=Math.max(0,lines.length-300);i<lines.length;i++){try{JSONObject row=new JSONObject(lines[i]);if(row.has("event"))result.add(new LogEntry(row));}catch(JSONException ignored){}}Collections.reverse(result);return result;}
}
