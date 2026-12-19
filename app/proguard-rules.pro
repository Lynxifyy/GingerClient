# Keep the JNI entry points; they are resolved by name from Kotlin.
-keep class com.ginger.client.core.NativeBridge { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Embedded launch: the AIDL interface and the class Shizuku starts by name in another process.
-keep class com.ginger.client.host.** { *; }
-keep class rikka.shizuku.** { *; }

# Loaded by name from the combined Ginger+Roblox class loader.
-keep class com.ginger.client.host.inproc.RobloxLoaderBridge { *; }
-keep class com.ginger.client.host.inproc.RobloxGuestActivity { *; }
-keep class com.ginger.client.CrashActivity { *; }
