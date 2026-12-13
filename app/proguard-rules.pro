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
