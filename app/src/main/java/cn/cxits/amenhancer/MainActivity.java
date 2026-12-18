package cn.cxits.amenhancer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Standalone launcher entry for AM Enhancer styled after Apple Music 7.0.
 *
 * Focuses on signed update checks/installation and concise module overview.
 * All feature toggles and audio/content preferences remain inside Apple Music's
 * native Settings UI.
 */
public final class MainActivity extends Activity {
    private boolean dark;
    private int bgColor, cardColor, textColor, secondaryColor, dividerColor, accentColor;
    private int accentSoftColor, okColor, warnColor, chevronColor;

    private TextView heroPill;
    private View statusDot;
    private ProgressBar checkSpinner;
    private TextView updateTitle, updateBody, updateNotes;
    private TextView primaryButton, secondaryButton;
    private TextView hostValueView;
    private View openAppleRow, openAppleDivider;

    private volatile boolean checking;
    private Bundle latestReply;
    private Runnable primaryAction;
    private Runnable secondaryAction;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initPalette();
        setContentView(buildContent());
        refreshHostInfo();
        checkUpdates(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshHostInfo();
    }

    private void initPalette() {
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bgColor = dark ? 0xFF000000 : 0xFFF2F2F7;
        cardColor = dark ? 0xFF1C1C1E : 0xFFFFFFFF;
        textColor = dark ? 0xFFF5F5F7 : 0xFF1D1D1F;
        secondaryColor = dark ? 0xFF98989D : 0xFF6E6E73;
        dividerColor = dark ? 0xFF2C2C2E : 0xFFE5E5EA;
        accentColor = dark ? 0xFFFA2D48 : 0xFFFA233B;
        accentSoftColor = dark ? 0x29FA2D48 : 0x18FA233B;
        okColor = dark ? 0xFF30D158 : 0xFF34C759;
        warnColor = dark ? 0xFFFF9F0A : 0xFFFF9500;
        chevronColor = dark ? 0xFF5A5A5E : 0xFFC7C7CC;
    }

    private View buildContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);

        LinearLayout container = column();
        container.setClipToPadding(false);
        int hPad = dp(16);
        int baseTop = dp(24);
        int baseBottom = dp(28);
        container.setPadding(hPad, baseTop, hPad, baseBottom);

        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getInsets(WindowInsets.Type.statusBars()).top;
            int bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            container.setPadding(hPad, baseTop + top, hPad, baseBottom + bottom);
            return insets;
        });

        container.addView(buildHero());
        container.addView(sectionHeader("更新", 20));
        container.addView(buildUpdateCard());
        container.addView(sectionHeader("简介", 22));
        container.addView(buildIntroCard());
        container.addView(sectionHeader("关于", 22));
        container.addView(buildLinksCard());

        TextView footer = label("所有增强开关与音频、语言设置均位于 Apple Music 原生「设置」页面中。", 12, false, secondaryColor);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = dp(18);
        fp.leftMargin = dp(12);
        fp.rightMargin = dp(12);
        container.addView(footer, fp);

        scroll.addView(container, new ScrollView.LayoutParams(-1, -2));
        return scroll;
    }

    private View buildHero() {
        LinearLayout hero = column();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(8), dp(8), dp(8), dp(4));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.am_enhancer_full);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
            }
        });
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        hero.addView(icon, iconLp);

        TextView title = label("AM Enhancer", 26, true, textColor);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-2, -2);
        titleLp.topMargin = dp(12);
        hero.addView(title, titleLp);

        TextView subtitle = label("Apple Music 轻量化增强模块", 14, false, secondaryColor);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = dp(4);
        hero.addView(subtitle, subLp);

        heroPill = label("", 12, true, accentColor);
        heroPill.setGravity(Gravity.CENTER);
        heroPill.setPadding(dp(12), dp(5), dp(12), dp(5));
        heroPill.setBackground(roundedShape(accentSoftColor, 999));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(-2, -2);
        pillLp.topMargin = dp(12);
        hero.addView(heroPill, pillLp);

        return hero;
    }

    private View buildUpdateCard() {
        LinearLayout card = cardContainer();

        LinearLayout headerWrap = column();
        headerWrap.setPadding(dp(16), dp(16), dp(16), dp(14));

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);

        statusDot = new View(this);
        statusDot.setBackground(roundedShape(accentColor, 999));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.rightMargin = dp(8);
        statusRow.addView(statusDot, dotLp);

        checkSpinner = new ProgressBar(this);
        checkSpinner.setIndeterminate(true);
        checkSpinner.setIndeterminateTintList(ColorStateList.valueOf(accentColor));
        checkSpinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        spinLp.rightMargin = dp(8);
        statusRow.addView(checkSpinner, spinLp);

        updateTitle = label("正在检查更新", 16, true, textColor);
        statusRow.addView(updateTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        headerWrap.addView(statusRow, new LinearLayout.LayoutParams(-1, -2));

        updateBody = label("正在读取并验证官方签名发布清单…", 13.5f, false, secondaryColor);
        updateBody.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, -2);
        bodyLp.topMargin = dp(6);
        headerWrap.addView(updateBody, bodyLp);

        updateNotes = label("", 13, false, textColor);
        updateNotes.setLineSpacing(dp(3), 1f);
        updateNotes.setPadding(dp(12), dp(10), dp(12), dp(10));
        updateNotes.setBackground(roundedShape(dark ? 0xFF262629 : 0xFFF2F2F7, 10));
        updateNotes.setVisibility(View.GONE);
        LinearLayout.LayoutParams notesLp = new LinearLayout.LayoutParams(-1, -2);
        notesLp.topMargin = dp(10);
        headerWrap.addView(updateNotes, notesLp);

        primaryButton = filledButton("检查更新", accentColor, Color.WHITE, () -> {
            if (primaryAction != null) primaryAction.run();
        });
        LinearLayout.LayoutParams primaryLp = new LinearLayout.LayoutParams(-1, dp(46));
        primaryLp.topMargin = dp(14);
        headerWrap.addView(primaryButton, primaryLp);

        secondaryButton = filledButton("仅更新模块 APK", accentSoftColor, accentColor, () -> {
            if (secondaryAction != null) secondaryAction.run();
        });
        secondaryButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(-1, dp(42));
        secLp.topMargin = dp(8);
        headerWrap.addView(secondaryButton, secLp);

        card.addView(headerWrap, new LinearLayout.LayoutParams(-1, -2));
        card.addView(insetDivider());
        card.addView(actionRow("选择本地 APK 更新", "手动验证并安装已下载的安装包", this::openLocalInstaller));

        openAppleDivider = insetDivider();
        card.addView(openAppleDivider);
        openAppleRow = actionRow("打开 Apple Music", "前往原生「设置 → AM Enhancer」配置功能", this::openAppleMusic);
        card.addView(openAppleRow);

        return card;
    }

    private View buildIntroCard() {
        LinearLayout card = cardContainer();

        TextView desc = label(
                "AM Enhancer 为 Android 端 Apple Music 提供 USB DAC 独占 Hi-Fi 输出、内容语言与展示地区自定义，以及歌词翻译与注音来源增强。",
                14, false, textColor);
        desc.setLineSpacing(dp(4), 1f);
        desc.setPadding(dp(16), dp(15), dp(16), dp(14));
        card.addView(desc, new LinearLayout.LayoutParams(-1, -2));

        card.addView(insetDivider());
        card.addView(kvRow("模块版本", Compatibility.VERSION + " (" + Compatibility.MODULE_VERSION_CODE + ")"));
        card.addView(insetDivider());
        card.addView(kvRow("当前构建", shortId(BuildStamp.ID)));
        card.addView(insetDivider());
        LinearLayout hostRow = kvRow("宿主状态", "检测中…");
        hostValueView = (TextView) hostRow.getChildAt(1);
        card.addView(hostRow);
        card.addView(insetDivider());
        card.addView(kvRow("支持范围", "Apple Music " + Compatibility.LAST_SIX + " · 7.0.0+"));

        return card;
    }

    private View buildLinksCard() {
        LinearLayout card = cardContainer();
        card.addView(actionRow("项目 GitHub", "查看源码与 APK 发布记录", () -> openLink(EnhancerUpdateChannel.PUBLIC_REPO)));
        card.addView(insetDivider());
        card.addView(actionRow("作者 GitHub", "canxin121", () -> openLink(EnhancerUpdateChannel.AUTHOR)));
        card.addView(insetDivider());
        card.addView(actionRow("作者博客", "blog.cxits.cn", () -> openLink(EnhancerUpdateChannel.BLOG)));
        return card;
    }

    private void refreshHostInfo() {
        HostApp.PatchedHostInfo patched = HostApp.inspectPatchedHost(this);
        if (patched != null) {
            boolean mismatch = !BuildStamp.ID.equals(patched.buildId)
                    || Compatibility.MODULE_VERSION_CODE != patched.moduleVersionCode;
            String hostText = "便携版 · Apple Music " + UiStyle.clean(patched.hostVersionName, 24);
            hostValueView.setText(mismatch ? hostText + "（版本不一致）" : hostText);
            hostValueView.setTextColor(mismatch ? warnColor : secondaryColor);
            heroPill.setText(mismatch
                    ? "便携版版本不一致 · 请同步更新"
                    : "便携版 · Apple Music " + UiStyle.clean(patched.hostVersionName, 24));
            heroPill.setTextColor(mismatch ? warnColor : accentColor);
            heroPill.setBackground(roundedShape(mismatch ? (dark ? 0x29FF9F0A : 0x1AFF9500) : accentSoftColor, 999));
            setOpenAppleVisible(true);
            return;
        }
        try {
            PackageInfo host = HostApp.requireInstalled(this);
            String ver = UiStyle.clean(host.versionName, 24);
            boolean supported = Compatibility.isSupported(host.versionName);
            hostValueView.setText("Apple Music " + ver + (supported ? "" : "（不在支持范围）"));
            hostValueView.setTextColor(supported ? secondaryColor : warnColor);
            heroPill.setText("版本 " + Compatibility.VERSION + " · Apple Music " + ver);
            heroPill.setTextColor(accentColor);
            heroPill.setBackground(roundedShape(accentSoftColor, 999));
            setOpenAppleVisible(true);
        } catch (IllegalStateException missing) {
            hostValueView.setText("未安装 Apple Music");
            hostValueView.setTextColor(secondaryColor);
            heroPill.setText("版本 " + Compatibility.VERSION + " · 构建 " + shortId(BuildStamp.ID));
            heroPill.setTextColor(accentColor);
            heroPill.setBackground(roundedShape(accentSoftColor, 999));
            setOpenAppleVisible(false);
        }
    }

    private void setOpenAppleVisible(boolean visible) {
        int v = visible ? View.VISIBLE : View.GONE;
        if (openAppleRow != null) openAppleRow.setVisibility(v);
        if (openAppleDivider != null) openAppleDivider.setVisibility(v);
    }

    private void checkUpdates(boolean force) {
        if (checking) return;
        checking = true;
        statusDot.setVisibility(View.GONE);
        checkSpinner.setVisibility(View.VISIBLE);
        updateTitle.setText("正在检查更新");
        updateBody.setText("正在读取并验证 GitHub 官方签名发布清单…");
        updateNotes.setVisibility(View.GONE);
        primaryButton.setText("正在检查…");
        primaryButton.setEnabled(false);
        primaryButton.setAlpha(0.6f);
        primaryAction = null;
        secondaryButton.setVisibility(View.GONE);
        secondaryAction = null;

        new Thread(() -> {
            try {
                Bundle reply = EnhancerUpdateChannel.check(getApplicationContext(), force);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    checking = false;
                    latestReply = reply;
                    renderUpdateResult(reply, null);
                });
            } catch (Throwable error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    checking = false;
                    renderUpdateResult(null, error);
                });
            }
        }, "AME-app-update-check").start();
    }

    private void renderUpdateResult(Bundle reply, Throwable failure) {
        checkSpinner.setVisibility(View.GONE);
        statusDot.setVisibility(View.VISIBLE);
        primaryButton.setEnabled(true);
        primaryButton.setAlpha(1f);
        secondaryButton.setVisibility(View.GONE);
        secondaryAction = null;
        updateNotes.setVisibility(View.GONE);

        if (failure != null || reply == null) {
            setStatusColor(warnColor);
            updateTitle.setText("检查更新失败");
            String msg = failure == null ? "无法获取更新信息" : UiStyle.clean(failure.getMessage(), 220);
            updateBody.setText(msg.isEmpty() ? "请检查网络连接后重试。" : msg);
            primaryButton.setText("重新检查更新");
            primaryAction = () -> checkUpdates(true);
            return;
        }

        boolean patchedHost = EnhancerUpdateChannel.TARGET_PATCHED_HOST.equals(reply.getString("target"));
        String status = reply.getString("status", "held");
        if (patchedHost) {
            renderPatchedHostUpdate(reply, status);
            return;
        }

        String installedVer = UiStyle.clean(reply.getString("installedVersion", Compatibility.VERSION), 32);
        String installedBuild = shortId(reply.getString("installedBuildId", BuildStamp.ID));
        if ("new".equals(status) && reply.getBoolean("newer", false)) {
            String build = reply.getString("buildId", "");
            String ver = UiStyle.clean(reply.getString("version", ""), 32);
            String notes = UiStyle.clean(reply.getString("notes", ""), 400);
            setStatusColor(accentColor);
            updateTitle.setText("发现新构建 · " + ver);
            updateBody.setText("目标构建 " + shortId(build) + "（当前 " + installedBuild + "）");
            showNotes(notes);
            primaryButton.setText("下载并更新模块");
            primaryAction = () -> openRemoteInstaller(EnhancerUpdateChannel.TARGET_MODULE, build, false, "");
        } else if ("held".equals(status)) {
            setStatusColor(secondaryColor);
            updateTitle.setText("公开更新暂不可用");
            updateBody.setText("当前版本 " + installedVer + "（构建 " + installedBuild + "），公开签名清单暂未发布新构建。");
            primaryButton.setText("重新检查更新");
            primaryAction = () -> checkUpdates(true);
        } else {
            setStatusColor(okColor);
            updateTitle.setText("已是最新版本");
            updateBody.setText("AM Enhancer " + installedVer + " · 构建 " + installedBuild);
            primaryButton.setText("重新检查更新");
            primaryAction = () -> checkUpdates(true);
        }
    }

    private void renderPatchedHostUpdate(Bundle reply, String status) {
        String instHostVer = UiStyle.clean(reply.getString("installedHostVersion", ""), 32);
        String instHostBuild = shortId(reply.getString("installedHostBuildId", BuildStamp.ID));
        String instModVer = UiStyle.clean(reply.getString("installedModuleVersion", Compatibility.VERSION), 32);
        String instModBuild = shortId(reply.getString("installedModuleBuildId", BuildStamp.ID));

        if ("held".equals(status)) {
            setStatusColor(secondaryColor);
            updateTitle.setText("公开更新暂不可用");
            updateBody.setText("当前 Apple Music " + instHostVer + " 便携版（" + instHostBuild
                    + "）· 模块 " + instModVer + "（" + instModBuild + "）。");
            primaryButton.setText("重新检查更新");
            primaryAction = () -> checkUpdates(true);
            return;
        }

        boolean hostNewer = reply.getBoolean("hostNewer", false);
        boolean moduleNewer = reply.getBoolean("moduleNewer", false);
        boolean mismatch = reply.getBoolean("pairMismatch", false);
        String hostBuild = reply.getString("hostBuildId", "");
        String modBuild = reply.getString("moduleBuildId", "");

        if (hostNewer && moduleNewer) {
            String hostVer = UiStyle.clean(reply.getString("hostVersion", ""), 32);
            String hostModVer = UiStyle.clean(reply.getString("hostModuleVersion", ""), 32);
            setStatusColor(accentColor);
            updateTitle.setText("发现新版本（需更新两个包）");
            updateBody.setText("Apple Music " + hostVer + " 便携版 · AM Enhancer " + hostModVer
                    + "（构建 " + shortId(hostBuild) + "）\n安装便携版后会继续引导更新配套模块。");
            showNotes(UiStyle.clean(reply.getString("hostNotes", ""), 360));
            primaryButton.setText("先更新便携版 APK");
            primaryAction = () -> openRemoteInstaller(
                    EnhancerUpdateChannel.TARGET_PATCHED_HOST, hostBuild, true, modBuild);
            secondaryButton.setText("仅更新模块 APK");
            secondaryButton.setVisibility(View.VISIBLE);
            secondaryAction = () -> openRemoteInstaller(
                    EnhancerUpdateChannel.TARGET_MODULE, modBuild, false, "");
        } else if (hostNewer) {
            String hostVer = UiStyle.clean(reply.getString("hostVersion", ""), 32);
            String hostModVer = UiStyle.clean(reply.getString("hostModuleVersion", ""), 32);
            setStatusColor(mismatch ? warnColor : accentColor);
            updateTitle.setText(mismatch ? "便携版版本不一致，需更新" : "发现新版 Apple Music 便携版");
            updateBody.setText("Apple Music " + hostVer + " · AM Enhancer " + hostModVer
                    + "（目标构建 " + shortId(hostBuild) + "）");
            showNotes(UiStyle.clean(reply.getString("hostNotes", ""), 360));
            primaryButton.setText("下载并更新便携版");
            primaryAction = () -> openRemoteInstaller(
                    EnhancerUpdateChannel.TARGET_PATCHED_HOST, hostBuild, false, "");
        } else if (moduleNewer) {
            String modVer = UiStyle.clean(reply.getString("moduleVersion", ""), 32);
            setStatusColor(mismatch ? warnColor : accentColor);
            updateTitle.setText(mismatch ? "模块版本不一致，需更新" : "发现新版 AM Enhancer 模块");
            updateBody.setText("AM Enhancer " + modVer + "（目标构建 " + shortId(modBuild) + "）");
            showNotes(UiStyle.clean(reply.getString("moduleNotes", ""), 360));
            primaryButton.setText("下载并更新模块");
            primaryAction = () -> openRemoteInstaller(
                    EnhancerUpdateChannel.TARGET_MODULE, modBuild, false, "");
        } else if (mismatch || "mismatch".equals(status)) {
            setStatusColor(warnColor);
            updateTitle.setText("检测到版本不一致");
            updateBody.setText("便携版内嵌构建（" + instHostBuild + "）与当前模块（" + instModBuild
                    + "）不一致，增强功能已暂停。请前往 GitHub Releases 安装同一版本的两个 APK。");
            primaryButton.setText("查看 GitHub Releases");
            primaryAction = () -> openLink(EnhancerUpdateChannel.RELEASES_PAGE);
        } else {
            setStatusColor(okColor);
            updateTitle.setText("已是最新版本");
            updateBody.setText("Apple Music " + instHostVer + " 便携版与 AM Enhancer " + instModVer
                    + " 均为最新且版本一致（构建 " + instHostBuild + "）。");
            primaryButton.setText("重新检查更新");
            primaryAction = () -> checkUpdates(true);
        }
    }

    private void showNotes(String notes) {
        if (notes != null && !notes.isEmpty()) {
            updateNotes.setText(notes);
            updateNotes.setVisibility(View.VISIBLE);
        } else {
            updateNotes.setVisibility(View.GONE);
        }
    }

    private void setStatusColor(int color) {
        statusDot.setBackground(roundedShape(color, 999));
    }

    private void openRemoteInstaller(String target, String buildId, boolean alsoUpdateModule, String moduleBuildId) {
        Intent intent = new Intent(this, EnhancerUpdateInstaller.class)
                .setAction("remote")
                .putExtra("target", target)
                .putExtra("buildId", buildId == null ? "" : buildId)
                .putExtra("alsoUpdateModule", alsoUpdateModule)
                .putExtra("moduleBuildId", moduleBuildId == null ? "" : moduleBuildId);
        startActivity(intent);
    }

    private void openLocalInstaller() {
        Intent intent = new Intent(this, EnhancerUpdateInstaller.class).setAction("local");
        startActivity(intent);
    }

    private void openAppleMusic() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(HostApp.PACKAGE);
            if (launch == null) {
                showAlert("无法打开 Apple Music", "未找到可启动的 Apple Music 应用。");
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        } catch (RuntimeException failure) {
            showAlert("无法打开 Apple Music", UiStyle.clean(failure.getMessage(), 180));
        }
    }

    private void openLink(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (RuntimeException failure) {
            showAlert("无法打开链接", UiStyle.clean(failure.getMessage(), 180));
        }
    }

    private void showAlert(String title, String message) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private LinearLayout cardContainer() {
        LinearLayout card = column();
        card.setBackground(roundedShape(cardColor, 16));
        card.setClipToOutline(true);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
            }
        });
        return card;
    }

    private TextView sectionHeader(String text, int topMarginDp) {
        TextView header = label(text, 13, true, secondaryColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topMarginDp);
        lp.bottomMargin = dp(8);
        lp.leftMargin = dp(16);
        header.setLayoutParams(lp);
        return header;
    }

    private LinearLayout actionRow(String titleText, String subtitleText, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), dp(12), dp(14), dp(12));
        row.setBackground(ripple(cardColor, 0));
        row.setOnClickListener(v -> onClick.run());

        LinearLayout texts = column();
        TextView title = label(titleText, 15.5f, false, textColor);
        texts.addView(title, new LinearLayout.LayoutParams(-1, -2));
        if (subtitleText != null && !subtitleText.isEmpty()) {
            TextView sub = label(subtitleText, 12.5f, false, secondaryColor);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(2);
            texts.addView(sub, slp);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView chevron = label("›", 20, false, chevronColor);
        chevron.setPadding(dp(8), 0, 0, 0);
        row.addView(chevron, new LinearLayout.LayoutParams(-2, -2));

        return row;
    }

    private LinearLayout kvRow(String key, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(16), dp(11), dp(16), dp(11));

        TextView k = label(key, 15, false, textColor);
        row.addView(k, new LinearLayout.LayoutParams(-2, -2));

        TextView v = label(value, 14.5f, false, secondaryColor);
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, -2, 1f);
        vlp.leftMargin = dp(12);
        row.addView(v, vlp);

        return row;
    }

    private TextView filledButton(String text, int bg, int fg, Runnable onClick) {
        TextView btn = label(text, 15.5f, true, fg);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(ripple(bg, 12));
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private View insetDivider() {
        View line = new View(this);
        line.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f)));
        lp.leftMargin = dp(16);
        line.setLayoutParams(lp);
        return line;
    }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        return col;
    }

    private TextView label(String text, float sizeSp, boolean bold, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif",
                bold ? Typeface.BOLD : Typeface.NORMAL));
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private GradientDrawable roundedShape(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private RippleDrawable ripple(int fillColor, float radiusDp) {
        int press = dark ? 0x22FFFFFF : 0x16000000;
        return new RippleDrawable(ColorStateList.valueOf(press), roundedShape(fillColor, radiusDp), null);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String shortId(String id) {
        if (id == null || id.isEmpty()) return "未知";
        return id.substring(0, Math.min(8, id.length()));
    }
}
