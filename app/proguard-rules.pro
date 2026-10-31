# JavaScript bridge methods are called by name from the web page
-keepattributes JavascriptInterface
-keepclassmembers class com.thebestinsight.stockradar.AppBridge {
    @android.webkit.JavascriptInterface <methods>;
}
