-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keepattributes *Annotation*, Signature
-keepclassmembers class * extends androidx.room.RoomDatabase {
    void <init>();
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
