# ClearKit UI (:clearkit-ui) consumer ProGuard / R8 rules
# Keep Compose stability & runtime-reflective enum names cleanly without bloating consumer APKs.
-keepclassmembers enum io.github.wzgrx.clearkit.ui.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
