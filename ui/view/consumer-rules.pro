# ClearKit View (:clearkit-view) consumer ProGuard / R8 rules
-keepclassmembers enum io.github.wzgrx.clearkit.view.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
# 保留运行时反射探测与跨进程窗口接口所依赖的 Android 平台成员
-dontwarn android.view.accessibility.AccessibilityNodeInfo
-dontwarn android.window.OnBackAnimationCallback
-dontwarn android.window.OnBackInvokedCallback
-dontwarn android.window.OnBackInvokedDispatcher
-dontwarn android.window.BackEvent
