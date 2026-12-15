# Keep WebView JavascriptInterface methods intact under R8 minification
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

-keepclassmembers class com.example.browser.PulseJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Room entities & DAOs cleanly
-keep class * extends androidx.room.RoomDatabase
-dontwarn okhttp3.**
-dontwarn okio.**
