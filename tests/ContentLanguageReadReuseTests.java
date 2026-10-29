package cn.cxits.amenhancer;

import java.lang.reflect.Field;
import fixture.*;
import org.json.*;
import cn.cxits.amenhancer.ContentLanguageCache.*;

/** Request counts exercise the production read boundary, with synthetic bodies only. */
public final class ContentLanguageReadReuseTests {
    private static int checks;
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static void set(Class<?> owner,String name,Object value)throws Exception {
        Field f=owner.getDeclaredField(name);f.setAccessible(true);f.set(null,value);
    }
    private static JSONObject resource(String id,String title){
        return new JSONObject().put("type","songs").put("id",id).put("attributes",
            new JSONObject().put("name",title).put("artistName","Artist").put("albumName","Album"));
    }
    private static JSONObject response(String id,String title){return new JSONObject().put("data",new JSONArray().put(resource(id,title)));}
    private static void raw(String path,JSONObject body){ContentLanguageInventoryFixtureTests.raw(path,body);}
    public static void main(String[] args)throws Exception {
        Class<?> owner=ContentLanguageHostSource.class;Field profiles=owner.getDeclaredField("PROFILES");profiles.setAccessible(true);
        set(owner,"profile",((Object[])profiles.get(null))[0]);set(owner,"api",new s8.F());set(owner,"accountHooksReady",true);
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US");
        ContentLanguageInventoryFixtureTests.capability("cn","zh-Hans-CN","zh-Hans-CN");
        Server.typed.put("songs/900:en-US",new Response(new Response.Entity("songs","900","Original Title","Artist","Album")));
        String original="/v1/catalog/us/songs/900?l=en-US",target="/v1/catalog/cn/songs/900?l=zh-Hans-CN";
        raw(original,response("900","Original Title"));raw(target,response("900","Target Title"));
        Item item=new Item("catalog:songs:900","900","us",false,false,"Original Title","Artist","Album");
        ContentLanguageHostSource source=new ContentLanguageHostSource(ContentLanguageReadReuseTests.class.getClassLoader(),"synthetic-reuse-salt");
        int before=Server.requests;
        Result result=source.fetch(item,"zh-Hans",false);
        check(result.hasDisplay()&&result.title.equals("Target Title"),"same-ID target retains the full original baseline");
        check(Server.requests-before==4,"one verified foreign target body serves names and supplements: expected 4 reads, actual "+(Server.requests-before));
        before=Server.requests;
        check(source.fetch(item,"zh-Hans",false).hasDisplay(),"warm resource remains usable");
        check(Server.requests==before,"existing parsed name/field caches need no raw read");
        raw(target,response("900","Fresh Target Title"));before=Server.requests;
        result=source.fetch(item,"zh-Hans",true);
        check(result.title.equals("Fresh Target Title"),"force obtains a fresh body after the previous fetch scope ends");
        check(Server.requests-before==2,"forced source and target each read once within their new scope");
        raw(target,response("901","Wrong resource"));before=Server.requests;
        check(source.fetch(item,"zh-Hans",true).outcome==Outcome.UNMATCHED,"body reuse never bypasses target identity");
        check(Server.requests>before,"failed response is not taken from the prior fetch");
        raw(target,response("900","Recovered Target"));
        check(source.fetch(item,"zh-Hans",true).title.equals("Recovered Target"),"failed fetch scope does not poison a later retry");
        Item edited=new Item("catalog:songs:900","900","us",false,false,"Personal Label","Artist","Album");
        check(source.fetch(edited,"zh-Hans",true).outcome==Outcome.CUSTOM_PRESERVED,"reuse keeps whole-original-group protection");
        // The fixture document registry can give a valid synthetic resource a
        // large serialized body, so the production byte budget is exercised.
        String large=new String(new char[600000]).replace('\0','x');
        JSONObject.documents.put(large,response("900","Large Target"));Server.raw.put(ContentLanguageSourcePolicy.rawReadUrl(target),large);
        before=Server.requests;result=source.fetch(item,"zh-Hans",true);
        check(result.title.equals("Large Target"),"oversize-for-reuse bodies still follow the normal bounded reader");
        check(Server.requests-before==3,"body above the transient reuse budget is read normally, never retained");
        System.out.println("Content raw read reuse: "+checks+" production assertions; synthetic requests only; no timing or device acceptance");
    }
}
