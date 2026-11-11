# Nkarlens v1 does not enable minification yet. Keep this file for release builds.

# JNI entry points are resolved by name from libnkarlens_translator.so.
-keep class dev.nkarlens.translate.JniNativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
