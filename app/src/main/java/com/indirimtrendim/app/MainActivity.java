package com.indirimtrendim.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdLoader;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.nativead.MediaView;
import com.google.android.gms.ads.nativead.NativeAd;
import com.google.android.gms.ads.nativead.NativeAdOptions;
import com.google.android.gms.ads.nativead.NativeAdView;
import com.google.firebase.analytics.FirebaseAnalytics;
import com.onesignal.Continue;
import com.onesignal.OneSignal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    public static MainActivity instance;
    public static String TARGET_URL = null;

    private static final String DEFAULT_URL = "https://indirimtrendim.com";
    public WebView webView;
    private ProgressBar progressBar;
    private AdView adView;
    private FrameLayout adContainer;
    private NativeScrollPassThroughLayout nativeAdOverlay;

    // Resmi Canlı AdMob Reklam Birimi Kimlikleri
    private static final String BANNER_AD_UNIT_ID = "ca-app-pub-6369758923216272/7804476899";
    private static final String NATIVE_VITRIN_AD_UNIT_ID = "ca-app-pub-6369758923216272/9669761322";
    private static final String NATIVE_KATEGORI_AD_UNIT_ID = "ca-app-pub-6369758923216272/2969842796";
    private static final String NATIVE_FEED_AD_UNIT_ID = "ca-app-pub-6369758923216272/7043597984";

    private static class NativeSlotEntry {
        final String slotId;
        final String adUnitId;
        final boolean isGridCard;
        final int defaultCssHeight;
        NativeAd nativeAd;
        NativeAdView adView;
        boolean loading;
        boolean visibleInDom;
        float docLeftPx;
        float docTopPx;
        int widthPx;
        int heightPx;

        NativeSlotEntry(String slotId, String adUnitId, boolean isGridCard, int defaultCssHeight) {
            this.slotId = slotId;
            this.adUnitId = adUnitId;
            this.isGridCard = isGridCard;
            this.defaultCssHeight = defaultCssHeight;
        }
    }

    private final Map<String, NativeSlotEntry> nativeSlots = new LinkedHashMap<>();
    private boolean pageReady = false;
    private String currentPageUrl = "";
    private boolean deepFeedTriggered = false;
    private boolean overlayBlockedByPopup = false;
    private int overlayTopMarginPx = 0;
    private int overlayBottomMarginPx = 0;

    // Firebase Analytics (Google Analytics uygulama istatistikleri)
    private FirebaseAnalytics analytics;
    private String lastTrackedUrl = "";
    private long lastTrackedAt = 0L;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(
            this,
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        );
        super.onCreate(savedInstanceState);
        instance = this;

        setContentView(R.layout.activity_main);

        analytics = FirebaseAnalytics.getInstance(this);
        analytics.setAnalyticsCollectionEnabled(true);
        InstallHeartbeatWorker.sendPingAsync(this);

        webView = findViewById(R.id.webView);
        progressBar = findViewById(R.id.progressBar);
        adContainer = findViewById(R.id.adContainer);
        nativeAdOverlay = findViewById(R.id.nativeAdOverlay);
        if (nativeAdOverlay != null) {
            nativeAdOverlay.setTargetWebView(webView);
            float d = getResources().getDisplayMetrics().density;
            overlayTopMarginPx = Math.round(64f * d);
            overlayBottomMarginPx = Math.round(58f * d);
        }

        initNativeSlotDefinitions();

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mainRoot), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() |
                WindowInsetsCompat.Type.displayCutout()
            );
            v.setPadding(insets.left, 0, insets.right, insets.bottom);
            return windowInsets;
        });

        OneSignal.getNotifications().requestPermission(true, Continue.with(r -> {
            try {
                boolean granted = OneSignal.getNotifications().getPermission();
                if (analytics != null) analytics.setUserProperty("bildirim_izni", granted ? "acik" : "kapali");
            } catch (Exception ignored) {}
        }));

        setupWebView();

        // Sayfa açılış hızını hiç bekletmemek için AdMob SDK arka planda başlatılır
        MobileAds.initialize(this, initializationStatus -> {
            if (adContainer != null) {
                adContainer.post(this::loadBanner);
            }
            if (pageReady) {
                ensureNativeAdsLoaded();
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView != null && webView.canGoBack()) {
                    webView.goBack();
                } else {
                    setEnabled(false);
                    finish();
                }
            }
        });

        String openUrl = resolveTargetUrl(getIntent());
        trackOpenSource(getIntent(), openUrl);
        webView.loadUrl(openUrl);
    }

    private void initNativeSlotDefinitions() {
        nativeSlots.put("vitrin", new NativeSlotEntry("vitrin", NATIVE_VITRIN_AD_UNIT_ID, false, 156));
        nativeSlots.put("kategori", new NativeSlotEntry("kategori", NATIVE_KATEGORI_AD_UNIT_ID, false, 156));
        for (int i = 1; i <= 8; i++) {
            String key = "feed_" + i;
            nativeSlots.put(key, new NativeSlotEntry(key, NATIVE_FEED_AD_UNIT_ID, true, 292));
        }
    }

    // ===================== ANALYTICS YARDIMCILARI =====================

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String safeEventName(String name) {
        if (name == null) return "web_event";
        String n = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (n.isEmpty() || !Character.isLetter(n.charAt(0))) n = "e_" + n;
        return clip(n, 40);
    }

    private void logEventSafe(String name, Bundle params) {
        try {
            if (analytics != null) analytics.logEvent(safeEventName(name), params);
        } catch (Exception ignored) {}
    }

    private static String screenNameFor(Uri uri) {
        String path = uri.getPath() == null ? "/" : uri.getPath();
        if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (path.isEmpty() || path.equals("/") || path.equals("/firsatlar")) return "Ana Sayfa";
        if (path.startsWith("/kategori/")) return "Kategori: " + path.substring(10);
        if (path.startsWith("/magaza/")) return "Mağaza: " + path.substring(8);
        if (path.startsWith("/v/")) return "Ürün Detay";
        if (path.equals("/arsiv")) return "Arşiv";
        if (path.equals("/gizlilik") || path.equals("/kvkk")) return "Gizlilik Politikası";
        if (path.equals("/hakkimizda")) return "Hakkımızda";
        if (path.equals("/iletisim")) return "İletişim";
        if (path.equals("/kullanim-kosullari")) return "Kullanım Koşulları";
        return clip(path, 100);
    }

    private static String cleanTitle(String title) {
        if (title == null) return "";
        String t = title.trim();
        String[] suffixes = {" — İndirim Trendim", " - İndirim Trendim", " | İndirim Trendim", " – İndirim Trendim"};
        for (String s : suffixes) {
            if (t.endsWith(s)) { t = t.substring(0, t.length() - s.length()).trim(); break; }
        }
        return clip(t, 100);
    }

    private void trackScreen(WebView view, String url) {
        try {
            if (url == null || !url.contains("indirimtrendim.com")) return;
            long now = System.currentTimeMillis();
            if (url.equals(lastTrackedUrl) && (now - lastTrackedAt) < 2000) return;
            lastTrackedUrl = url;
            lastTrackedAt = now;

            Uri uri = Uri.parse(url);
            String path = uri.getPath() == null ? "/" : uri.getPath();
            String screenName = screenNameFor(uri);
            String title = view != null ? view.getTitle() : null;
            if (title != null && (title.startsWith("http") || title.contains("indirimtrendim.com/"))) title = null;

            String pageType = "diger";
            if (path.startsWith("/v/")) {
                pageType = "urun_detay";
                String clean = cleanTitle(title);
                if (!clean.isEmpty()) screenName = clean;
            } else if ("Ana Sayfa".equals(screenName)) pageType = "ana_sayfa";
            else if (path.startsWith("/kategori/")) pageType = "kategori";
            else if (path.startsWith("/magaza/")) pageType = "magaza";

            Bundle b = new Bundle();
            b.putString(FirebaseAnalytics.Param.SCREEN_NAME, clip(screenName, 100));
            b.putString(FirebaseAnalytics.Param.SCREEN_CLASS, "WebView");
            b.putString("sayfa_turu", pageType);
            b.putString("page_path", clip(path, 100));
            if (uri.getQuery() != null) b.putString("page_query", clip(uri.getQuery(), 100));
            if (title != null) b.putString("page_title", clip(title, 100));
            String utm = uri.getQueryParameter("utm_source");
            if (utm != null) b.putString("kaynak", clip(utm, 100));
            logEventSafe(FirebaseAnalytics.Event.SCREEN_VIEW, b);
        } catch (Exception ignored) {}
    }

    private void trackExternalLink(String url) {
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String target;
            String type;
            if (scheme.startsWith("whatsapp") || host.contains("whatsapp") || host.contains("wa.me")) { target = "whatsapp"; type = "sosyal"; }
            else if (scheme.startsWith("tg") || host.contains("t.me") || host.contains("telegram")) { target = "telegram"; type = "sosyal"; }
            else if (host.contains("instagram")) { target = "instagram"; type = "sosyal"; }
            else if (host.contains("amazon") || host.contains("amzn")) { target = "amazon"; type = "magaza"; }
            else if (host.contains("hepsiburada")) { target = "hepsiburada"; type = "magaza"; }
            else if (host.contains("n11")) { target = "n11"; type = "magaza"; }
            else if (host.contains("trendyol")) { target = "trendyol"; type = "magaza"; }
            else if (host.contains("play.google") || scheme.equals("market")) { target = "google_play"; type = "uygulama"; }
            else { target = host.isEmpty() ? scheme : host; type = "diger"; }

            Bundle b = new Bundle();
            b.putString("hedef", clip(target, 100));
            b.putString("link_turu", type);
            b.putString("link_domain", clip(host, 100));
            b.putString("kaynak_sayfa", clip(lastTrackedUrl.replace("https://indirimtrendim.com", ""), 100));
            logEventSafe(type.equals("magaza") ? "magazaya_git" : (type.equals("sosyal") ? "sosyal_tiklama" : "dis_link_tiklama"), b);
        } catch (Exception ignored) {}
    }

    private void trackOpenSource(Intent intent, String url) {
        try {
            String source = "normal";
            if (intent != null) {
                if (intent.hasExtra("onesignal_data") || intent.hasExtra("target_url")) source = "bildirim";
                else if (intent.getData() != null) source = "link";
            }
            if (!DEFAULT_URL.equals(url) && "normal".equals(source)) source = "bildirim";
            Bundle b = new Bundle();
            b.putString("acilis_kaynagi", source);
            b.putString("acilan_sayfa", clip(url.replace("https://indirimtrendim.com", ""), 100));
            logEventSafe("uygulama_acilis", b);
        } catch (Exception ignored) {}
    }

    private static Bundle jsonToBundle(String json) {
        Bundle b = new Bundle();
        if (json == null || json.trim().isEmpty()) return b;
        try {
            JSONObject o = new JSONObject(json);
            Iterator<String> keys = o.keys();
            int count = 0;
            while (keys.hasNext() && count < 25) {
                String k = keys.next();
                Object v = o.opt(k);
                String key = safeEventName(k);
                if (v instanceof Integer || v instanceof Long) b.putLong(key, ((Number) v).longValue());
                else if (v instanceof Number) b.putDouble(key, ((Number) v).doubleValue());
                else if (v instanceof Boolean) b.putString(key, String.valueOf(v));
                else if (v != null && v != JSONObject.NULL) b.putString(key, clip(String.valueOf(v), 100));
                count++;
            }
        } catch (Exception ignored) {}
        return b;
    }

    public void loadTargetUrl(String url) {
        if (url != null && !url.trim().isEmpty() && webView != null) {
            webView.loadUrl(url);
        }
    }

    private String resolveTargetUrl(Intent intent) {
        if (TARGET_URL != null && !TARGET_URL.trim().isEmpty()) {
            String url = TARGET_URL;
            TARGET_URL = null;
            return url;
        }
        if (intent != null) {
            if (intent.getData() != null) {
                return intent.getData().toString();
            }
            if (intent.hasExtra("target_url")) {
                String u = intent.getStringExtra("target_url");
                if (u != null && !u.trim().isEmpty()) return u;
            }
            if (intent.hasExtra("onesignal_data")) {
                try {
                    JSONObject obj = new JSONObject(intent.getStringExtra("onesignal_data"));
                    if (obj.has("custom")) {
                        JSONObject custom = new JSONObject(obj.getString("custom"));
                        if (custom.has("a")) {
                            JSONObject a = custom.getJSONObject("a");
                            if (a.has("url")) return a.getString("url");
                        }
                        if (custom.has("u")) return custom.getString("u");
                    }
                } catch (Exception ignored) {}
            }
        }
        return DEFAULT_URL;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        String appVersion = "1.1.8";
        try {
            appVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {}
        settings.setUserAgentString(settings.getUserAgentString() + " IndirimTrendimApp/" + appVersion);

        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setNeedInitialFocus(false);

        // 60fps sıfır gecikmeli kaydırma senkronizasyonu + aşağı indikçe ek 6'lı kartları yükleme
        final float scrollTriggerPx = 250f * getResources().getDisplayMetrics().density;
        webView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            updateNativePositions(scrollX, scrollY);
            if (!deepFeedTriggered && pageReady && scrollY > scrollTriggerPx) {
                deepFeedTriggered = true;
                ensureDeepFeedAdsLoaded();
            }
        });

        webView.addJavascriptInterface(new Object() {
            @android.webkit.JavascriptInterface
            public void logEvent(String name, String jsonParams) {
                logEventSafe(name, jsonToBundle(jsonParams));
            }

            @android.webkit.JavascriptInterface
            public void setUserProperty(String name, String value) {
                try {
                    if (analytics != null) analytics.setUserProperty(clip(safeEventName(name), 24), clip(value, 36));
                } catch (Exception ignored) {}
            }

            @android.webkit.JavascriptInterface
            public boolean hasAnalytics() {
                return true;
            }

            @android.webkit.JavascriptInterface
            public void updateNativeSlots(String payloadJson) {
                runOnUiThread(() -> handleNativeSlotsUpdate(payloadJson));
            }

            @android.webkit.JavascriptInterface
            public void shareApp(String text, String url) {
                try {
                    Intent sendIntent = new Intent();
                    sendIntent.setAction(Intent.ACTION_SEND);
                    sendIntent.putExtra(Intent.EXTRA_TEXT, text + (text.endsWith("\n") ? "" : " ") + url);
                    sendIntent.setType("text/plain");
                    Intent shareIntent = Intent.createChooser(sendIntent, "Uygulamayı Paylaş");
                    Bundle sb = new Bundle();
                    sb.putString(FirebaseAnalytics.Param.METHOD, "android_paylas");
                    sb.putString(FirebaseAnalytics.Param.CONTENT_TYPE, "uygulama");
                    logEventSafe(FirebaseAnalytics.Event.SHARE, sb);
                    shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(shareIntent);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }, "AndroidBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith("https://indirimtrendim.com") || url.startsWith("http://indirimtrendim.com")) {
                    return false;
                }
                trackExternalLink(url);
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(intent);
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                pageReady = false;
                hideAllNativeAdViews();
                progressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                progressBar.setVisibility(View.GONE);
                trackScreen(view, url);
                if (url != null && url.contains("indirimtrendim.com")) {
                    currentPageUrl = url;
                    deepFeedTriggered = false;
                    pageReady = true;
                    ensureNativeAdsLoaded();
                    reactivateLoadedSlotsInWebView();
                } else {
                    pageReady = false;
                    hideAllNativeAdViews();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                if (newProgress == 100) {
                    progressBar.setVisibility(View.GONE);
                }
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String target = resolveTargetUrl(intent);
        trackOpenSource(intent, target);
        loadTargetUrl(target);
    }

    // ===================== ADMOB YEREL GELİŞMİŞ (NATIVE ADVANCED) SİSTEMİ =====================

    private void hideAllNativeAdViews() {
        for (NativeSlotEntry entry : nativeSlots.values()) {
            entry.visibleInDom = false;
            if (entry.adView != null) {
                entry.adView.setVisibility(View.GONE);
            }
        }
    }

    private boolean isSlotAllowedOnCurrentPage(String slotId) {
        boolean isVitrinPage = currentPageUrl != null && currentPageUrl.contains("/v/");
        if ("vitrin".equals(slotId)) return isVitrinPage;
        if ("kategori".equals(slotId)) return !isVitrinPage;
        return true;
    }

    private void ensureNativeAdsLoaded() {
        boolean isVitrinPage = currentPageUrl != null && currentPageUrl.contains("/v/");
        String topSlot = isVitrinPage ? "vitrin" : "kategori";
        NativeSlotEntry topEntry = nativeSlots.get(topSlot);
        if (topEntry != null && topEntry.nativeAd == null && !topEntry.loading) {
            loadSingleNativeSlot(topEntry);
        }
        // İlk 3 adet 6'lı ürün arası kartı hemen arka planda yükle (6., 12., 18. ürünler)
        for (int i = 1; i <= 3; i++) {
            NativeSlotEntry fe = nativeSlots.get("feed_" + i);
            if (fe != null && fe.nativeAd == null && !fe.loading) {
                loadSingleNativeSlot(fe);
            }
        }
    }

    private void ensureDeepFeedAdsLoaded() {
        // Kullanıcı aşağı kaydırdığında kalan 6'lı aralık kartlarını (24..48. ürünler) yükle
        for (int i = 4; i <= 8; i++) {
            NativeSlotEntry fe = nativeSlots.get("feed_" + i);
            if (fe != null && fe.nativeAd == null && !fe.loading) {
                loadSingleNativeSlot(fe);
            }
        }
    }

    private void reactivateLoadedSlotsInWebView() {
        for (NativeSlotEntry entry : nativeSlots.values()) {
            if (entry.nativeAd != null && entry.adView != null && isSlotAllowedOnCurrentPage(entry.slotId)) {
                activateSlotInWebView(entry);
            }
        }
    }

    private void activateSlotInWebView(NativeSlotEntry entry) {
        if (webView == null || !pageReady || !isSlotAllowedOnCurrentPage(entry.slotId)) return;
        String js = "if(window.__activateNativeSlot){window.__activateNativeSlot('"
                + entry.slotId + "'," + entry.defaultCssHeight + ");}";
        webView.evaluateJavascript(js, null);
    }

    private void loadSingleNativeSlot(final NativeSlotEntry entry) {
        entry.loading = true;
        AdLoader adLoader = new AdLoader.Builder(this, entry.adUnitId)
                .forNativeAd(nativeAd -> {
                    entry.loading = false;
                    if (isDestroyed() || isFinishing()) {
                        nativeAd.destroy();
                        return;
                    }
                    if (entry.nativeAd != null) {
                        entry.nativeAd.destroy();
                    }
                    entry.nativeAd = nativeAd;
                    bindNativeAdEntry(entry, nativeAd);
                    if (pageReady) {
                        activateSlotInWebView(entry);
                    }
                })
                .withAdListener(new AdListener() {
                    @Override
                    public void onAdFailedToLoad(LoadAdError adError) {
                        entry.loading = false;
                        if (webView != null) {
                            webView.evaluateJavascript(
                                    "if(window.__hideNativeSlot){window.__hideNativeSlot('" + entry.slotId + "');}",
                                    null
                            );
                        }
                    }
                })
                .withNativeAdOptions(new NativeAdOptions.Builder()
                        .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT)
                        .build())
                .build();

        adLoader.loadAd(new AdRequest.Builder().build());
    }

    private void bindNativeAdEntry(NativeSlotEntry entry, NativeAd nativeAd) {
        if (nativeAdOverlay == null) return;
        if (entry.adView != null) {
            nativeAdOverlay.removeView(entry.adView);
        }
        int layoutRes = entry.isGridCard ? R.layout.native_ad_grid_card : R.layout.native_ad_horizontal;
        NativeAdView adView = (NativeAdView) LayoutInflater.from(this).inflate(layoutRes, nativeAdOverlay, false);

        MediaView mediaView = adView.findViewById(R.id.ad_media);
        TextView headlineView = adView.findViewById(R.id.ad_headline);
        TextView bodyView = adView.findViewById(R.id.ad_body);
        TextView ctaView = adView.findViewById(R.id.ad_call_to_action);
        ImageView iconView = adView.findViewById(R.id.ad_app_icon);
        TextView advertiserView = adView.findViewById(R.id.ad_advertiser);

        adView.setMediaView(mediaView);
        adView.setHeadlineView(headlineView);
        adView.setBodyView(bodyView);
        adView.setCallToActionView(ctaView);
        adView.setIconView(iconView);
        adView.setAdvertiserView(advertiserView);

        if (mediaView != null && nativeAd.getMediaContent() != null) {
            mediaView.setMediaContent(nativeAd.getMediaContent());
        }
        if (headlineView != null) {
            headlineView.setText(nativeAd.getHeadline());
        }
        if (bodyView != null) {
            if (nativeAd.getBody() != null && !nativeAd.getBody().trim().isEmpty()) {
                bodyView.setText(nativeAd.getBody());
                bodyView.setVisibility(View.VISIBLE);
            } else {
                bodyView.setVisibility(View.INVISIBLE);
            }
        }
        if (ctaView != null) {
            if (nativeAd.getCallToAction() != null && !nativeAd.getCallToAction().trim().isEmpty()) {
                ctaView.setText(nativeAd.getCallToAction());
                ctaView.setVisibility(View.VISIBLE);
            } else {
                ctaView.setVisibility(View.GONE);
            }
        }
        if (iconView != null) {
            if (nativeAd.getIcon() != null && nativeAd.getIcon().getDrawable() != null) {
                iconView.setImageDrawable(nativeAd.getIcon().getDrawable());
                iconView.setVisibility(View.VISIBLE);
            } else {
                iconView.setVisibility(View.GONE);
            }
        }
        if (advertiserView != null) {
            if (nativeAd.getAdvertiser() != null && !nativeAd.getAdvertiser().trim().isEmpty()) {
                advertiserView.setText(nativeAd.getAdvertiser());
                advertiserView.setVisibility(View.VISIBLE);
            } else {
                advertiserView.setVisibility(View.GONE);
            }
        }

        adView.setNativeAd(nativeAd);
        adView.setVisibility(View.GONE);
        entry.adView = adView;
        nativeAdOverlay.addView(adView, new FrameLayout.LayoutParams(1, 1));
    }

    private void handleNativeSlotsUpdate(String payloadJson) {
        if (payloadJson == null || webView == null || nativeAdOverlay == null) return;
        try {
            JSONObject obj = new JSONObject(payloadJson);
            double vw = obj.optDouble("viewportWidth", 360.0);
            double topSafeCss = Math.max(62.0, obj.optDouble("topSafeCss", 64.0));
            double rawBottomCss = obj.optDouble("bottomSafeCss", 58.0);
            double bottomSafeCss = (vw < 640.0) ? Math.max(58.0, rawBottomCss) : rawBottomCss;
            overlayBlockedByPopup = obj.optBoolean("overlayHidden", false);

            float scale = (vw > 0 && webView.getWidth() > 0)
                    ? ((float) webView.getWidth() / (float) vw)
                    : getResources().getDisplayMetrics().density;

            int newTopMargin = Math.max(0, Math.round((float) topSafeCss * scale));
            int newBottomMargin = Math.max(0, Math.round((float) bottomSafeCss * scale));
            if (newTopMargin != overlayTopMarginPx || newBottomMargin != overlayBottomMarginPx) {
                overlayTopMarginPx = newTopMargin;
                overlayBottomMarginPx = newBottomMargin;
                RelativeLayout.LayoutParams rlp = (RelativeLayout.LayoutParams) nativeAdOverlay.getLayoutParams();
                rlp.topMargin = overlayTopMarginPx;
                rlp.bottomMargin = overlayBottomMarginPx;
                nativeAdOverlay.setLayoutParams(rlp);
            }

            JSONArray arr = obj.optJSONArray("slots");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject s = arr.getJSONObject(i);
                    String id = s.optString("id", "");
                    NativeSlotEntry entry = nativeSlots.get(id);
                    if (entry == null) continue;

                    boolean vis = s.optBoolean("visible", false);
                    int wPx = Math.round((float) s.optDouble("width", 0.0) * scale);
                    int hPx = Math.round((float) s.optDouble("height", 0.0) * scale);
                    entry.docLeftPx = (float) s.optDouble("docLeft", 0.0) * scale;
                    entry.docTopPx = (float) s.optDouble("docTop", 0.0) * scale;
                    entry.visibleInDom = vis && wPx > 40 && hPx > 40;

                    if (entry.adView != null && entry.visibleInDom) {
                        if (entry.widthPx != wPx || entry.heightPx != hPx) {
                            entry.widthPx = wPx;
                            entry.heightPx = hPx;
                            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wPx, hPx);
                            entry.adView.setLayoutParams(lp);
                        }
                    }
                }
            }
            updateNativePositions(webView.getScrollX(), webView.getScrollY());
        } catch (Exception ignored) {}
    }

    private void updateNativePositions(int scrollX, int scrollY) {
        if (nativeAdOverlay == null) return;
        int overlayH = nativeAdOverlay.getHeight();
        if (overlayH <= 0 && webView != null) {
            overlayH = webView.getHeight() - overlayTopMarginPx - overlayBottomMarginPx;
        }
        for (NativeSlotEntry entry : nativeSlots.values()) {
            if (entry.adView == null) continue;
            if (!pageReady || overlayBlockedByPopup || !entry.visibleInDom || entry.widthPx <= 0 || entry.heightPx <= 0) {
                if (entry.adView.getVisibility() != View.GONE) {
                    entry.adView.setVisibility(View.GONE);
                }
                continue;
            }
            float localX = entry.docLeftPx - scrollX;
            float localY = entry.docTopPx - scrollY - overlayTopMarginPx;

            if (localY + entry.heightPx < -20 || (overlayH > 0 && localY > overlayH + 20)) {
                if (entry.adView.getVisibility() != View.GONE) {
                    entry.adView.setVisibility(View.GONE);
                }
            } else {
                if (entry.adView.getVisibility() != View.VISIBLE) {
                    entry.adView.setVisibility(View.VISIBLE);
                }
                entry.adView.setTranslationX(localX);
                entry.adView.setTranslationY(localY);
            }
        }
    }

    // ===================== ADMOB SABİT TAM GENİŞLİK ALT BANNER (AÇILMAYAN) =====================

    private AdSize getFullWidthAdaptiveAdSize() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float widthPx = dm.widthPixels;
        if (adContainer != null && adContainer.getWidth() > widthPx) {
            widthPx = adContainer.getWidth();
        }
        int adWidthDp = Math.max(320, (int) Math.ceil(widthPx / dm.density));
        return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, adWidthDp);
    }

    private void loadBanner() {
        try {
            if (adContainer == null) return;
            if (adView != null) {
                adContainer.removeView(adView);
                adView.destroy();
            }
            adView = new AdView(this);
            adView.setAdUnitId(BANNER_AD_UNIT_ID);
            adView.setAdSize(getFullWidthAdaptiveAdSize());
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
            );
            adContainer.addView(adView, lp);

            AdRequest adRequest = new AdRequest.Builder().build();
            adView.loadAd(adRequest);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        if (adView != null) adView.pause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adView != null) adView.resume();
    }

    @Override
    protected void onDestroy() {
        if (adView != null) {
            adView.destroy();
        }
        for (NativeSlotEntry entry : nativeSlots.values()) {
            if (entry.nativeAd != null) {
                entry.nativeAd.destroy();
                entry.nativeAd = null;
            }
        }
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }
}
