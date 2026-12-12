# Source Music R8 rules
# Keep source line info for crash reports (Sentry), hide original file names.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Room entities / DAOs (generated code references them reflectively by name)
-keep class com.sourcemusic.app.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# WorkManager instantiates workers reflectively
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Domain models are parsed by hand from JSON; keep names stable for crash reports
-keep class com.sourcemusic.app.data.model.** { *; }

# OkHttp / Okio optional platform integrations
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tink (used by androidx.security-crypto)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
