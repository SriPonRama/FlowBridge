# FlowBridge Android Companion R8 / ProGuard rules

# Preserve generic signatures, annotations, and inner classes needed by Retrofit and Kotlinx Serialization.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Kotlinx Serialization DTOs, NavKey routes, and shared models
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keepattributes *Annotation*

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <1>$serializer {
    <fields>;
    <methods>;
}

-keep,includedescriptorclasses class com.flowbridge.companion.auth.** { *; }
-keep,includedescriptorclasses class com.flowbridge.companion.network.** { *; }
-keep,includedescriptorclasses class com.flowbridge.companion.navigation.AuthDestination** { *; }
-keep,includedescriptorclasses class com.flowbridge.companion.navigation.FlowBridgeDestination** { *; }
-keep,includedescriptorclasses class com.flowbridge.shared.** { *; }

# Retrofit service interfaces
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep interface com.flowbridge.companion.auth.AuthApi { *; }
-keep interface com.flowbridge.companion.network.SpeechBackendApi { *; }

# Android services & Wear OS Data Layer entry points
-keep class com.flowbridge.companion.service.FlowBridgeNotificationListenerService { *; }
-keep class com.flowbridge.companion.communication.PhoneWearListenerService { *; }

# Optional JVM TLS/security providers referenced by OkHttp
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**
