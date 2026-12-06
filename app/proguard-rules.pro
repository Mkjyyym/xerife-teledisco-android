# Xerife TeleDisco ProGuard/R8 rules

# --- TDLib (JNI + reflective JSON contract) -------------------------------
-keep class org.drinkless.tdlib.** { *; }
-keepclassmembers class org.drinkless.tdlib.** {
    native <methods>;
}
-dontwarn org.drinkless.tdlib.**

# TDLib is bound via JNI from libtdjson.so: the entry points must survive R8.
-keep class tech.xerife.teledisco.tdlib.TdJsonBridge { *; }

# --- kotlinx.serialization -------------------------------------------------
-keepclassmembers class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.internal.**

# --- Hilt / Room / WorkManager use bytecode-generated accessors ------------
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class androidx.room.** { *; }
-dontwarn androidx.room.paging.**

# --- Compose ----------------------------------------------------------------
-dontwarn androidx.compose.**

# --- Coroutines -------------------------------------------------------------
-dontwarn kotlinx.coroutines.debug.**

# Keep line numbers for crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
