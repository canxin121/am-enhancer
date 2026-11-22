package cn.cxits.amenhancer;

/** Display copy for Apple's built-in Home features with no public catalog record. */
final class ContentLanguage700HomeText {
    static final ContentLanguage700HomeText CONCERTS = new ContentLanguage700HomeText(
        "Find Concerts Nearby", "查找附近的演唱会", "尋找附近的演唱會");
    static final ContentLanguage700HomeText CONCERTS_DESCRIPTION = new ContentLanguage700HomeText(
        "Upcoming shows will appear here.", "即将举行的演出会显示在这里。", "即將舉行的演出會顯示在這裡。");
    static final ContentLanguage700HomeText CONCERTS_LOCATION = new ContentLanguage700HomeText("Set Location", "设置位置", "設定位置");
    static final ContentLanguage700HomeText REPLAY_MONTHLY = new ContentLanguage700HomeText(
        "Replay Monthly", "音乐回忆：月度回顾", "音樂回憶：每月回顧");
    static final ContentLanguage700HomeText REPLAY_DESCRIPTION = new ContentLanguage700HomeText(
        "Revisit the artists, songs and albums that defined your month.",
        "回顾本月最常聆听的艺人、歌曲和专辑。", "重溫本月最常聆聽的藝人、歌曲和專輯。");

    final String original;
    private final String simplified, traditional;

    ContentLanguage700HomeText(String original, String simplified, String traditional) {
        this.original = original;
        this.simplified = simplified;
        this.traditional = traditional;
    }

    String project(String language) {
        if ("zh-Hans".equals(language)) return simplified;
        if ("zh-Hant".equals(language)) return traditional;
        return original;
    }

    static ContentLanguage700HomeText playlist(String title, boolean favorite, String type) {
        if (title == null) return null;
        if (favorite && (title.equals("Favourite Songs") || title.equals("Favorite Songs")))
            return new ContentLanguage700HomeText(title, "喜爱的歌曲", "喜愛的歌曲");
        if ("personal-mix".equals(type)) {
            switch (title) {
                case "New Music": return new ContentLanguage700HomeText(title, "新音乐", "新音樂");
                case "Heavy Rotation": return new ContentLanguage700HomeText(title, "高频循环", "不斷重播");
                case "Your Essentials": return new ContentLanguage700HomeText(title, "你的代表作", "你的代表作");
                case "Get Up!": return new ContentLanguage700HomeText(title, "动起来！", "動起來！");
                case "Chill": return new ContentLanguage700HomeText(title, "轻松一下", "輕鬆一下");
                default: return null;
            }
        }
        if ("replay".equals(type)) {
            if (title.equals("Replay All Time"))
                return new ContentLanguage700HomeText(title, "音乐回忆：历年精选", "音樂回憶：歷年精選");
            if (title.matches("Replay 20[0-9]{2}")) {
                String year = title.substring(7);
                return new ContentLanguage700HomeText(title, "音乐回忆：" + year, "音樂回憶：" + year);
            }
        }
        return null;
    }

    static ContentLanguage700HomeText station(String title, String kind) {
        if (title == null || title.isEmpty()) return null;
        if ("user".equals(kind) && (title.endsWith("’s Station") || title.endsWith("'s Station"))) {
            String name = title.substring(0, title.length() - "'s Station".length());
            if (!name.isEmpty()) return new ContentLanguage700HomeText(title, name + "的电台", name + "的電台");
        }
        if ("discovery".equals(kind) && "Discovery Station".equals(title))
            return new ContentLanguage700HomeText(title, "探索电台", "探索電台");
        if (!"query".equals(kind)) return null;
        switch (title) {
            case "Heartbreak": return new ContentLanguage700HomeText(title, "心碎", "心碎");
            case "Focus": return new ContentLanguage700HomeText(title, "专注", "專注");
            case "Relax": return new ContentLanguage700HomeText(title, "放松", "放鬆");
            case "Love": return new ContentLanguage700HomeText(title, "爱", "愛");
            case "Energy": return new ContentLanguage700HomeText(title, "活力", "活力");
            case "Sleep": return new ContentLanguage700HomeText(title, "入睡", "入睡");
            case "Feel Good": return new ContentLanguage700HomeText(title, "好心情", "好心情");
            case "Feeling Blue": return new ContentLanguage700HomeText(title, "忧郁", "憂鬱");
            default: return null;
        }
    }

    static ContentLanguage700HomeText shelf(String title) {
        if (title == null) return null;
        switch (title) {
            case "C-Pop": return new ContentLanguage700HomeText(title, "华语流行", "華語流行");
            case "J-Pop": return new ContentLanguage700HomeText(title, "日本流行", "日本流行");
            case "K-Pop": return new ContentLanguage700HomeText(title, "韩国流行", "韓國流行");
            case "Contemporary C-Pop": return new ContentLanguage700HomeText(title, "当代华语流行", "當代華語流行");
            case "Artists Who Inspire": return new ContentLanguage700HomeText(title, "带来灵感的艺人", "帶來靈感的藝人");
            case "Essential ’90s Cantopop Albums":
            case "Essential '90s Cantopop Albums":
                return new ContentLanguage700HomeText(title, "90 年代粤语流行经典专辑", "90 年代粵語流行經典專輯");
            case "2000s Mandopop Essentials":
                return new ContentLanguage700HomeText(title, "2000 年代国语流行经典", "2000 年代國語流行經典");
            case "2010s Mandopop":
                return new ContentLanguage700HomeText(title, "2010 年代国语流行", "2010 年代國語流行");
            case "Mandopop Workout": return new ContentLanguage700HomeText(title, "国语流行健身音乐", "國語流行健身音樂");
            default: return null;
        }
    }
}
