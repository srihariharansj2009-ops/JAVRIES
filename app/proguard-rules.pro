# Preserve Firestore DTOs and Room entities for release/R8 builds
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.DocumentId *;
    @com.google.firebase.firestore.ServerTimestamp *;
}
-keep class com.example.data.cloud.** { *; }
-keep class com.example.data.local.** { *; }
-keep class com.example.data.ai.JavriesAiDecision { *; }
