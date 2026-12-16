# Intendgram ships unminified for now (isMinifyEnabled = false), so this file is
# only here to keep the release build type honest if shrinking is ever turned on.

# The page talks to the host through the injected bridge; its methods are called
# reflectively by the WebView, so they must survive any future shrinking pass.
-keepclassmembers class dev.intendgram.web.WebBridge {
    @android.webkit.JavascriptInterface <methods>;
}
