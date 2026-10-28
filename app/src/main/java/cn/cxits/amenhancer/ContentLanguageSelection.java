package cn.cxits.amenhancer;

import java.net.URI;
import java.net.URLDecoder;
import java.util.*;

/** Parses only resource identity from explicit user input; a link region never changes account state. */
final class ContentLanguageSelection {
    private ContentLanguageSelection(){}
    static String scope(String selectedType,String input){
        String value=input==null?"":input.trim();
        if(value.startsWith("https://")){
            URI uri;
            try{uri=new URI(value);}catch(Exception invalid){throw new IllegalArgumentException("无效的 Apple Music 链接");}
            if(!"music.apple.com".equals(uri.getHost())||uri.getPort()!=-1||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null)
                throw new IllegalArgumentException("仅接受 music.apple.com 的资源链接");
            String[] parts=uri.getRawPath().split("/");
            int at=-1;String type="";
            for(int i=1;i<parts.length;i++)if(Arrays.asList("song","album","artist","playlist").contains(parts[i])){if(at!=-1)throw new IllegalArgumentException("资源链接不明确");at=i;type=parts[i]+"s";}
            if(at<1||parts.length-at<2||parts.length-at>3)throw new IllegalArgumentException("链接中没有歌曲、专辑、艺人或歌单身份");
            String id=parts[parts.length-1];
            Map<String,String> query=new LinkedHashMap<>();
            if(uri.getRawQuery()!=null)for(String part:uri.getRawQuery().split("&",-1)){
                int eq=part.indexOf('=');if(eq<1)throw new IllegalArgumentException("链接参数无效");
                String key=decode(part.substring(0,eq)),val=decode(part.substring(eq+1));
                if(query.put(key,val)!=null)throw new IllegalArgumentException("重复链接参数");
            }
            if("albums".equals(type)&&query.containsKey("i")){type="songs";id=query.get("i");}
            value="selected:"+type+":"+id;
        }else value="selected:"+selectedType+":"+value;
        if(!ContentLanguageSourcePolicy.validScope(value))throw new IllegalArgumentException("请填写所选资源的准确 ID 或官方链接");
        return value;
    }
    private static String decode(String value){try{return URLDecoder.decode(value,"UTF-8");}catch(Exception invalid){throw new IllegalArgumentException("链接编码无效");}}
}
