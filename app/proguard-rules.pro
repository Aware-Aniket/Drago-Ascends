# Phase 0 placeholder ProGuard rules
-keepattributes *Annotation*, Signature
-keepclassmembers class * extends kotlinx.serialization.KSerializer { *; }

# Keep Vosk JNI/JNA wrappers for release builds
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
