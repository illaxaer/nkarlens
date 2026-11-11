# Armper v1 does not enable minification yet. Keep this file for release builds.

# JNI entry points are resolved by name from libarmper_translator.so.
-keep class dev.armper.translate.JniNativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
