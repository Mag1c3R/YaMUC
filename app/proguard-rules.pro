# The mod service page calls these through addJavascriptInterface.
-keepclassmembers class io.github.mag1c3r.ymuc.client.** { @android.webkit.JavascriptInterface <methods>; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
