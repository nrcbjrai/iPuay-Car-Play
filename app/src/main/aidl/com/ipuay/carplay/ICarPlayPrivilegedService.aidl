package com.ipuay.carplay;

import android.view.Surface;

interface ICarPlayPrivilegedService {
    void destroy() = 16777114;

    boolean launchComponent(String packageName, String className, int displayId) = 1;
    boolean launchPackage(String packageName, int displayId) = 2;
    void injectMotionEvent(int displayId, int action, float x, float y, long downTime, long eventTime) = 3;
    void injectKeyEvent(int displayId, int keyCode) = 4;
    int createVirtualDisplay(in Surface surface, int width, int height, int dpi) = 5;
    void releaseVirtualDisplay() = 6;
}
