# Source Music R8 rules
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Domain models: keep names stable for crash reports
-keep class com.sourcemusic.app.model.** { *; }

# The embedded YouTube IFrame Player calls these from JavaScript
-keepclassmembers class com.sourcemusic.app.ui.YouTubeHost$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}

# OkHttp / Okio optional platform integrations
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tink (used by androidx.security-crypto)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
