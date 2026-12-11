package com.thebestinsight.stockradar;

import android.webkit.JavascriptInterface;

/**
 * 웹 화면(window.TBApp)에서 호출하는 앱 기능. 앱 도메인 페이지에서만 동작합니다.
 * 개인정보를 반환하지 않으며, 알림 표시·권한 요청과 광고 상태 조회·제어만 제공합니다.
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

    /** 광고 상태 JSON: adFree, adFreeUntil(ms), premium, rewardedReady, rewardHours */
    @JavascriptInterface
    public String adStatus() {
        if (!activity.isTrustedPage() || activity.ads() == null) return "{}";
        return activity.ads().statusJson();
    }

    /** 웹의 '광고 보고 6시간 광고 없이 보기' 버튼에서 호출. 안내창 → 보상형 광고. */
    @JavascriptInterface
    public void showRewardedAd() {
        if (!activity.isTrustedPage() || activity.ads() == null) return;
        activity.runOnUiThread(() -> activity.ads().offerRewarded());
    }

    /** 로그인 후 서버에 저장된 광고 없음 종료 시각(ms)을 앱에 알려 줄 때. 최대 지금+6시간. */
    @JavascriptInterface
    public void setAdFreeUntil(double untilMs) {
        if (!activity.isTrustedPage() || activity.ads() == null) return;
        activity.runOnUiThread(() -> activity.ads().syncAdFreeUntil((long) untilMs));
    }

    /** 구독(광고 제거) 회원 여부. 결제 연동 후 사용합니다. */
    @JavascriptInterface
    public void setPremium(boolean on) {
        if (!activity.isTrustedPage() || activity.ads() == null) return;
        activity.runOnUiThread(() -> activity.ads().setPremium(on));
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
