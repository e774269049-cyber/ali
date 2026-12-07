# ProGuard / R8 rules for MakhazenElias

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization
-keepattributes *Annotation*
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keepclassmembers class **$$serializer {
    *;
}

# Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# JXL (xls reader)
-dontwarn jxl.**
-keep class jxl.** { *; }

# OkHttp & Security Crypto
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.google.crypto.tink.**

# Google Code Scanner & Play Services Auth
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
