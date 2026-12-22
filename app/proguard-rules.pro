# JNI is resolved by C++ symbol name (Java_com_ginger_client_...), so these three
# classes must keep their names. R8 renamed NativeMenu and StudioNative in the first
# signed build; the loader then failed to find the entry points and the native menu and
# Studio bridge were silently dead in release only.
-keep class com.ginger.client.NativeMenu { *; }
-keep class com.ginger.client.core.NativeBridge { *; }
-keep class com.ginger.client.studio.StudioNative { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# Embedded launch: the AIDL interface and the class Shizuku starts by name in another process.
-keep class com.ginger.client.host.** { *; }
-keep class rikka.shizuku.** { *; }

# Loaded by name from the combined Ginger+Roblox class loader.
-keep class com.ginger.client.host.inproc.RobloxLoaderBridge { *; }
-keep class com.ginger.client.host.inproc.RobloxGuestActivity { *; }
-keep class com.ginger.client.CrashActivity { *; }
