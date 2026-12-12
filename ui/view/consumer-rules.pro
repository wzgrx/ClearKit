# ClearKit View (:clearkit-view) consumer ProGuard / R8 rules
-keepclassmembers enum io.github.wzgrx.clearkit.view.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
