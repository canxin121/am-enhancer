package cn.cxits.amenhancer;
import java.util.*;
public final class ContentLanguageSelectionTests {
    static int checks;
    static void equal(String expected,String actual){checks++;if(!expected.equals(actual))throw new AssertionError(expected+" != "+actual);}
    static void reject(String value){checks++;try{ContentLanguageSelection.scope("songs",value);throw new AssertionError("Unsafe selection accepted");}catch(IllegalArgumentException expected){}}
    public static void main(String[] args){
        equal("selected:songs:456",ContentLanguageSelection.scope("albums","https://music.apple.com/jp/album/a-name/123?i=456"));
        equal("selected:albums:123",ContentLanguageSelection.scope("songs","https://music.apple.com/us/album/a-name/123"));
        equal("selected:playlists:pl.example",ContentLanguageSelection.scope("songs","https://music.apple.com/cn/playlist/example/pl.example"));
        equal("selected:artists:123",ContentLanguageSelection.scope("artists","123"));
        equal("selected:library-songs:i.abc",ContentLanguageSelection.scope("library-songs","i.abc"));
        reject("https://music.apple.com.attacker.invalid/us/song/123");reject("https://someone@music.apple.com/us/song/123");
        reject("https://music.apple.com/us/album/a/123?i=456&i=789");reject("https://music.apple.com/us/song/a/%31%32%33");
        reject("https://music.apple.com/us/song/a/123#identity");reject("https://music.apple.com/account/login");reject("../../account");reject("0");
        System.out.println("Content-language explicit selection: "+checks+" identity/input-boundary assertions passed");
    }
}
