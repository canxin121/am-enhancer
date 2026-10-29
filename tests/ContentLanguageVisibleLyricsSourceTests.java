package cn.cxits.amenhancer;

import fixture.Response;
import fixture.Server;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import static cn.cxits.amenhancer.ContentLanguageCache.*;

/** Production baseline verification with synthetic official names, no lyric documents. */
public final class ContentLanguageVisibleLyricsSourceTests {
    private static int checks;
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static void equal(Object expected,Object actual,String reason){check(Objects.equals(expected,actual),reason+" expected="+expected+" actual="+actual);}
    private static ContentLanguageHostSource fresh(int profile)throws Exception {
        ContentLanguageNativeCollectionsTests.reset();
        ContentLanguageInventoryFixtureTests.capability("us","en-US","en-US","fr-FR","de-DE");
        return ContentLanguageNativeCollectionsTests.source(profile);
    }
    private static void name(String language,String id,String title,String artist,String album){
        Server.typed.put("songs/123:"+language,new Response(new Response.Entity("songs",id,title,artist,album)));
    }
    private static Item item(String title,String artist,String album){return new Item("catalog:songs:123","123","us",false,false,title,artist,album);}
    private static void cancelled(ContentLanguageHostSource source,Item item,java.util.function.BooleanSupplier allowed,String reason)throws Exception {
        try {source.verifyVisibleLyricsSource(item,allowed);throw new AssertionError(reason);}
        catch(CancellationException expected){checks++;}
    }
    private static void verify(int profile)throws Exception {
        Item observed=item("Source title","Source artist","Source album");
        ContentLanguageHostSource source=fresh(profile);name("en-US","123","Source title","Source artist","Source album");
        equal(Outcome.VERIFIED,source.verifyVisibleLyricsSource(observed,()->true),"whole default official group proves an observed lyric source");
        equal(1,Server.typedRequests,"matched source does not fetch a target name language or related resources");
        equal(1,Server.requests,"baseline source performs only its capability raw read");
        int typed=Server.typedRequests,raw=Server.requests;
        equal(Outcome.VERIFIED,source.verifyVisibleLyricsSource(observed,()->true),"same account/policy uses verified official source memo");
        equal(typed,Server.typedRequests,"warm source memo needs zero typed HTTP");equal(raw,Server.requests,"warm capability memo needs zero raw HTTP");

        source=fresh(profile);name("en-US","123","English","Artist","Album");name("fr-FR","123","Source title","Source artist","Source album");
        equal(Outcome.VERIFIED,source.verifyVisibleLyricsSource(observed,()->true),"existing supported-language source remains valid without requesting a display change");
        equal(2,Server.typedRequests,"comparison stops once one complete official source language matches");
        source=fresh(profile);name("en-US","123","English","Artist","Album");name("fr-FR","123","French","Artiste","Disque");name("de-DE","123","German","Kunstler","Platte");
        equal(Outcome.CUSTOM_PRESERVED,source.verifyVisibleLyricsSource(item("English","Artiste","Album"),()->true),"fields from different official locales cannot be assembled into a lyric source proof");
        equal(3,Server.typedRequests,"custom classification requires every advertised complete group");

        source=fresh(profile);Server.typed.put("songs/123:en-US",new Response());Server.typed.put("songs/123:fr-FR",new Response());Server.typed.put("songs/123:de-DE",new Response());
        equal(Outcome.BASELINE_UNVERIFIED,source.verifyVisibleLyricsSource(observed,()->true),"absent official baselines stay unverified instead of claiming a custom tag");
        source=fresh(profile);name("en-US","999","Source title","Source artist","Source album");
        equal(Outcome.UNMATCHED,source.verifyVisibleLyricsSource(observed,()->true),"same text from a different edition cannot authorize lyrics");
        source=fresh(profile);Server.typed.put("songs/123:en-US",new A8.b(401,"synthetic-sensitive-error-body"));
        equal(Outcome.AUTH_REQUIRED,source.verifyVisibleLyricsSource(observed,()->true),"authorization failure remains explicit");
        equal(0,A8.b.messageReads,"authorization failure never inspects raw error text");
        source=fresh(profile);Server.typed.put("songs/123:en-US",new java.io.IOException("synthetic transport failure"));
        equal(Outcome.BASELINE_UNVERIFIED,source.verifyVisibleLyricsSource(observed,()->true),"transport failure remains a recoverable unverified source");

        source=fresh(profile);cancelled(source,observed,()->false,"withdrawn owner cannot start source reads");
        equal(0,Server.requests+Server.typedRequests,"withdrawal before entry makes zero official reads");
        source=fresh(profile);name("en-US","123","English","Artist","Album");name("fr-FR","123","French","Artiste","Disque");name("de-DE","123","Source title","Source artist","Source album");
        AtomicBoolean owner=new AtomicBoolean(true);Server.onTyped=key->{if(key.equals("songs/123:fr-FR"))owner.set(false);};
        cancelled(source,observed,owner::get,"owner withdrawal during a supported-language probe rejects its late result");
        equal(2,Server.typedRequests,"owner withdrawal prevents the next official baseline request");Server.onTyped=null;

        source=fresh(profile);name("en-US","123","Source title","Source artist","Source album");
        Server.onTyped=key->ContentLanguageRuntime.generation++;
        cancelled(source,observed,()->true,"changed source generation cannot publish late baseline proof");Server.onTyped=null;
        source=fresh(profile);
        equal(Outcome.UNMATCHED,source.verifyVisibleLyricsSource(new Item("catalog:songs:123","123","tr",false,false,"Source title","Source artist","Source album"),()->true),"source storefront conflict remains unmatched");
        equal(0,Server.requests+Server.typedRequests,"storefront conflict performs no official catalog reads");
        equal(Outcome.CUSTOM_PRESERVED,source.verifyVisibleLyricsSource(new Item("catalog:songs:123","123","us",false,true,"Source title","Source artist","Source album"),()->true),"imported or protected source keeps original lyrics");
        equal(0,Server.requests+Server.typedRequests,"protected source performs no HTTP");
        equal("us",com.apple.android.music.storeapi.model.Account.sf,"lyric verification never changes account storefront");
    }
    public static void main(String[] args)throws Exception {
        verify(0);verify(1);
        System.out.println("Visible lyric source proof: "+checks+" assertions; synthetic responses for both audited profiles; no device acceptance");
    }
}
