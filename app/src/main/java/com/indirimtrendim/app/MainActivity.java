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
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.onesignal.OneSignal;
import com.onesignal.Continue;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {

    public static MainActivity instance;
    public static String TARGET_URL = null;

    private static final String DEFAULT_URL = "https://indirimtrendim.com";
    public WebView webView;
    private ProgressBar progressBar;
    private AdView adView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instance = this;

        // Uçtan uca (Full Bleed) tam şeffaf durum çubuğu: Web sitesi krem arka planı saatin arkasına kadar pürüzsüz uzanır
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);

        setContentView(R.layout.activity_main);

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

        // Durum çubuğu ikonlarını koyu (siyah) yapıyoruz (açık zemin üzerinde net okunsun)
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
            .setAppearanceLightStatusBars(true);

        // Bildirim İzni İsteme (Android 13+)
        OneSignal.getNotifications().requestPermission(true, Continue.with(r -> {}));

        // Google AdMob SDK Başlatma ve Alt Banner Yükleme
        MobileAds.initialize(this, initializationStatus -> {});
        adView = findViewById(R.id.adView);
        if (adView != null) {
            AdRequest adRequest = new AdRequest.Builder().build();
            adView.loadAd(adRequest);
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
        webView.loadUrl(openUrl);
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
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setUserAgentString(settings.getUserAgentString() + " IndirimTrendimApp/1.0");

        // Dokunma ve Tıklama Hızı Optimizasyonu (300ms gecikmeyi sıfırlar, Chrome gibi doğrudan tepki verir):
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setNeedInitialFocus(false);

        // Web iÃ§inden yerel Android PaylaÅŸÄ±m Intent'i tetikleme kÃ¶prÃ¼sÃ¼:
        webView.addJavascriptInterface(new Object() {
            @android.webkit.JavascriptInterface
            public void shareApp(String text, String url) {
                try {
                    Intent sendIntent = new Intent();
                    sendIntent.setAction(Intent.ACTION_SEND);
                    sendIntent.putExtra(Intent.EXTRA_TEXT, text + (text.endsWith("\n") ? "" : " ") + url);
                    sendIntent.setType("text/plain");
                    Intent shareIntent = Intent.createChooser(sendIntent, "UygulamayÄ± PaylaÅŸ");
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
        loadTargetUrl(target);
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
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }
}
