package com.ginger.client.host;

import android.view.MotionEvent;

/**
 * Runs in a privileged (adb shell or root) process started through Shizuku.
 * It does the two things an unprivileged app cannot: start another app's activity on
 * our virtual display, and inject input events into that display.
 */
interface IHostService {
    /** Defined by Shizuku: called when the service should shut down. */
    void destroy() = 16777114;

    /** `am start -W -S --display N ...`. Returns the command output. [component] or [dataUri] may be empty. */
    String startOnDisplay(int displayId, String pkg, String component, String dataUri) = 1;

    oneway void injectMotion(in MotionEvent event, int displayId) = 2;

    oneway void injectKey(int keyCode, int action, int displayId) = 3;

    boolean isRunning(String pkg) = 4;

    void forceStop(String pkg) = 5;
}
