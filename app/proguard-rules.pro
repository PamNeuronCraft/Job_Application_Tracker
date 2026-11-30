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

# =========================================================
# WorkManager (Worker constructors)
# =========================================================
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# =========================================================
# General KMP safety nets
# =========================================================
-dontwarn kotlin.reflect.jvm.internal.**
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlin.Metadata
