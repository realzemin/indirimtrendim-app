package com.indirimtrendim.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;

import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;
import android.widget.FrameLayout;
import android.util.DisplayMetrics;
import java.util.UUID;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.onesignal.OneSignal;
import com.onesignal.Continue;
import org.json.JSONObject;

import com.google.firebase.analytics.FirebaseAnalytics;

import java.util.Iterator;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    public static MainActivity instance;
    public static String TARGET_URL = null;

    private static final String DEFAULT_URL = "https://indirimtrendim.com";
    public WebView webView;
    private ProgressBar progressBar;
    private AdView adView;
    private FrameLayout adContainer;
    private static final String BANNER_AD_UNIT_ID = "ca-app-pub-6369758923216272/7804476899";
    // Daralan (collapsible) büyük banner en fazla bu aralıkta bir istenir
    private static final long COLLAPSIBLE_MIN_INTERVAL_MS = 5 * 60 * 1000L;
    private long lastCollapsibleRequestAt = 0L;
    private long lastPausedAt = 0L;

    // Firebase Analytics (Google Analytics uygulama istatistikleri)
    private FirebaseAnalytics analytics;
    private String lastTrackedUrl = "";
    private long lastTrackedAt = 0L;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Android 15/16 modern Edge-to-Edge (desteği sonlandırılmış setStatusBarColor olmadan)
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

        webView = findViewById(R.id.webView);
        progressBar = findViewById(R.id.progressBar);

        // Android 15/16 Edge-to-Edge Güvenli Alanı:
        // Üst = 0: Web sitesinin rengi saatin arkasına kadar kesintisiz uzanır (Full Bleed)
        // Alt = insets.bottom: Alt menü butonları telefonun Home/Back tuşlarının üstünde tertemiz durur
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mainRoot), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() |
                WindowInsetsCompat.Type.displayCutout()
            );
            v.setPadding(insets.left, 0, insets.right, insets.bottom);
            return windowInsets;
        });

        // Bildirim İzni İsteme (Android 13+) + Analytics: kullanıcının bildirim izni durumu
        OneSignal.getNotifications().requestPermission(true, Continue.with(r -> {
            try {
                boolean granted = OneSignal.getNotifications().getPermission();
                if (analytics != null) analytics.setUserProperty("bildirim_izni", granted ? "acik" : "kapali");
            } catch (Exception ignored) {}
        }));

        // Google AdMob SDK Başlatma ve Alt Banner (Uyarlanabilir + Daralan) Yükleme
        MobileAds.initialize(this, initializationStatus -> {});
        adContainer = findViewById(R.id.adContainer);
        if (adContainer != null) {
            adContainer.post(() -> loadBanner(true));
        }

        setupWebView();

        // Geri tuşu yönetimi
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

        // Açılış URL'i çözümleme (Bildirim tıklaması, deep link veya ana sayfa)
        String openUrl = resolveTargetUrl(getIntent());
        trackOpenSource(getIntent(), openUrl);
        webView.loadUrl(openUrl);
    }

    // ===================== ANALYTICS YARDIMCILARI =====================

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** GA4 kurallarına uygun olay adı: harf ile başlar, sadece a-z 0-9 _ , en fazla 40 karakter */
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

    /** URL yolundan okunabilir ekran adı üretir (Analytics > Sayfalar ve ekranlar raporu için) */
    private static String screenNameFor(Uri uri) {
        String path = uri.getPath() == null ? "/" : uri.getPath();
        if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (path.isEmpty() || path.equals("/") || path.equals("/firsatlar")) return "Ana Sayfa";
        if (path.startsWith("/kategori/")) return "Kategori: " + path.substring(10);
        if (path.startsWith("/magaza/")) return "Mağaza: " + path.substring(8);
        if (path.startsWith("/v/")) return "Ürün Detay"; // trackScreen() bunu ürün adıyla değiştirir
        if (path.equals("/arsiv")) return "Arşiv";
        if (path.equals("/gizlilik") || path.equals("/kvkk")) return "Gizlilik Politikası";
        if (path.equals("/hakkimizda")) return "Hakkımızda";
        if (path.equals("/iletisim")) return "İletişim";
        if (path.equals("/kullanim-kosullari")) return "Kullanım Koşulları";
        return clip(path, 100);
    }

    /** Sayfa başlığından site adı ekini temizler: "Ürün (100 TL) — İndirim Trendim" -> "Ürün (100 TL)" */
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
            if (url.equals(lastTrackedUrl) && (now - lastTrackedAt) < 2000) return; // çift kaydı engelle
            lastTrackedUrl = url;
            lastTrackedAt = now;

            Uri uri = Uri.parse(url);
            String path = uri.getPath() == null ? "/" : uri.getPath();
            String screenName = screenNameFor(uri);
            String title = view != null ? view.getTitle() : null;
            if (title != null && (title.startsWith("http") || title.contains("indirimtrendim.com/"))) title = null;

            // Ürün sayfaları: web sitesindeki gibi ürünün tam adıyla görünsün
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

    /** Dış bağlantı tıklamaları: mağaza (Amazon, Hepsiburada, N11...) ve sosyal medya */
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

    /** Uygulamanın nereden açıldığını kaydeder (bildirim, link, normal açılış) */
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

    /** Web sitesinden gelen JSON parametrelerini Bundle'a çevirir */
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
        // Güvenlik: HTTPS sayfada güvensiz (http) betik yüklenmesin; görseller uyumluluk modunda yüklenmeye devam eder
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        // Gerçek uygulama sürümü User-Agent'a eklenir (site eski sürümlere güncelleme uyarısı gösterebilsin)
        String appVersion = "1.0";
        try {
            appVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {}
        settings.setUserAgentString(settings.getUserAgentString() + " IndirimTrendimApp/" + appVersion);

        // Dokunma ve Tıklama Hızı Optimizasyonu (300ms gecikmeyi sıfırlar, Chrome gibi doğrudan tepki verir):
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setNeedInitialFocus(false);

        // Web içinden yerel Android Paylaşım Intent'i ve Analytics olayları köprüsü:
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
                // Sitenin kendi linkleri uygulama içinde kalsın
                if (url.startsWith("https://indirimtrendim.com") || url.startsWith("http://indirimtrendim.com")) {
                    return false;
                }
                // Harici linkler (WhatsApp, Telegram, Mağaza linkleri) dış uygulamada açılsın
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
                progressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                progressBar.setVisibility(View.GONE);
                trackScreen(view, url);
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

    // ===================== ADMOB BANNER (Uyarlanabilir + Daralan) =====================

    /** Ekran genişliğine göre uyarlanabilir (anchored adaptive) banner boyutu */
    private AdSize getAdaptiveAdSize() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float widthPx = (adContainer != null && adContainer.getWidth() > 0) ? adContainer.getWidth() : dm.widthPixels;
        int adWidthDp = (int) (widthPx / dm.density);
        return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, adWidthDp);
    }

    /**
     * Alt bannerı yükler. collapsible=true ise ilk gösterimde büyük açılıp
     * kullanıcı ✕'e basınca normal uyarlanabilir banner boyutuna küçülür (daralan banner).
     */
    private void loadBanner(boolean collapsible) {
        try {
            if (adContainer == null) return;
            if (adView != null) {
                adContainer.removeView(adView);
                adView.destroy();
            }
            adView = new AdView(this);
            adView.setAdUnitId(BANNER_AD_UNIT_ID);
            adView.setAdSize(getAdaptiveAdSize());
            adContainer.addView(adView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

            AdRequest.Builder builder = new AdRequest.Builder();
            long now = System.currentTimeMillis();
            if (collapsible && (now - lastCollapsibleRequestAt) >= COLLAPSIBLE_MIN_INTERVAL_MS) {
                Bundle extras = new Bundle();
                extras.putString("collapsible", "bottom");
                extras.putString("collapsible_request_id", UUID.randomUUID().toString());
                builder.addNetworkExtrasBundle(com.google.ads.mediation.admob.AdMobAdapter.class, extras);
                lastCollapsibleRequestAt = now;
            }
            adView.loadAd(builder.build());
        } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        lastPausedAt = System.currentTimeMillis();
        if (adView != null) adView.pause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adView != null) adView.resume();
        // Uygulamaya en az 5 dk sonra dönüldüyse yeni (daralan) banner iste
        if (lastPausedAt > 0 && (System.currentTimeMillis() - lastPausedAt) >= COLLAPSIBLE_MIN_INTERVAL_MS) {
            loadBanner(true);
        }
    }

    @Override
    protected void onDestroy() {
        if (adView != null) {
            adView.destroy();
        }
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }
}
