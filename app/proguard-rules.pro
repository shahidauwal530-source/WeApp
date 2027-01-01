# Preserve line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin & Reflection (Moshi KotlinJsonAdapterFactory)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep class kotlin.Metadata { *; }
-keep class kotlin.reflect.** { *; }
-keep class com.squareup.moshi.** { *; }
-keep class com.example.data.** { *; }
-keep class com.example.data.remote.** { *; }
-keep class com.example.data.local.** { *; }

# Retrofit & OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# WebRTC JNI callbacks
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Firebase & Google Play Services
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# Room database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }

# Keep BuildConfig fields
-keep class com.example.BuildConfig { *; }
