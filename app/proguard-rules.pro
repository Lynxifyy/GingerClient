# Keep the JNI entry points; they are resolved by name from Kotlin.
-keep class com.ginger.client.core.NativeBridge { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Embedded launch: the AIDL interface and the class Shizuku starts by name in another process.
-keep class com.ginger.client.host.** { *; }
-keep class rikka.shizuku.** { *; }
