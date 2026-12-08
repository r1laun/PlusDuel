# PlusDuel R8 / ProGuard rules

-keep class com.plusduel.mobile.engine.** { *; }
-keep class com.plusduel.mobile.data.** { *; }
-keep class com.plusduel.mobile.network.** { *; }

# Socket.IO / Engine.IO / OkHttp3
-dontwarn io.socket.**
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class io.socket.** { *; }

# Org.JSON
-keep class org.json.** { *; }

# Google Mobile Ads
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.ads.**
