# Preserve WebView JavascriptInterface methods (AndroidBridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*,JavascriptInterface

# Suppress optional library warnings while letting R8 optimize & obfuscate
-dontwarn com.onesignal.**
-dontwarn com.google.android.gms.ads.**
