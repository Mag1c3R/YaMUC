# The mod service page calls these through addJavascriptInterface.
-keepclassmembers class io.github.mag1c3r.ymuc.client.** { @android.webkit.JavascriptInterface <methods>; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# LiteRT (YAMNet for the automix) reaches its Java classes from native code.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
