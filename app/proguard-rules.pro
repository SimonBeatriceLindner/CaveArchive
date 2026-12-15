# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep Line Numbers for easier debugging of crashes in production
-keepattributes SourceFile,LineNumberTable

# --- Gson / JSON ---
# Keep classes used for JSON serialization/deserialization
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }

# --- Guava ---
-dontwarn com.google.common.**

-dontwarn javax.annotation.**
-dontwarn javax.inject.**
-dontwarn sun.misc.Unsafe

# Missing classes from Apache HttpClient dependencies (not on Android)
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn org.apache.http.**

# --- MSAL & Azure Identity ---
-dontwarn com.google.crypto.tink.subtle.**
-dontwarn com.microsoft.device.display.**
-dontwarn com.microsoft.identity.**
-keep class com.microsoft.identity.** { *; }
-keep class com.microsoft.identity.client.** { *; }
-keep class com.microsoft.identity.common.** { *; }

# --- Microsoft Graph & Kiota & Reactor ---
-dontwarn io.micrometer.context.**
-dontwarn reactor.blockhound.integration.**
-dontwarn reactor.core.publisher.**
-dontwarn reactor.util.context.**
-dontwarn com.microsoft.graph.**
-dontwarn com.microsoft.kiota.**

# --- Apache Commons Net ---
-dontwarn org.apache.commons.net.**
-keep class org.apache.commons.net.** { *; }

# --- ZXing & Barcode Scanner ---
-dontwarn com.google.zxing.**
-keep class com.google.zxing.** { *; }
-dontwarn com.journeyapps.barcodescanner.**
-keep class com.journeyapps.barcodescanner.** { *; }

# --- ViewModels ---
-keep class com.cavearchive.app.MainViewModel { *; }
-keep class * extends androidx.lifecycle.AndroidViewModel {
    <init>(...);
}
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# --- WorkManager Workers ---
-keep class * extends androidx.work.ListenableWorker {
    <init>(...);
}
-keep class com.cavearchive.app.DownloadWorker { *; }
-keep class com.cavearchive.app.UploadWorker { *; }

# --- Room & WorkManager Keep Rules (R8 Full Mode Fix) ---
-keep class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>(...);
}
-keep class androidx.work.impl.** { *; }
-dontwarn androidx.work.impl.**
