-keepattributes *Annotation*, InnerClasses, Signature, SourceFile, LineNumberTable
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
-keepclassmembers enum com.sinodrill.app.core.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}
-keep class com.sinodrill.app.core.model.BackupBookmarkSerializer { *; }
-keepclassmembers class com.sinodrill.app.core.model.** { *; }
-keep class com.sinodrill.app.ui.navigation.SinoDrillRoute** { *; }
-keep class com.sinodrill.app.data.db.** { *; }
