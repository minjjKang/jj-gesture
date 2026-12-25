package io.github.minjj.oho;
interface IInputBridge {
    int execute(int keyCode) = 0;
    int configureEdgeMode(IBinder owner, int limitDp, boolean suppressBack) = 2;
    boolean releaseEdgeMode(IBinder owner) = 3;
    int switchToPreviousApp(int displayId) = 5;
    int rotateDisplay(int displayId, int rotation) = 6;
    int setQuickToolsToggle(int toggleId, boolean enabled) = 7;
    boolean setQuickToolsSoundMode(int mode) = 9;
    int executeAfterWindowChange(int keyCode) = 10;
    boolean setTemporaryBrightness(int displayId, int value) = 11;
    boolean commitBrightness(int displayId, int value) = 12;
    int switchToPreviousAppExcluding(int displayId, in String[] excludedPackages) = 13;
    void destroy() = 16777114;
}
