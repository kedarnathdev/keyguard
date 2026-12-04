# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in Android SDK tools.

# Keep keyboard related classes
-keep public class * extends android.inputmethodservice.InputMethodService

# Keep all native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Room database
-keep class com.keyguard.keyboard.data.entity.** { *; }
-keep class com.keyguard.keyboard.data.dao.** { *; }
-keep class com.keyguard.keyboard.data.KeyGuardDatabase { *; }

# Kotlinx coroutines
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Keep data classes
-keep class com.keyguard.keyboard.keyboard.KeyGuardKeyboard$Key { *; }

# Optimization settings
-optimizationpasses 5
-dontusemixedcaseclassnames
-dontskipnonpubliclibraryclasses
-verbose

# Optimization passes
-optimizations !code/simplification/arithmetic,!field/*,!class/merging/*,!code/allocation/variable
