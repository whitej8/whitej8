# MediaPipe Tasks ships native entry points reached only by reflection.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.mediapipe.framework.** { *; }

# ML Kit barcode model descriptors.
-keep class com.google.mlkit.** { *; }

# Room generated implementations are referenced by name.
-keep class com.pillcheck.data.local.** { *; }

# Firestore maps documents onto these by field name.
-keepclassmembers class com.pillcheck.data.remote.** { *; }

-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
