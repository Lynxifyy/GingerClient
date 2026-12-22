package com.ginger.client.host.inproc

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Best-effort C5/C6 host.
 *
 * C5 creates Roblox's activity object with Roblox's dex, resources and
 * Application, then attaches it to the token of [RobloxGuestActivity] so the
 * system accepts its window. C6 probes the first real frame from a SurfaceView
 * or TextureView the target creates.
 *
 * No root, no Shizuku, no ptrace, no memory patching. This is an activity host,
 * not an anti-cheat bypass.
 */
@SuppressLint("PrivateApi", "DiscouragedApi")
class RobloxGuest(
    private val host: RobloxGuestActivity,
    private val pkg: RobloxPackage,
    private val prepared: PreparedLibraries,
    private val onStep: (String) -> Unit,
    private val onGate: (String, String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var application: Application? = null
    private var target: Activity? = null
    private var targetDecor: View? = null
    private val frameProbeStarted = AtomicBoolean(false)
    private var savedProcessName: Any? = null
    private var savedBoundProcess: Any? = null
    private var savedBoundAppInfo: Any? = null
    private var boundApplication: Any? = null
    private var embedded = false

    fun attach(placeId: Long?) {
        if (Build.VERSION.SDK_INT >= 28) {
            // Prefix-matching "Landroid/app/ActivityThread;" does NOT cover the inner class
            // ActivityThread$AppBindData (processName/appInfo), so the identity swap silently
            // did nothing. Exempt everything; this is a debug host.
            runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }
                .onFailure { onStep("C5: hidden-API exemption failed (${it.summary()})") }
        }
        onStep("C5: reusing the loaded Roblox class loader")
        // The loader that ran JNI_OnLoad must be the loader that defines Roblox's
        // Java classes; a second DexClassLoader produces duplicate classes and
        // the native registrations point at the first copy.
        val loader = prepared.loader ?: error("C3 did not create the combined Roblox class loader")
        val resources = guestStep("building Roblox resources") { RobloxResources.create(host, pkg) }
        onStep("C5: resources ${resources.source}")
        val stringProbe = runCatching { resources.resources.getString(0x7f1200b2) }.getOrNull()
        onStep("C5: string 0x7f1200b2 ${if (stringProbe != null) "resolved" else "missing"}")
        val kotlin = runCatching { Class.forName("kotlin.text.StringsKt", false, loader) }.getOrNull()
        onStep("C5: Kotlin stdlib ${if (kotlin != null) "resolved" else "not resolved"}")
        val guestContext = RobloxContext(host, loader, resources.resources, resources.appInfo)
        val assetsDir = guestContext.getDir("assets", Context.MODE_PRIVATE)
        val shaderPack = assetsDir.resolve("shaders/shaders_glsles3.pack")
        onStep("C5: app assets $assetsDir shader=${shaderPack.canRead()} (${shaderPack.length()} bytes)")
        onStep("C5: presenting Roblox package identity")
        presentPackageIdentity(resources.appInfo)
        val instr = guestStep("reading Instrumentation") { instrumentation() }
        val appClass = listOf(
            "com.roblox.client.RobloxApplication",
            "com.roblox.client.startup.RobloxApplication",
        ).firstNotNullOfOrNull { name -> runCatching { Class.forName(name, false, loader) }.getOrNull() }
            ?.asSubclass(Application::class.java)
            ?: Application::class.java
        onStep("C3: mapping native dependencies")
        val deps = RobloxNativeLoader.mapDependencies(prepared) { onStep(it) }
        onGate("C3", "C3 passed: ${deps.mapped.size} helper libraries mapped; GameActivity loads libroblox.so")
        onStep("C5: creating Roblox Application")
        val app = guestStep("RobloxApplication.attach") { instr.newApplication(loader, appClass.name, guestContext) }
        application = app
        guestContext.application = app
        guestStep("RobloxApplication.onCreate") { app.onCreate() }
        onStep("C5: instantiating ${pkg.gameActivity ?: "game activity"}")
        val activityName = pkg.gameActivity ?: pkg.launcherActivity ?: error("Roblox has no game activity")
        val info = guestStep("reading ActivityInfo") { activityInfo(activityName, resources.appInfo) }
        describeActivity(activityName, loader, info, resources.resources)
        val intent = RobloxProtocol.guestIntent(placeId, activityName).apply {
            if (placeId != null) {
                putExtra("placeId", placeId)
                putExtra("com.roblox.client.startup.PlaceId", placeId)
            }
        }
        if (placeId != null) {
            onStep("C5: preparing the join link for place $placeId")
            val preparedLink = RobloxProtocol.prepare(loader, intent) { onStep(it) }
            onStep(if (preparedLink) "Join link ready for place $placeId" else "C5: join link could not be prepared")
        }
        val activity = guestStep("Instrumentation.newActivity($activityName)") { instr.newActivity(loader, activityName, intent) }
        val token = host.window.attributes.token ?: Binder()
        guestStep("Activity.attach") { attachActivity(activity, guestContext, instr, token, app, intent, info) }
        target = activity
        ensureActivityResources(activity, guestContext, resources.resources)
        // ActivityThread.performLaunchActivity calls setTheme() right after attach and
        // before onCreate. Without it the activity runs on the default theme, and any
        // AppCompat/Material base class throws "You need to use a Theme.AppCompat theme"
        // from inside onCreate. That exception reaches us wrapped in an
        // InvocationTargetException whose message is null, i.e. "C5 failed: null".
        val themeRes = info.themeResource
        if (themeRes != 0) activity.setTheme(themeRes)
        onStep("C5: theme 0x${Integer.toHexString(themeRes)} applied")
        onGate("C5", "attached $activityName")
        onStep("C5: GameActivity onCreate (loads libroblox.so)")
        guestStep("$activityName.onCreate") { drive(activity, "performCreate", "onCreate") }
        onStep("C5: onStart/onResume")
        guestStep("$activityName.onStart") { drive(activity, "performStart", "onStart") }
        if (placeId != null) {
            val forwarded = RobloxProtocol.consumeIfPending(loader) { onStep(it) }
            onStep(if (forwarded) "Place link forwarded to Roblox" else "Place link handed to Roblox's own onStart")
        }
        guestStep("$activityName.onResume") { drive(activity, "performResume", "onResume") }
        val decor = activity.window?.decorView
        if (decor == null) {
            onGate("C6", "failed: target activity created no window")
            return
        }
        targetDecor = decor
        val lp = activity.window.attributes
        lp.width = WindowManager.LayoutParams.MATCH_PARENT
        lp.height = WindowManager.LayoutParams.MATCH_PARENT
        lp.token = token
        lp.packageName = RobloxPackage.PACKAGE
        showDecor(activity, decor, lp)
        probeFrame(decor)
    }

    /**
     * ContextThemeWrapper caches its own Resources. Some Android releases do not
     * adopt the Context passed to Activity.attach, leaving the activity reading
     * Ginger's resource table. Roblox then fails on its own string ids even though
     * its theme id resolved in the guest Resources. Pin the activity to the guest
     * table explicitly.
     */
    private fun ensureActivityResources(activity: Activity, context: Context, target: Resources) {
        val current = runCatching { activity.resources }.getOrNull()
        onStep("C5: activity resources ${if (current === target) "Roblox" else "host"}")
        if (current === target) return
        runCatching {
            val method = android.view.ContextThemeWrapper::class.java
                .getDeclaredMethod("attachBaseContext", Context::class.java)
            method.isAccessible = true
            method.invoke(activity, context)
        }
        runCatching {
            val field = android.view.ContextThemeWrapper::class.java.getDeclaredField("mResources")
            field.isAccessible = true
            field.set(activity, target)
        }
        val repaired = runCatching { activity.resources }.getOrNull()
        onStep("C5: activity resources repaired to ${if (repaired === target) "Roblox" else "host (still wrong)"}")
    }

    /** Log what the activity is going to run on, so a theme/superclass mismatch is visible before onCreate. */
    private fun describeActivity(name: String, loader: ClassLoader, info: ActivityInfo, res: android.content.res.Resources) {
        runCatching {
            val chain = mutableListOf<String>()
            var c: Class<*>? = Class.forName(name, false, loader)
            while (c != null && chain.size < 8) { chain += c.name.substringAfterLast('.'); c = c.superclass }
            onStep("C5: class chain ${chain.joinToString(" > ")}")
            if (chain.any { it.contains("AppCompat") }) onStep("C5: AppCompat base class: theme must be an AppCompat theme")
        }
        val themeRes = info.themeResource
        val themeName = runCatching { res.getResourceName(themeRes) }.getOrNull()
        onStep("C5: activity theme ${if (themeRes == 0) "NONE (0)" else "0x${Integer.toHexString(themeRes)} ${themeName ?: "(unresolvable in guest resources)"}"}")
    }

    /**
     * Put the target's decor on screen. Preferred path is a real window on the host's
     * token. Two application windows on one token are rejected on some builds
     * (BadTokenException), so fall back to embedding the decor view inside the host's
     * content view, which needs no window at all.
     */
    private fun showDecor(activity: Activity, decor: View, lp: WindowManager.LayoutParams) {
        val viaWindow = runCatching { activity.windowManager.addView(decor, lp) }
        if (viaWindow.isSuccess) {
            onGate("C5", "window attached to ${activity.javaClass.name}")
            return
        }
        onStep("C5: addView refused (${viaWindow.exceptionOrNull()?.summary()}); embedding decor in host view")
        (decor.parent as? ViewGroup)?.removeView(decor)
        val root = host.findViewById<ViewGroup>(android.R.id.content)
        if (root == null) {
            onGate("C6", "failed: no host content view to embed ${activity.javaClass.simpleName}")
            return
        }
        decor.visibility = View.VISIBLE
        root.addView(decor, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        embedded = true
        onGate("C5", "decor embedded in host view (no second window)")
    }

    /**
     * Roblox's Java layer reads ActivityThread.currentProcessName() and the
     * bound ApplicationInfo. Present its own package to those reads; this does
     * not modify the APK, signature, or integrity response.
     */
    private fun presentPackageIdentity(appInfo: android.content.pm.ApplicationInfo) {
        val atClass = runCatching { Class.forName("android.app.ActivityThread") }.getOrNull() ?: return
        val at = runCatching { atClass.getMethod("currentActivityThread").invoke(null) }.getOrNull() ?: return
        // The field name changes between releases and is absent on some Android
        // builds. The guest process is already named com.roblox.client, so a
        // missing field is not fatal; still update the bound ApplicationInfo.
        runCatching {
            val processField = atClass.getDeclaredField("sCurrentProcessName").apply { isAccessible = true }
            savedProcessName = processField.get(null)
            processField.set(null, RobloxPackage.PACKAGE)
        }
        runCatching {
            val bindField = atClass.getDeclaredField("mBoundApplication").apply { isAccessible = true }
            val bind = bindField.get(at) ?: return@runCatching
            boundApplication = bind
            val name = bind.javaClass.getDeclaredField("processName").apply { isAccessible = true }
            savedBoundProcess = name.get(bind)
            name.set(bind, RobloxPackage.PACKAGE)
            val info = bind.javaClass.getDeclaredField("appInfo").apply { isAccessible = true }
            savedBoundAppInfo = info.get(bind)
            info.set(bind, appInfo)
        }.onFailure { onStep("C5: bound app identity not changed (${it.message})") }
    }

    private fun restorePackageIdentity() {
        runCatching {
            val atClass = Class.forName("android.app.ActivityThread")
            val at = atClass.getMethod("currentActivityThread").invoke(null)
            runCatching {
                val processField = atClass.getDeclaredField("sCurrentProcessName").apply { isAccessible = true }
                processField.set(null, savedProcessName)
            }
            val bind = boundApplication ?: return@runCatching
            val name = bind.javaClass.getDeclaredField("processName").apply { isAccessible = true }
            name.set(bind, savedBoundProcess)
            val info = bind.javaClass.getDeclaredField("appInfo").apply { isAccessible = true }
            info.set(bind, savedBoundAppInfo)
        }
        savedProcessName = null
        savedBoundProcess = null
        savedBoundAppInfo = null
        boundApplication = null
    }

    private fun instrumentation(): Instrumentation {
        val atClass = Class.forName("android.app.ActivityThread")
        val at = atClass.getMethod("currentActivityThread").invoke(null)
        val field = atClass.getDeclaredField("mInstrumentation").apply { isAccessible = true }
        return field.get(at) as Instrumentation
    }

    private fun activityInfo(name: String, appInfo: android.content.pm.ApplicationInfo): ActivityInfo {
        val pm = host.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 33) {
            PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        } else {
            null
        }
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getActivityInfo(ComponentName(RobloxPackage.PACKAGE, name), flags!!)
        } else {
            @Suppress("DEPRECATION")
            pm.getActivityInfo(ComponentName(RobloxPackage.PACKAGE, name), PackageManager.GET_META_DATA)
        }
        info.applicationInfo = appInfo
        if (info.theme == 0) info.theme = appInfo.theme
        return info
    }

    /**
     * Activity.attach is hidden. The parameter list changes across releases, so
     * map by type and position instead of pinning one signature.
     */
    private fun attachActivity(
        activity: Activity,
        context: Context,
        instr: Instrumentation,
        token: IBinder,
        app: Application,
        intent: Intent,
        info: ActivityInfo,
    ) {
        val atClass = Class.forName("android.app.ActivityThread")
        val at = atClass.getMethod("currentActivityThread").invoke(null)
        val method = Activity::class.java.declaredMethods
            .filter { it.name == "attach" }
            .maxByOrNull { it.parameterCount }
            ?: error("Activity.attach is unavailable")
        method.isAccessible = true
        var binderSeen = 0
        val args = method.parameterTypes.map { type ->
            when {
                type == Application::class.java -> app
                type == Activity::class.java -> null
                type == Intent::class.java -> intent
                type == ActivityInfo::class.java -> info
                type == CharSequence::class.java -> "Roblox"
                type == Configuration::class.java -> Configuration(host.resources.configuration)
                type == Window::class.java -> null
                type.name == "android.app.ActivityThread" -> at
                type == Instrumentation::class.java -> instr
                type == IBinder::class.java -> if (binderSeen++ == 0) token else null
                type == Int::class.javaPrimitiveType -> 0
                type == Boolean::class.javaPrimitiveType -> false
                type == String::class.java -> null
                type == Any::class.java -> null
                type.name.contains("IVoiceInteractor") -> null
                type.name.contains("ActivityConfigCallback") -> null
                type == List::class.java -> null
                Context::class.java.isAssignableFrom(type) -> context
                else -> null
            }
        }.toTypedArray()
        method.invoke(activity, *args)
    }

    private fun probeFrame(root: View) {
        if (!frameProbeStarted.compareAndSet(false, true)) return
        var attempts = 0
        fun tick() {
            attempts++
            val surface = findSurface(root)
            val texture = findTexture(root)
            if (surface?.holder?.surface?.isValid == true) {
                val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                runCatching {
                    PixelCopy.request(surface, bitmap, { result ->
                        if (result == PixelCopy.SUCCESS) {
                            onGate("C6", "frame captured from target SurfaceView")
                        } else if (attempts < 20) {
                            main.postDelayed({ tick() }, 500)
                        } else {
                            onGate("C6", "pending: PixelCopy result=$result")
                        }
                    }, main)
                }.onFailure { onGate("C6", "pending: ${it.message}") }
                return
            }
            if (texture?.isAvailable == true) {
                val bitmap = runCatching { texture.bitmap }.getOrNull()
                if (bitmap != null) {
                    onGate("C6", "frame captured from target TextureView")
                    return
                }
            }
            if (attempts < 20) {
                main.postDelayed({ tick() }, 500)
            } else {
                onGate("C6", "pending: no target SurfaceView/TextureView")
            }
        }
        main.postDelayed({ tick() }, 300)
    }

    private fun findSurface(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findSurface(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun findTexture(view: View): TextureView? {
        if (view is TextureView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findTexture(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    /**
     * Drive the activity the way ActivityThread does: through Activity.performCreate /
     * performStart / performResume. Those dispatch ActivityLifecycleCallbacks to the
     * Roblox Application (its native layer registers one), restore state, and
     * dispatch fragments. Calling onCreate() directly skipped all of that. Falls
     * back to the bare callback if the hidden method is missing on this release.
     */
    private fun drive(activity: Activity, performName: String, callbackName: String) {
        val method = Activity::class.java.declaredMethods
            .filter { it.name == performName }
            .minByOrNull { it.parameterCount }
        if (method == null) {
            onStep("C5: Activity.$performName unavailable, calling $callbackName directly")
            lifecycle(activity, callbackName, *(if (callbackName == "onCreate") arrayOf<Any?>(null) else emptyArray<Any?>()))
            return
        }
        method.isAccessible = true
        val args = method.parameterTypes.map { type ->
            when (type) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                String::class.java -> "ginger"
                else -> null
            }
        }.toTypedArray()
        method.invoke(activity, *args)
    }

    private fun lifecycle(activity: Activity, name: String, vararg args: Any?) {
        val types = args.map { arg ->
            when (arg) {
                null -> android.os.Bundle::class.java
                else -> arg.javaClass
            }
        }.toTypedArray()
        val method = Activity::class.java.getDeclaredMethod(name, *types).apply { isAccessible = true }
        method.invoke(activity, *args)
    }

    /** The hosted activity's decor, for host overlays such as the mod button. */
    fun decorView(): View? = targetDecor

    fun pause() {
        runCatching { target?.let { lifecycle(it, "onPause") } }
    }

    fun resume() {
        runCatching { target?.let { lifecycle(it, "onResume") } }
    }

    /** Real cross-view blur of the hosted Roblox decor (API 31+); no screenshot copy needed. */
    fun setBlur(radiusPx: Float) {
        if (Build.VERSION.SDK_INT < 31) return
        val decor = targetDecor ?: return
        runCatching {
            decor.setRenderEffect(
                if (radiusPx <= 0f) null
                else RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP),
            )
        }
    }

    fun stop() {
        runCatching { target?.let { lifecycle(it, "onStop") } }
    }

    fun destroy() {
        runCatching {
            targetDecor?.let { decor ->
                if (embedded) (decor.parent as? ViewGroup)?.removeView(decor)
                else target?.windowManager?.removeView(decor)
            }
        }
        embedded = false
        runCatching {
            target?.let {
                lifecycle(it, "onPause")
                lifecycle(it, "onStop")
                lifecycle(it, "onDestroy")
            }
        }
        runCatching { application?.onTerminate() }
        restorePackageIdentity()
        target = null
        targetDecor = null
        application = null
    }
}
