package io.github.wzgrx.clearkit.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 字号（规范 v2.3 “字号”）：基础十档 + 等宽代码/日志两档，名字说用途；严禁低于 11sp。 */
@Immutable
data class ClearType(
    /** 46 / 54 · 900 · tnum：状态卡的大数字（等宽数字防刷新抖动）。 */
    val display: TextStyle = TextStyle(fontSize = 46.sp, lineHeight = 54.sp, fontWeight = FontWeight.Black, fontFeatureSettings = "tnum"),
    /** 26 / 34 · 900：一级页标题。 */
    val pageTitle: TextStyle = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black),
    /** 20 / 28 · 700：二级页标题、弹层标题。 */
    val title: TextStyle = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    /** 17 / 24 · 700：首页分组、卡片大标题。 */
    val section: TextStyle = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
    /** 16 / 22 · 700：分类行、卡片标题。 */
    val itemStrong: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
    /** 15 / 21 · 500：设置行标题。 */
    val item: TextStyle = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
    /** 14 / 22 · 400：正文、说明。 */
    val body: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    /** 13 / 18 · 500：分组标签。 */
    val label: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    /** 12 / 17 · 400：副标题、路径、时间。 */
    val caption: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    /** 11 / 15 · 500：底栏标签、紧凑徽章（规范最低字阶，禁止低于 11sp）。 */
    val micro: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
    /** 13 / 19 · Monospace：日志正文、代码块、签名与路径诊断。 */
    val mono: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
    /** 12 / 17 · Monospace：时间戳、行号、紧凑堆栈元数据。 */
    val monoCaption: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
)
