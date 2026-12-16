# Keep the JNI entry points; they are resolved by name from Kotlin.
-keep class com.ginger.client.core.NativeBridge { *; }
-keepclasseswithmembernames class * { native <methods>; }
