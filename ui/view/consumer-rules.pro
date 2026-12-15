# ClearKit View (:clearkit-view) consumer ProGuard / R8 rules (v2.8.0，CK28-11 逐项审计)
# 1. 保留公开枚举的反射查找方法，防止宿主或配置序列化按名称解析枚举失败
-keepclassmembers enum io.github.wzgrx.clearkit.view.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
# 2. 仅对按 Build.VERSION.SDK_INT >= 33/34 严格门控的高版本平台返回类型声明 dontwarn，
#    兼容使用较低 compileSdk 消费本 AAR 的下游项目；绝不添加宽泛 -dontwarn android.** / -ignorewarnings。
-dontwarn android.window.OnBackAnimationCallback
-dontwarn android.window.OnBackInvokedCallback
-dontwarn android.window.OnBackInvokedDispatcher
-dontwarn android.window.BackEvent
