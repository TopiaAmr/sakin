# LiteRT-LM is called through JNI: keep its Kotlin API and anything native code looks up by name.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
# WorkManager (pulled in by a dependency) builds its Room database reflectively from the generated *_Impl class.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.** { *; }
