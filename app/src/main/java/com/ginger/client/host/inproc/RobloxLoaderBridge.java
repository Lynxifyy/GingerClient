package com.ginger.client.host.inproc;

/**
 * Loaded by the combined Ginger+Roblox class loader so JNI_OnLoad's FindClass
 * calls resolve Roblox classes, not Ginger's class loader.
 *
 * Keep this class free of Kotlin/AndroidX references: it is loaded with a
 * bootstrap parent by the guest class loader.
 */
public final class RobloxLoaderBridge {
    private RobloxLoaderBridge() {}

    public static void load(String path) {
        System.load(path);
    }
}
