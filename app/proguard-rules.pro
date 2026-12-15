# R8 / ProGuard optimization and keep rules for Grow Android Equity Analysis App

-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault

# ---- Kotlin & Coroutines ----
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.reflect.**
-dontwarn kotlinx.coroutines.**

# ---- kotlinx.serialization (Navigation routes, DataStore/Widget snapshots, Local models) ----
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- Retrofit 2 & OkHttp 4 ----
-keepattributes Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**

# ---- Moshi (Kotlin reflection & generated JsonAdapters) ----
-keepclasseswithmembers class * {
    @com.squareup.moshi.* <methods>;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class com.example.data.remote.** { *; }
-keep class com.example.data.network.** { *; }

# ---- Room Database & Entities ----
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep class com.example.data.local.**Entity* { *; }

# ---- Firebase Firestore, Auth, AI Logic, App Check ----
-keepattributes Signature
-keep class com.example.data.firebase.** { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
}
-keep @com.google.firebase.firestore.IgnoreExtraProperties class * { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# ---- WebView JavaScript Interfaces (Chartink Atlas & Screener bridges) ----
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.example.chartink.** { *; }

# ---- AndroidX WorkManager, Glance AppWidgets & Services ----
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.widget.** { *; }
-keep class com.example.service.** { *; }
-keep class com.example.notifications.** { *; }

# ---- PDFBox Android (Portfolio PDF import) ----
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.apache.commons.**
-dontwarn org.bouncycastle.**

# ---- Strip debug Log.v / Log.d calls in release builds ----
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
