package cn.cxits.amenhancer;

import java.util.*;

/** Offline policy fixtures. These do not execute Apple native code or LSPosed. */
public final class ContentLanguageSourcePolicyTests {
    private static int checks;
    private static void check(boolean value,String name) { checks++; if(!value)throw new AssertionError(name); }
    public static void main(String[] args) {
        check("ja".equals(ContentLanguageSourcePolicy.negotiate("ja-JP",Arrays.asList("ja","en-US"))),"Japan supported bare language");
        check("en-US".equals(ContentLanguageSourcePolicy.negotiate("en-US",Arrays.asList("ja","en-US"))),"exact before reduction");
        check("".equals(ContentLanguageSourcePolicy.negotiate("en-GB",Arrays.asList("en-US"))),"do not invent a supported region");
        check("".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh-Hant"))),"do not conflate Chinese scripts");
        check("".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh"))),"do not discard explicit script");
        check("zh-Hans-CN".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh-Hans-CN","en-US"))),"unique supported script region");
        check("".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans",Arrays.asList("zh-Hans-CN","zh-Hans-SG"))),"ambiguous script regions refused");
        check("zh-Hans".equals(ContentLanguageSourcePolicy.negotiate("zh-Hans-CN",Arrays.asList("zh-Hans"))),"script preserving reduction");
        check("".equals(ContentLanguageSourcePolicy.negotiate("ja-JP",Collections.emptyList())),"no fabricated capability");
        check("".equals(ContentLanguageSourcePolicy.negotiate("ja-JP",null)),"absent capability fails closed");
        check("".equals(ContentLanguageSourcePolicy.tag("ja_JP")),"invalid underscore rejected");
        check("".equals(ContentLanguageSourcePolicy.tag("ja-JP\n")),"control chars rejected");
        check("".equals(ContentLanguageSourcePolicy.tag("https://example.com")),"URL is not a language");
        check("ja-JP".equals(ContentLanguageSourcePolicy.tag("JA-jp")),"canonical casing");
        check(ContentLanguageSourcePolicy.baselineMatches("Original","Artist","Album","Original","Artist","Album"),"exact official baseline");
        check(!ContentLanguageSourcePolicy.baselineMatches("My edit","Artist","Album","Original","Artist","Album"),"custom title preserved");
        check(!ContentLanguageSourcePolicy.baselineMatches("Original","Personal artist","Album","Original","Artist","Album"),"custom artist preserved");
        check(!ContentLanguageSourcePolicy.baselineMatches("Original","Artist","Personal album","Original","Artist","Album"),"custom album preserved");
        check(!ContentLanguageSourcePolicy.baselineMatches("","Artist","Album","Original","Artist","Album"),"missing baseline not proof");
        check(ContentLanguageSourcePolicy.baselineMatches("Original","","","Original","Artist","Album"),"empty optional original fields safe");
        check(ContentLanguageSourcePolicy.catalogId("1234567890"),"numeric official catalog identity");
        check(!ContentLanguageSourcePolicy.catalogId("i.123456"),"library id is not catalog id");
        check(!ContentLanguageSourcePolicy.catalogId("0"),"zero id refused");
        check(!ContentLanguageSourcePolicy.catalogId("123/lyrics"),"path injection refused");
        check(!ContentLanguageSourcePolicy.catalogId("-10"),"local persistent id is not catalog id");
        check(ContentLanguageSourcePolicy.explicitSubscription(3,123,"123"),"explicit native subscription identity");
        check(!ContentLanguageSourcePolicy.explicitSubscription(0,123,"123"),"unknown native source stays original despite subscription id");
        check(!ContentLanguageSourcePolicy.explicitSubscription(2,123,"123"),"matched imported song stays original despite catalog association");
        check(!ContentLanguageSourcePolicy.explicitSubscription(1,123,"123"),"purchased source stays original");
        check(!ContentLanguageSourcePolicy.explicitSubscription(3,123,"124"),"native and model identity mismatch");
        check(!ContentLanguageSourcePolicy.explicitSubscription(3,0,"0"),"subscription zero identity rejected");
        ContentLanguageSourcePolicy.Cursor first=new ContentLanguageSourcePolicy.Cursor("");
        check(first.fresh && first.offset==0,"first page");
        ContentLanguageSourcePolicy.Cursor page2=new ContentLanguageSourcePolicy.Cursor(ContentLanguageSourcePolicy.Cursor.next(100,7,8));
        check(page2.offset==100 && page2.matches(7,8),"persistent second-page cursor");
        check(!page2.matches(8,8),"cloud changes break snapshot");
        check(!page2.matches(7,9),"download changes break snapshot");
        ContentLanguageSourcePolicy.Cursor recovered=new ContentLanguageSourcePolicy.Cursor("200:7:8");
        check(!recovered.fresh && recovered.offset==200 && recovered.matches(7,8),"restart checkpoint");
        boolean invalid=false;try{new ContentLanguageSourcePolicy.Cursor("-1:7:8");}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"negative offset rejected");
        invalid=false;try{new ContentLanguageSourcePolicy.Cursor("100:7:8:extra");}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"ambiguous checkpoint rejected");
        System.out.println("ContentLanguageSourcePolicyTests: "+checks+" offline checks passed; no host validation");
    }
}
