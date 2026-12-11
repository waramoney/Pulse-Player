package com.thebestinsight.stockradar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.browser.customtabs.CustomTabColorSchemeParams;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

import java.net.URISyntaxException;

/**
 * TheBest StockRadar — Android 앱 본체.
 * 회원 서비스 화면을 앱 안의 WebView로 표시하고, 앱 전용 기능(스플래시, 당겨서 새로고침,
 * 오프라인 화면, Android 시스템 알림, 바로가기, 외부 링크 Custom Tabs, 뒤로가기 처리)을 제공합니다.
 */
public class MainActivity extends AppCompatActivity {

    static final String APP_HOST = "stockfactorservice.pages.dev";
    static final String BASE_URL = "https://" + APP_HOST + "/";
    static final String START_URL = BASE_URL + "index.html?source=app";
    static final String EXTRA_PATH = "com.thebestinsight.stockradar.PATH";

    private WebView web;
    private SwipeRefreshLayout swipe;
    private ProgressBar progress;
    private View offline;
    private TextView offlineTitle;
    private TextView offlineBody;
    private String failedUrl;
    private boolean mainFrameFailed;
    private long lastBackAt;
    private volatile String currentHost = "";
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean webDestroyed;
    private AdManager ads;

    private final ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted ->
                    toast(granted && Notifier.enabled(this) ? R.string.notif_enabled : R.string.notif_denied));

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View root = findViewById(R.id.root);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(sys.left, sys.top, sys.right, Math.max(sys.bottom, ime.bottom));
            if (ads != null) ads.setKeyboardOpen(ime.bottom > sys.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        web = findViewById(R.id.web);
        swipe = findViewById(R.id.swipe);
        progress = findViewById(R.id.progress);
        offline = findViewById(R.id.offline);
        offlineTitle = findViewById(R.id.offline_title);
        offlineBody = findViewById(R.id.offline_body);
        Button retry = findViewById(R.id.retry);
        retry.setOnClickListener(v -> retry());

        Notifier.createChannel(this);
        setupWebView();

        ads = new AdManager(this, findViewById(R.id.ad_area), (FrameLayout) findViewById(R.id.ad_banner),
                (TextView) findViewById(R.id.ad_remove));
        ads.start();

        swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.brand_accent));
        swipe.setProgressBackgroundColorSchemeColor(ContextCompat.getColor(this, R.color.brand_navy));
        swipe.setOnChildScrollUpCallback((parent, child) -> web.getScrollY() > 0);
        swipe.setOnRefreshListener(() -> {
            if (offline.getVisibility() == View.VISIBLE) retry();
            else web.reload();
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (offline.getVisibility() == View.VISIBLE && web.canGoBack()) {
                    hideOffline();
                    web.goBack();
                } else if (web.canGoBack()) {
                    web.goBack();
                } else if (System.currentTimeMillis() - lastBackAt < 2000) {
                    finish();
                } else {
                    lastBackAt = System.currentTimeMillis();
                    toast(R.string.press_back_again);
                }
            }
        });

        if (savedInstanceState != null && web.restoreState(savedInstanceState) != null) {
            return;
        }
        String target = urlFromIntent(getIntent());
        web.loadUrl(target != null ? target : START_URL);
    }

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(100);
        s.setUserAgentString(s.getUserAgentString() + " TBStockRadarApp/" + BuildConfig.VERSION_NAME);
        if (Build.VERSION.SDK_INT >= 33) s.setAlgorithmicDarkeningAllowed(false);
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true);

        CookieManager.getInstance().setAcceptCookie(true);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new AppBridge(this), "TBApp");
        web.setDownloadListener((url, ua, cd, mime, len) -> openExternal(Uri.parse(url)));

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                return handleNavigation(request.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                Uri u = Uri.parse(url);
                currentHost = u.getHost() == null ? "" : u.getHost();
                mainFrameFailed = false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                swipe.setRefreshing(false);
                progress.setVisibility(View.GONE);
                if (!mainFrameFailed) hideOffline();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    mainFrameFailed = true;
                    failedUrl = request.getUrl().toString();
                    showOffline(!isOnline());
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame() && response.getStatusCode() >= 500) {
                    mainFrameFailed = true;
                    failedUrl = request.getUrl().toString();
                    showOffline(false);
                }
            }

            @android.annotation.TargetApi(26)
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                ViewGroup parent = (ViewGroup) view.getParent();
                if (parent != null) parent.removeView(view);
                view.destroy();
                webDestroyed = true;
                recreate();
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress >= 100) {
                    progress.setVisibility(View.GONE);
                } else {
                    progress.setVisibility(View.VISIBLE);
                    progress.setProgress(newProgress);
                }
            }
        });
    }

    /** 앱 도메인은 앱 안에서, 그 밖의 링크는 Custom Tabs·외부 앱으로 엽니다. */
    private boolean handleNavigation(Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (("https".equals(scheme) || "http".equals(scheme))) {
            if (APP_HOST.equalsIgnoreCase(uri.getHost()) && "https".equals(scheme)) return false;
            openExternal(uri);
            return true;
        }
        if ("intent".equals(scheme)) {
            try {
                Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.setComponent(null);
                intent.setSelector(null);
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException e) {
                    String fallback = intent.getStringExtra("browser_fallback_url");
                    if (fallback != null && fallback.startsWith("https://")) openExternal(Uri.parse(fallback));
                    else toast(R.string.no_app_for_link);
                }
            } catch (URISyntaxException e) {
                toast(R.string.no_app_for_link);
            }
            return true;
        }
        if ("javascript".equals(scheme) || "file".equals(scheme) || "content".equals(scheme) || "data".equals(scheme)) {
            return true;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast(R.string.no_app_for_link);
        }
        return true;
    }

    void openExternal(Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!"https".equals(scheme) && !"http".equals(scheme)) return;
        try {
            CustomTabColorSchemeParams colors = new CustomTabColorSchemeParams.Builder()
                    .setToolbarColor(ContextCompat.getColor(this, R.color.brand_navy))
                    .setNavigationBarColor(ContextCompat.getColor(this, R.color.brand_bg))
                    .build();
            new CustomTabsIntent.Builder()
                    .setDefaultColorSchemeParams(colors)
                    .setShowTitle(true)
                    .setShareState(CustomTabsIntent.SHARE_STATE_ON)
                    .build()
                    .launchUrl(this, uri);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (ActivityNotFoundException e2) {
                toast(R.string.no_app_for_link);
            }
        }
    }

    /** 앱 링크·바로가기·알림에서 들어온 목적지 주소. 앱 도메인만 허용합니다. */
    private String urlFromIntent(Intent intent) {
        if (intent == null) return null;
        String path = intent.getStringExtra(EXTRA_PATH);
        if (path != null) {
            String safe = Notifier.safePath(path);
            if (safe != null) return BASE_URL + safe;
        }
        Uri data = intent.getData();
        if (data != null && "https".equalsIgnoreCase(data.getScheme()) && APP_HOST.equalsIgnoreCase(data.getHost())) {
            return data.toString();
        }
        return null;
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String target = urlFromIntent(intent);
        if (target != null) {
            // 같은 페이지의 다른 탭(#radar 등)도 확실히 열리도록 새로 불러옵니다.
            Uri u = Uri.parse(target);
            Uri forced = u.buildUpon().appendQueryParameter("app_nav", String.valueOf(System.currentTimeMillis())).build();
            hideOffline();
            web.loadUrl(forced.toString());
        }
    }

    AdManager ads() {
        return ads;
    }

    void toastText(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_SHORT).show());
    }

    /** 앱 도메인 페이지에만 window 이벤트를 보냅니다. detailJson은 앱이 만든 JSON입니다. */
    void dispatchWebEvent(String name, String detailJson) {
        runOnUiThread(() -> {
            if (webDestroyed || web == null || !isTrustedPage()) return;
            web.evaluateJavascript("window.dispatchEvent(new CustomEvent(" + JSONObject.quote(name)
                    + ",{detail:" + detailJson + "}));", null);
        });
    }

    boolean isTrustedPage() {
        return APP_HOST.equalsIgnoreCase(currentHost);
    }

    void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else if (!Notifier.enabled(this)) {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            try {
                startActivity(i);
            } catch (ActivityNotFoundException e) {
                toast(R.string.notif_denied);
            }
        } else {
            toast(R.string.notif_enabled);
        }
    }

    private void retry() {
        hideOffline();
        String url = failedUrl != null ? failedUrl : (web.getUrl() != null ? web.getUrl() : START_URL);
        failedUrl = null;
        web.loadUrl(url);
    }

    private void showOffline(boolean noNetwork) {
        offlineTitle.setText(noNetwork ? R.string.offline_title : R.string.error_title);
        offlineBody.setText(noNetwork ? R.string.offline_body : R.string.error_body);
        offline.setVisibility(View.VISIBLE);
        swipe.setRefreshing(false);
        progress.setVisibility(View.GONE);
    }

    private void hideOffline() {
        offline.setVisibility(View.GONE);
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        Network n = cm.getActiveNetwork();
        NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void toast(int res) {
        runOnUiThread(() -> Toast.makeText(this, res, Toast.LENGTH_SHORT).show());
    }

    @Override
    protected void onStart() {
        super.onStart();
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null && networkCallback == null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    runOnUiThread(() -> {
                        if (offline.getVisibility() == View.VISIBLE) retry();
                    });
                }
            };
            try {
                cm.registerDefaultNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) {
                networkCallback = null;
            }
        }
    }

    @Override
    protected void onStop() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null && networkCallback != null) {
            try {
                cm.unregisterNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) {
            }
            networkCallback = null;
        }
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!webDestroyed) web.onResume();
        if (ads != null) ads.onResume();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        if (!webDestroyed) web.onPause();
        if (ads != null) ads.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (!webDestroyed) web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (ads != null) ads.onDestroy();
        if (web != null && !webDestroyed) {
            web.stopLoading();
            web.removeJavascriptInterface("TBApp");
            web.destroy();
        }
        super.onDestroy();
    }
}
