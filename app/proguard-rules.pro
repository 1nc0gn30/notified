-keep class app.held.data.db.** { *; }
-keep class app.held.service.** { *; }
-keep class app.held.widget.** { *; }
-keep class app.held.ai.** { *; }
-keep class app.held.HeldApp { *; }
-keep class app.held.MainActivity { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
-dontwarn javax.crypto.**
-keep class androidx.work.** { *; }

# LiteRT-LM on-device Gemma engine + Kotlin reflection @Tool / @ToolParam preservation
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, Signature, InnerClasses, EnclosingMethod, *Annotation*
-keep class kotlin.Metadata { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keep class * implements com.google.ai.edge.litertlm.ToolSet { *; }
-keepclassmembers class * implements com.google.ai.edge.litertlm.ToolSet {
    @com.google.ai.edge.litertlm.Tool <methods>;
}
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.ai.edge.litert.**
-dontwarn org.slf4j.**
