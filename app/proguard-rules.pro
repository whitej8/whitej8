# MediaPipe Tasks ships native entry points reached only by reflection.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.mediapipe.framework.** { *; }

# ML Kit model descriptors.
-keep class com.google.mlkit.** { *; }

# Room's generated implementations are looked up by name from the abstract class.
-keep class com.dosed.data.db.** { *; }

-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
