# =========================================================
# Kotlinx Serialization
# =========================================================
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod

-keep,includedescriptorclasses class com.pamneuroncraft.jobapplicationtracker.**$$serializer { *; }
-keepclassmembers class com.pamneuroncraft.jobapplicationtracker.** {
    *** Companion;
}
-keepclasseswithmembers class com.pamneuroncraft.jobapplicationtracker.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keepclassmembers class ** {
    @kotlinx.serialization.Serializable *;
    <fields>;
}
-keep class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**

# =========================================================
# Room (KMP / Room 2.8.x)
# =========================================================
-keep class **_Impl { *; }
-dontwarn androidx.room.paging.**
-dontwarn androidx.room.**

# =========================================================
# GitLive Firebase KMP Wrappers
# =========================================================
-keep class dev.gitlive.firebase.** { *; }
-keepclassmembers class dev.gitlive.firebase.** { *; }
# GitLive 3.0.0 internal pipeline helper references Kotlin Companion types that do not exist on Android's Java Firestore SDK
-dontwarn com.google.firebase.firestore.Blob$Companion
-dontwarn com.google.firebase.firestore.VectorValue$Companion

# =========================================================
# WorkManager (Worker constructors)
# =========================================================
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# =========================================================
# Google API Client & Gmail API (reflection via @Key)
# =========================================================
-keepattributes Signature,RuntimeVisibleAnnotations,AnnotationDefault
-keep class com.google.api.services.gmail.model.** { *; }
-keepclassmembers class * {
    @com.google.api.client.util.Key <fields>;
}
-keep class com.google.api.client.json.** { *; }
-dontwarn com.google.api.client.**
-dontwarn com.google.auth.**
-dontwarn org.apache.http.**

# =========================================================
# General KMP safety nets
# =========================================================
-dontwarn kotlin.reflect.jvm.internal.**
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlin.Metadata
