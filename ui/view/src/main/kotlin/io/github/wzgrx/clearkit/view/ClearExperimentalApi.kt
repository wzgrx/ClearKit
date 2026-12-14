package io.github.wzgrx.clearkit.view

/**
 * 标记 `:clearkit-view` 中仍处于试探/演进期的公开 API（v2.7.0，CK-05，零 AndroidX/Compose 依赖）：
 * - 既有稳定公开 API 绝不追溯追加此注解，保障 100% 源码与二进制向后兼容；
 * - 仅用于未来增量新增的实验性宿主能力，待至少两个下游仓实测收敛后再移除该注解晋升为 Stable。
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.WARNING,
    message = "该 ClearKit View API 处于实验阶段，未来次版本可能调整签名或行为，稳定后再移除本标记。",
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.ANNOTATION_CLASS,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.FIELD,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY_GETTER,
    AnnotationTarget.PROPERTY_SETTER,
    AnnotationTarget.TYPEALIAS,
)
annotation class ClearExperimentalApi
