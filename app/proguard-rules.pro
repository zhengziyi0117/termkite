# Keep JNI native bridge methods intact
-keep class io.github.zhengziyi0117.termkite.nativecore.RustBridge { *; }
-keep class io.github.zhengziyi0117.termkite.nativecore.** { *; }
-keep class io.github.zhengziyi0117.termkite.data.** { *; }

# Keep Tink / androidx.security.crypto cleanly without compile-only annotation warnings
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.crypto.tink.shaded.protobuf.**

# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.zhengziyi0117.termkite.**$$serializer { *; }
-keepclassmembers class io.github.zhengziyi0117.termkite.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.zhengziyi0117.termkite.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp / Coil 3 / IntelliJ Markdown optional JVM dependencies
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.**

# Rosemoe Sora Editor & JLaTeXMath
-keep class io.github.rosemoe.sora.** { *; }
-dontwarn io.github.rosemoe.sora.**
-keep class ru.noties.jlatexmath.** { *; }
-keep class org.scilab.forge.jlatexmath.** { *; }
-dontwarn ru.noties.jlatexmath.**
-dontwarn org.scilab.forge.jlatexmath.**
