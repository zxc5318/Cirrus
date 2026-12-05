# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.cloudy.android.model.**$$serializer { *; }
-keepclassmembers class com.cloudy.android.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.cloudy.android.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# gomobile uses JNI/reflection to reach these generated bindings.
-keep class com.cloudy.gocore.** { *; }
-keep class go.** { *; }
-dontwarn com.cloudy.gocore.**
-dontwarn go.**

# Preserve serialized models, generated serializers and companion discovery.
-keepattributes Signature, EnclosingMethod
-keep class com.cloudy.android.model.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class ** {
    @kotlinx.serialization.Serializable *;
    kotlinx.serialization.KSerializer serializer(...);
}

# Media service and codec/session integrations use platform entry points.
-keep class androidx.media3.** { *; }
-keep class com.cloudy.android.player.CloudyPlaybackService { *; }

# Preserve image/network integrations and optional TLS provider references.
-keep class coil.** { *; }
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
