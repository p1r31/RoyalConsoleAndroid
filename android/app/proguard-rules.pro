# JS interface methods are called by name from the WebView.
-keepclassmembers class ir.royalland.console.WebBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class ir.royalland.console.NodeRuntime { *; }
