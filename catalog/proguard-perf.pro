# Perf 测试构建保留真机测试入口与跨 APK（app + perfAndroidTest）共享运行时类，绝不影响正式 release 混淆
# 生产与依赖类均使用 allowoptimization，确保 R8 仍执行完整字节码优化、内联与去冗余！
-keep class io.github.wzgrx.clearkit.catalog.DeviceTestHostActivity { *; }
-keep class io.github.wzgrx.clearkit.catalog.DeviceSecondaryActivity { *; }
-keep class io.github.wzgrx.clearkit.catalog.CatalogActivity { *; }
-keep class io.github.wzgrx.clearkit.catalog.perf.** { *; }
-keep class androidx.test.** { *; }
-keep class androidx.compose.ui.test.** { *; }
-keep class org.junit.** { *; }

# 防止主 APK R8 裁掉或错误 final 化仅被 perfAndroidTest APK 继承/调用的共享运行时类
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class androidx.** { *; }
# ClearKit 生产库仅防裁掉供 perfAndroidTest 调用的入口，仍允许 R8 执行完整优化
-keep,allowoptimization class io.github.wzgrx.clearkit.ui.** { *; }
-keep,allowoptimization class io.github.wzgrx.clearkit.view.** { *; }

# androidTest 依赖链中 errorprone 编译期注解引用 JDK javac API
-dontwarn javax.lang.model.element.Modifier
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.**
