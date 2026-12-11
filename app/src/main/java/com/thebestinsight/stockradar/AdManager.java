package com.thebestinsight.stockradar;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

import org.json.JSONObject;

/**
 * 애드몹 광고 관리.
 * - 화면 하단 배너(적응형). 광고 없음 상태이거나 키보드가 열려 있으면 숨깁니다.
 * - 보상형 광고: 1회 시청 시 6시간 동안 광고 없음. 기기에 저장되어 재로그인·재시작 후에도 유지됩니다.
 * - setPremium(true): 나중에 구독(광고 제거) 회원에게 광고를 아예 불러오지 않도록 하는 자리.
 */
class AdManager {
    static final long REWARD_MS = 6L * 60 * 60 * 1000;
    private static final String PREFS = "ads";
    private static final String KEY_UNTIL = "adFreeUntil";
    private static final String KEY_PREMIUM = "adFreePremium";

    private final MainActivity activity;
    private final View adArea;
    private final FrameLayout bannerBox;
    private final TextView removeLink;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expiryCheck = this::refresh;

    private AdView banner;
    private RewardedAd rewarded;
    private boolean loadingRewarded;
    private boolean initialized;
    private boolean keyboardOpen;
    private boolean destroyed;

    AdManager(MainActivity activity, View adArea, FrameLayout bannerBox, TextView removeLink) {
        this.activity = activity;
        this.adArea = adArea;
        this.bannerBox = bannerBox;
        this.removeLink = removeLink;
        this.prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        removeLink.setOnClickListener(v -> offerRewarded());
    }

    void start() {
        refresh();
        new Thread(() -> MobileAds.initialize(activity, status -> activity.runOnUiThread(() -> {
            if (destroyed) return;
            initialized = true;
            refresh();
            loadRewarded();
        })), "ads-init").start();
    }

    // ---------- 상태 ----------

    long adFreeUntil() {
        return prefs.getLong(KEY_UNTIL, 0L);
    }

    boolean premium() {
        return prefs.getBoolean(KEY_PREMIUM, false);
    }

    boolean isAdFree() {
        return premium() || System.currentTimeMillis() < adFreeUntil();
    }

    String statusJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("adFree", isAdFree());
            o.put("adFreeUntil", adFreeUntil());
            o.put("premium", premium());
            o.put("rewardedReady", rewarded != null);
            o.put("rewardHours", REWARD_MS / 3600000L);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    /** 웹(로그인 후 서버 저장값)에서 광고 없음 종료 시각을 알려 줄 때. 지금부터 6시간을 넘지 않게 제한합니다. */
    void syncAdFreeUntil(long until) {
        long now = System.currentTimeMillis();
        long capped = Math.min(until, now + REWARD_MS);
        if (capped > adFreeUntil()) {
            prefs.edit().putLong(KEY_UNTIL, capped).apply();
            refresh();
        }
    }

    void setPremium(boolean on) {
        prefs.edit().putBoolean(KEY_PREMIUM, on).apply();
        refresh();
        notifyWeb("status");
    }

    void setKeyboardOpen(boolean open) {
        if (keyboardOpen == open) return;
        keyboardOpen = open;
        refresh();
    }

    // ---------- 배너 ----------

    void refresh() {
        if (destroyed) return;
        handler.removeCallbacks(expiryCheck);
        boolean adFree = isAdFree();
        if (adFree) {
            destroyBanner();
            adArea.setVisibility(View.GONE);
            if (!premium()) {
                long left = adFreeUntil() - System.currentTimeMillis();
                if (left > 0) handler.postDelayed(expiryCheck, left + 1000);
            }
            return;
        }
        if (!initialized) {
            adArea.setVisibility(View.GONE);
            return;
        }
        if (banner == null) createBanner();
        adArea.setVisibility(keyboardOpen ? View.GONE : View.VISIBLE);
    }

    private void createBanner() {
        banner = new AdView(activity);
        banner.setAdUnitId(BuildConfig.ADMOB_BANNER_ID);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int widthDp = (int) (dm.widthPixels / dm.density);
        banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp));
        banner.setAdListener(new AdListener() {
            @Override
            public void onAdFailedToLoad(@NonNull LoadAdError error) {
                // 광고가 없을 때 빈 칸을 남기지 않습니다. 다음 화면 갱신 때 다시 시도합니다.
                bannerBox.setVisibility(View.GONE);
            }

            @Override
            public void onAdLoaded() {
                bannerBox.setVisibility(View.VISIBLE);
            }
        });
        bannerBox.removeAllViews();
        bannerBox.addView(banner);
        banner.loadAd(new AdRequest.Builder().build());
    }

    private void destroyBanner() {
        if (banner != null) {
            bannerBox.removeAllViews();
            banner.destroy();
            banner = null;
        }
    }

    // ---------- 보상형 ----------

    private void loadRewarded() {
        if (destroyed || !initialized || rewarded != null || loadingRewarded || premium()) return;
        loadingRewarded = true;
        RewardedAd.load(activity, BuildConfig.ADMOB_REWARDED_ID, new AdRequest.Builder().build(),
                new RewardedAdLoadCallback() {
                    @Override
                    public void onAdLoaded(@NonNull RewardedAd ad) {
                        loadingRewarded = false;
                        rewarded = ad;
                    }

                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError error) {
                        loadingRewarded = false;
                        rewarded = null;
                    }
                });
    }

    /** 광고를 보기 전에 보상 내용을 먼저 알리고 동의를 받습니다. */
    void offerRewarded() {
        if (destroyed || activity.isFinishing()) return;
        if (rewarded == null) {
            loadRewarded();
            activity.toastText(activity.getString(R.string.ad_reward_unavailable));
            notifyWeb("rewarded_unavailable");
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.ad_reward_title)
                .setMessage(R.string.ad_reward_body)
                .setPositiveButton(R.string.ad_reward_watch, (d, w) -> showRewarded())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showRewarded() {
        RewardedAd ad = rewarded;
        if (ad == null) {
            offerRewarded();
            return;
        }
        rewarded = null;
        final boolean[] earned = {false};
        ad.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override
            public void onAdDismissedFullScreenContent() {
                if (earned[0]) {
                    activity.toastText(activity.getString(R.string.ad_reward_done));
                    notifyWeb("rewarded");
                }
                loadRewarded();
            }

            @Override
            public void onAdFailedToShowFullScreenContent(@NonNull com.google.android.gms.ads.AdError error) {
                activity.toastText(activity.getString(R.string.ad_reward_unavailable));
                loadRewarded();
            }
        });
        ad.show(activity, item -> {
            earned[0] = true;
            prefs.edit().putLong(KEY_UNTIL, System.currentTimeMillis() + REWARD_MS).apply();
            refresh();
        });
    }

    /** 웹 화면에 광고 상태 변화를 알립니다: window 'tbapp-ads' 이벤트(detail.type, detail.status). */
    private void notifyWeb(String type) {
        try {
            JSONObject detail = new JSONObject();
            detail.put("type", type);
            detail.put("status", new JSONObject(statusJson()));
            activity.dispatchWebEvent("tbapp-ads", detail.toString());
        } catch (Exception ignored) {
        }
    }

    // ---------- 생명주기 ----------

    void onResume() {
        if (banner != null) banner.resume();
        refresh();
    }

    void onPause() {
        if (banner != null) banner.pause();
    }

    void onDestroy() {
        destroyed = true;
        handler.removeCallbacks(expiryCheck);
        destroyBanner();
    }
}
