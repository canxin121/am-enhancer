package cn.cxits.amenhancer;
public final class ContentLanguagePolicyTests {
    private static int checks;
    private static void ok(boolean test,String message){checks++;if(!test)throw new AssertionError(message);}
    public static void main(String[] args){
        ok(ContentLanguagePolicy.normalize("auto").isEmpty(),"auto is not a forced locale");
        ok(ContentLanguagePolicy.normalize("ZH-hans").equals("zh-Hans"),"canonical selection");
        ok(ContentLanguagePolicy.normalize("en-us").equals("en-US"),"case-insensitive tags");
        for(String bad:new String[]{"xx-XX","../../secret","en-US?storefront=jp","not a locale","ru-RU\r\n"}){
            try{ContentLanguagePolicy.normalize(bad);throw new AssertionError("bad locale accepted: "+bad);}
            catch(IllegalArgumentException good){checks++;}
        }
        ok(ContentLanguagePolicy.choices().length>=15,"multiple user-selected language options");
        System.out.println("Content-language settings: "+checks+" assertions passed");
    }
}
