# Keep generic signatures & inner class metadata for Injekt / Kotlinx Serialization / Aniyomi extensions
-keepattributes Signature,InnerClasses,EnclosingMethod

# Keep all @JavascriptInterface classes and methods intact under R8
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.obitoabyss.reanimex.web.ReAnimeWebController$DebugJsBridge { *; }
-keep class com.obitoabyss.reanimex.web.ReAnimeWebController$NativeAppBridge { *; }

# Keep AndroidX WebKit boundary interfaces used via reflection
-keep class org.chromium.support_lib_boundary.** { *; }
-keep class androidx.webkit.** { *; }

# Keep libmpv JNI wrapper & native callbacks intact under R8
-keep class dev.jdtech.mpv.** { *; }
-dontwarn dev.jdtech.mpv.**

# Keep Aniyomi extensions-lib v12-v17 host ABI & runtime libraries intact under R8
-keep class eu.kanade.tachiyomi.** { *; }
-keep class uy.kohesive.injekt.** { *; }
-keep class fi.iki.elonen.** { *; }
-keep class okhttp3.** { *; }
-keep class org.jsoup.** { *; }
-keep class rx.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class androidx.preference.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class okio.** { *; }

-dontwarn eu.kanade.tachiyomi.**
-dontwarn uy.kohesive.injekt.**
-dontwarn fi.iki.elonen.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn rx.**
-dontwarn kotlin.**
-dontwarn kotlinx.**
