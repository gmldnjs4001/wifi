# WebView JavascriptInterface entry points must remain available.
-keepclassmembers class com.wifimasterpro.app.MainActivity$NativeWifiBridge {
    public *;
}
