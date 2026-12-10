-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keep @kotlinx.serialization.Serializable class com.sinodrill.app.** { *; }
-keepclassmembers class com.sinodrill.app.**$Companion {
    *** serializer(...);
}
-keepclasseswithmembers class com.sinodrill.app.**$$serializer {
    *;
}
-keepclassmembers class com.sinodrill.app.core.model.** { *; }
-keep class com.sinodrill.app.ui.navigation.SinoDrillRoute** { *; }
