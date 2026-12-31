-dontobfuscate
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

-keep class com.zmusic.mobile.MainActivity { *; }
-keep class com.zmusic.mobile.model.** { *; }
-keep class com.zmusic.mobile.perf.** { *; }
-keep class com.zmusic.mobile.player.** { *; }
-keep class com.zmusic.mobile.network.** { *; }
-keep class com.zmusic.mobile.widget.ZMusicWidgetProvider { *; }

-keepclassmembers class * extends android.webkit.WebViewClient { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

-keep class androidx.media3.** { *; }
-keep class androidx.profileinstaller.** { *; }
-keep class androidx.startup.** { *; }
-keep class kotlinx.coroutines.** { *; }

-dontwarn org.json.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn androidx.media3.**
