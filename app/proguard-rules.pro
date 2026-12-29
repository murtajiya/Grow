# R8 / ProGuard optimization and narrow keep rules for Grow Android Equity Analysis App

-repackageclasses ''
-allowaccessmodification

-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault

# ---- Kotlin & Coroutines ----
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.reflect.**
-dontwarn kotlinx.coroutines.**

# ---- kotlinx.serialization (only @Serializable types & generated serializers) ----
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class *$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class * {
    *** Companion;
}
-keepclasseswithmembers @kotlinx.serialization.Serializable class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class kotlinx.serialization.SealedClassSerializer { *; }
-keep class kotlinx.serialization.PolymorphicSerializer { *; }
-keep class com.example.domain.model.ScreenerNode { *; }
-keep class com.example.domain.model.ScreenerNode$** { *; }
-keep class com.example.domain.model.Operand { *; }
-keep class com.example.domain.model.Operand$** { *; }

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

# ---- Moshi (strictly @JsonClass models and generated JsonAdapters) ----
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepnames class * extends com.squareup.moshi.JsonAdapter
-keepclassmembers class * extends com.squareup.moshi.JsonAdapter {
    public <init>(com.squareup.moshi.Moshi);
    public <init>(com.squareup.moshi.Moshi, java.lang.reflect.Type[]);
}
-keepclasseswithmembers class * {
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
}

# ---- Room Database, Entities & DAOs ----
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }

# ---- Firebase Firestore, Auth, AI Logic, App Check ----
-keep @com.google.firebase.firestore.IgnoreExtraProperties class * { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
}
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# ---- WebView JavaScript Interfaces (only classes exposing @JavascriptInterface) ----
-keepclasseswithmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ---- AndroidX WorkManager (worker constructors only) ----
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ---- AppWidget / RemoteViews & Foreground Service ----
-keep class android.widget.RemoteViews { *; }
-keep class com.example.widget.PortfolioHoldingsWidgetProvider { *; }
-keep class com.example.widget.PortfolioWidgetRemoteViewsService { *; }
-keep class com.example.widget.WidgetTickReceiver { *; }
-keep class com.example.widget.PortfolioWidgetRefreshWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.service.LiveMarketForegroundService { *; }
-keep class com.example.service.MarketBootAndUpdateReceiver { *; }

# ---- Gson (safe keep rules for transitive SDKs / reflection models) ----
-keepattributes *Annotation*
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-dontwarn com.google.gson.**

# ---- Strip debug Log.v / Log.d calls in release builds ----
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
