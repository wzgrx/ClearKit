package io.github.wzgrx.clearkit.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import io.github.wzgrx.clearkit.ui.theme.LocalTextTransform

/**
 * 对 [AnnotatedString] 应用纯文本转换（如简繁转换）并保留全部区间样式与注解（纯函数，可 JVM 单测）：
 * - 长度不变时完整保留 `spanStyles`、`paragraphStyles`、`LinkAnnotation`、`StringAnnotation` 与 `TtsAnnotation`；
 * - 长度变化且缺少字符偏移映射时，若存在可点击链接或朗读等语义注解则保留原对象，避免静默丢失交互能力。
 */
internal fun transformAnnotatedString(
    text: AnnotatedString,
    transform: (String) -> String,
): AnnotatedString {
    val converted = transform(text.text)
    if (converted == text.text) return text
    val stringAnnotations = text.getStringAnnotations(0, text.length)
    val ttsAnnotations = text.getTtsAnnotations(0, text.length)
    val linkAnnotations = text.getLinkAnnotations(0, text.length)
    if (converted.length != text.text.length) {
        val hasSemanticAnnotations =
            linkAnnotations.isNotEmpty() || stringAnnotations.isNotEmpty() || ttsAnnotations.isNotEmpty()
        return if (hasSemanticAnnotations) text else AnnotatedString(converted)
    }
    return buildAnnotatedString {
        append(converted)
        text.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
        text.paragraphStyles.forEach { addStyle(it.item, it.start, it.end) }
        stringAnnotations.forEach { addStringAnnotation(it.tag, it.item, it.start, it.end) }
        ttsAnnotations.forEach { addTtsAnnotation(it.item, it.start, it.end) }
        linkAnnotations.forEach { range ->
            when (val link = range.item) {
                is LinkAnnotation.Url -> addLink(link, range.start, range.end)
                is LinkAnnotation.Clickable -> addLink(link, range.start, range.end)
            }
        }
    }
}

/** 界面上的文字：和 Material 的 Text 一样，只是先经过主题的文字转换（[LocalTextTransform]，例如简体转繁体）。 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
): Unit = androidx.compose.material3.Text(
    text = LocalTextTransform.current(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
    fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight,
    overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style,
)

/** 带样式的文字：转换后保留样式、链接与无障碍注解，不静默丢失可点击链接与朗读提示。 */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) {
    val shown = transformAnnotatedString(text, LocalTextTransform.current)
    androidx.compose.material3.Text(shown, modifier = modifier, color = color, fontWeight = fontWeight, maxLines = maxLines, overflow = overflow, style = style)
}
