# Keep native JNI entry points used by librunner_vt.so (ghostty.c).
-keep class com.wycstudios.runner.android.terminal.Ghostty {
    native <methods>;
}

# Keep kotlinx.serialization generated serializers and Companion entry points.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.wycstudios.runner.android.**$$serializer { *; }
-keepclassmembers class com.wycstudios.runner.android.** {
    *** Companion;
}
-keepclasseswithmembers class com.wycstudios.runner.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class * implements kotlinx.serialization.KSerializer {
    public static ** INSTANCE;
}

# BouncyCastle & OkHttp optional JVM references not present on Android.
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn javax.net.ssl.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn okio.**
