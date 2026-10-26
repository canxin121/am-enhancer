package org.research.amhifi.tests;
import android.app.*;import android.os.*;import android.net.Uri;
public final class FaultUiFixture extends Instrumentation {
 Bundle args;public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
 public void onStart(){Bundle out=new Bundle();try{
  Uri u=Uri.parse("content://org.research.amhifi.config/control");
  if(args!=null&&"clear".equals(args.getString("action")))getTargetContext().getContentResolver().call(u,"stop",null,null);
  else{Bundle b=new Bundle();b.putString("stage","TEST_usb_permission_lease");b.putString("summary","USB 输出已暂停：测试用设备授权失败。请重新连接 DAC。");b.putString("detail","TEST FIXTURE ONLY: first failure remains visible; no audio was played.");getTargetContext().getContentResolver().call(u,"fault",null,b);}
  out.putString("stream","FAULT_UI_FIXTURE_OK\n");finish(Activity.RESULT_OK,out);
 }catch(Throwable t){out.putString("stream",t.toString());finish(1,out);}}
}
