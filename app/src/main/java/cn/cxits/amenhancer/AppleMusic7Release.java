package cn.cxits.amenhancer;

/** Host releases whose Compose, lyric binding and catalog entry points were audited. */
enum AppleMusic7Release {
    V700("7.0.0", 1614, "f1", "m1", "l1", "l0", "o0", "a0", "H", "c0", "x"),
    V701("7.0.1", 1622, "g1", "n1", "m1", "m0", "p0", "Z", "F", "b0", "A");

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

    static AppleMusic7Release match(String version, long code) {
        for (AppleMusic7Release release : values()) {
            if (release.code == code && release.version.equals(version)) return release;
        }
        return null;
    }

    @Override public String toString() { return version + "/" + code; }
}
