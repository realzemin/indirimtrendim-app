# Preserve WebView JavascriptInterface methods (AndroidBridge) and custom layout
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*,JavascriptInterface
-keep class com.indirimtrendim.app.NativeScrollPassThroughLayout { *; }

# Suppress optional library warnings while letting R8 optimize & obfuscate
-dontwarn com.onesignal.**
-dontwarn com.google.android.gms.ads.**
