package com.thebestinsight.stockradar;

import android.webkit.JavascriptInterface;

/**
 * 웹 화면(window.TBApp)에서 호출하는 앱 기능. 앱 도메인 페이지에서만 동작합니다.
 * 개인정보를 반환하지 않으며, 알림 표시와 권한 요청만 제공합니다.
 */
public class AppBridge {
    private final MainActivity activity;

    AppBridge(MainActivity activity) {
        this.activity = activity;
    }

    @JavascriptInterface
    public String version() {
        return BuildConfig.VERSION_NAME;
    }

    @JavascriptInterface
    public boolean notificationsEnabled() {
        return activity.isTrustedPage() && Notifier.enabled(activity);
    }

    @JavascriptInterface
    public void requestNotifications() {
        if (!activity.isTrustedPage()) return;
        activity.runOnUiThread(activity::requestNotificationPermission);
    }

    @JavascriptInterface
    public void notify(String title, String body, String path) {
        if (!activity.isTrustedPage()) return;
        Notifier.show(activity, clip(title, 80), clip(body, 300), path);
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
