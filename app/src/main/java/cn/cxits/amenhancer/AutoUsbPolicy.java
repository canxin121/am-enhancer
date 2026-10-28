package cn.cxits.amenhancer;
import java.util.*;
/** Desired automatic mode is independent of the presence/ownership of any particular DAC. */
final class AutoUsbPolicy {
 static final class Device {final String id,family;final boolean permitted;Device(String id,String family,boolean permission){this.id=id;this.family=family;this.permitted=permission;}}
 static Device choose(List<Device> devices,String active,String preferred){
  for(Device d:devices)if(d.id.equals(active))return d;
  ArrayList<Device> copy=new ArrayList<>(devices);copy.sort((a,b)->{boolean ap=a.family.equals(preferred),bp=b.family.equals(preferred);if(ap!=bp)return ap?-1:1;if(a.permitted!=b.permitted)return a.permitted?-1:1;int family=a.family.compareTo(b.family);return family==0?a.id.compareTo(b.id):family;});
  return copy.isEmpty()?null:copy.get(0);
 }
 static boolean requestsConnection(boolean enabled,boolean armed,boolean fault,boolean permissionPending){return enabled&&!armed&&!fault&&!permissionPending;}
 private AutoUsbPolicy(){}
}
