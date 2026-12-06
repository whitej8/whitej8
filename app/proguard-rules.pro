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

# Optional classes the libraries reference but never ship, which stop the release build dead.
#
# PDFBox calls a JPEG 2000 decoder that is a separate artifact and is not used: prescription
# exports are text. MediaPipe references two profiling protos that only its own debug tooling
# builds. AutoValue drags in the annotation-processing API, which exists at compile time and
# never on a phone. None of them is reachable at runtime, so the warning is suppressed rather
# than the class kept.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.google.mediapipe.proto.CalculatorProfileProto$CalculatorProfile
-dontwarn com.google.mediapipe.proto.GraphTemplateProto$CalculatorGraphTemplate
-dontwarn javax.lang.model.**
-dontwarn autovalue.shaded.**
-dontwarn com.google.auto.value.**
