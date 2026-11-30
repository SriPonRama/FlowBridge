# FlowBridge Wear OS R8 / ProGuard rules

# Preserve generic signatures, annotations, and inner classes needed by Kotlinx Serialization.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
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

-keep,includedescriptorclasses class com.flowbridge.shared.** { *; }

# Wear OS Data Layer listener service
-keep class com.flowbridge.companion.wear.communication.WatchWearListenerService { *; }
