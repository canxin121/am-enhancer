package cn.cxits.amenhancer;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Host releases whose Compose, lyric binding and catalog entry points were audited. */
enum AppleMusic7Release {
    V700("7.0.0", 1614, "f1", "m1", "l1", "l0", "o0", "a0", "H", "c0", "x"),
    V701("7.0.1", 1622, "g1", "n1", "m1", "m0", "p0", "Z", "F", "b0", "A"),
    V702("7.0.2", 1624, "f1", "m1", "l1", "l0", "o0", "Z", "F", "b0", "A"),
    V703("7.0.3", 1626, V702),
    V710("7.1.0", 1635, "Y0", "f1", "e1", "e0", "h0", "q", "awf", "zvf", "kka");

    final String version;
    final long code;
    final String songPointer, lyricViewModel, lyricPopup, viewBinding, pickerView;
    final String menuClick, translationClick, pronunciationClick, wordAdapter;

    AppleMusic7Release(String version, long code, String songPointer, String lyricViewModel,
            String lyricPopup, String viewBinding, String pickerView, String menuClick,
            String translationClick, String pronunciationClick, String wordAdapter) {
        this.version = version;
        this.code = code;
        this.songPointer = songPointer;
        this.lyricViewModel = lyricViewModel;
        this.lyricPopup = lyricPopup;
        this.viewBinding = viewBinding;
        this.pickerView = pickerView;
        this.menuClick = menuClick;
        this.translationClick = translationClick;
        this.pronunciationClick = pronunciationClick;
        this.wordAdapter = wordAdapter;
    }

    AppleMusic7Release(String version, long code, AppleMusic7Release abi) {
        this(version, code, abi.songPointer, abi.lyricViewModel, abi.lyricPopup, abi.viewBinding,
            abi.pickerView, abi.menuClick, abi.translationClick, abi.pronunciationClick, abi.wordAdapter);
    }

    boolean uses702Abi() {
        return this == V702 || this == V703;
    }

    boolean uses710Abi() {
        return this == V710;
    }

    String updateSongMethod() { return uses710Abi() ? "G2" : "F2"; }
    String hasTranslationMethod() { return uses710Abi() ? "s2" : "u2"; }
    String hasPronunciationMethod() { return uses710Abi() ? "r2" : "t2"; }
    String translationClickClass() {
        return uses710Abi() ? translationClick : "com.apple.android.music.navigation.deeplink." + translationClick;
    }
    String pronunciationClickClass() {
        return uses710Abi() ? pronunciationClick : "com.apple.android.music.player.fragment." + pronunciationClick;
    }
    String wordAdapterClass() {
        return uses710Abi() ? wordAdapter : "com.apple.android.music.player." + wordAdapter;
    }
    String wordAdapterMethod() { return uses710Abi() ? "Z" : "c0"; }

    static AppleMusic7Release match(String version, long code) {
        if (version == null) return null;
        String name = version.trim();
        for (AppleMusic7Release release : values()) {
            if (release.code == code && release.version.equals(name)) return release;
        }
        return null;
    }

    <T> ComposeState<T> composeState(ClassLoader loader, T initial) throws ReflectiveOperationException {
        boolean v710 = uses710Abi();
        boolean patch = uses702Abi();
        Class<?> state = Class.forName(v710 ? "vgf" : patch ? "z0.C0" : this == V701 ? "z0.D0" : "z0.z0", false, loader);
        Class<?> factoryOwner = Class.forName(v710 ? "zc5" : patch ? "C4.f" : this == V701 ? "Bh.b" : "Fi.N", false, loader);
        Method factory = factoryOwner.getDeclaredMethod(v710 ? "c" : patch ? "h" : this == V701 ? "j" : "n", Object.class);
        Method read = state.getMethod("getValue"), write = state.getMethod("setValue", Object.class);
        if (!Modifier.isStatic(factory.getModifiers()) || factory.getReturnType() != state
                || read.getReturnType() != Object.class || write.getReturnType() != void.class) {
            throw new NoSuchMethodException("Apple Music Compose state ABI");
        }
        factory.setAccessible(true);
        Object value = factory.invoke(null, initial);
        if (value == null || value.getClass() != state) throw new IllegalStateException("Apple Music Compose state");
        return new ComposeState<>(value, read, write);
    }

    static final class ComposeState<T> {
        private final Object state;
        private final Method read, write;

        private ComposeState(Object state, Method read, Method write) {
            this.state = state;
            this.read = read;
            this.write = write;
        }

        @SuppressWarnings("unchecked")
        T get() throws ReflectiveOperationException { return (T) read.invoke(state); }

        void set(T value) throws ReflectiveOperationException { write.invoke(state, value); }
    }

    @Override public String toString() { return version + "/" + code; }
}
