# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# v2.0 Phase A slice 2 (R8): minimal keep rules — only what the codebase needs.
# No Moshi/Gson/kotlinx-serialization, no Class.forName, no WebView JS
# interface, no Parcelable in the app, so no rules for those. Firebase,
# CameraX and OkHttp ship their own consumer ProGuard rules.
# Room ships its own consumer rules too, but keep the app's entities/DAOs/DB
# explicitly: the generated *_Impl classes are committed as source and Room
# instantiates entities/DAOs reflectively.
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Enums are restored by name from JSON/DB strings via valueOf()
# (JsonProjectExporter, ProjectWithAssets, KitchenEditorViewModel), so their
# constant names must survive obfuscation.
-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep line numbers for readable crash stack traces (no source file names).
-keepattributes SourceFile,LineNumberTable
