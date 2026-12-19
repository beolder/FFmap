# Keep the JavaScript bridge methods used by the bundled Leaflet map.
-keepclassmembers class com.ffmap.app.ui.MapBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# OkHttp / Kotlin metadata warnings are harmless; keep platform classes.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
