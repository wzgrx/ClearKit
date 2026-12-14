package io.github.clearkit.starter.hook.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.util.Log
import io.github.clearkit.starter.model.adapt.AdaptCardText
import io.github.clearkit.starter.model.adapt.AdaptReport
import io.github.wzgrx.clearkit.view.HostAdaptCard
import io.github.wzgrx.clearkit.view.HostAdaptCardMode
import io.github.wzgrx.clearkit.view.HostAdaptCardState
import io.github.wzgrx.clearkit.view.HostToastTone
import io.github.wzgrx.clearkit.view.clearViewColors
import java.lang.ref.WeakReference

/**
 * 【宿主】顶部适配与状态浮卡业务适配器：
 * 完整委托 ClearKit `:clearkit-view` 的 [HostAdaptCard] 处理跨 Activity 迁移、抑制策略、原地进度更新与折叠胶囊；
 * 所有按钮回调通过 [resolveActivity] 动态解析当前有效前台 Activity，避免卡片跨页迁移后操作已销毁的旧页面。
 */
object AdaptCard {
    private const val TAG = "ClearStarter"
    private const val RESULT_MS = 4500L
    private const val READY_MS = 3000L
    private const val NOTICE_MS = 3000L
    private const val NOTICE_WARN_MS = 6000L

    /** 卡片上按钮要做的事（入口接上运行时、App 跳转）。 */
    interface Actions {
        fun restart(activity: Activity)
        fun open(activity: Activity, route: String)
        fun retry()
        /** 现在还有几项重开后才生效（小胶囊上的数字）。 */
        fun restartPending(): Int
    }

    @Volatile
    var actions: Actions? = null

    /** 由宿主入口注入当前有效前台页面解析器，确保迁移后动作总是作用在最新存活页面上。 */
    @Volatile
    var currentActivityProvider: (() -> Activity?)? = null

    private var delegate: HostAdaptCard? = null
    private var lastActivity: WeakReference<Activity>? = null
    private var resultShown: Boolean = false
    private var dismissedToBackground: Boolean = false

    /** 卡片正显示着或等着显示（别的提示据此退让）。 */
    val showing: Boolean get() = delegate?.state != null || delegate?.isShowing == true

    private fun isLive(activity: Activity?): Boolean = activity != null && !activity.isFinishing && !activity.isDestroyed

    private fun rememberActivity(activity: Activity?) {
        if (isLive(activity)) {
            lastActivity = WeakReference(activity)
        }
    }

    private fun resolveActivity(fallback: Activity? = null): Activity? {
        currentActivityProvider?.invoke()?.takeIf(::isLive)?.let { return it }
        lastActivity?.get()?.takeIf(::isLive)?.let { return it }
        return fallback?.takeIf(::isLive)
    }

    private fun card(activity: Activity?): HostAdaptCard {
        rememberActivity(activity)
        val effective = resolveActivity(activity)
        val colors = if (effective != null) {
            HostTheme.colors(effective)
        } else {
            clearViewColors(HostTheme.DEFAULT_ACCENT_HEX, dark = false)
        }
        val existing = delegate
        if (existing != null) {
            if (effective != null) existing.updateColors(colors)
            return existing
        }
        return HostAdaptCard(colors).also { delegate = it }
    }

    fun adapting(activity: Activity?, versionName: String) {
        dismissedToBackground = false
        val c = card(activity)
        val state = HostAdaptCardState(
            mode = HostAdaptCardMode.ADAPTING,
            title = "正在适配【宿主】 $versionName",
            subtitle = "发现新版本，正在手机上解析，几秒就好",
            tone = HostToastTone.INFO,
            indeterminate = true,
            headActionLabel = "后台进行",
            onHeadAction = {
                dismissedToBackground = true
                c.dismiss(animate = true, keepState = true)
            },
        )
        c.show(resolveActivity(activity), state)
        Log.i(TAG, "adapt card: ADAPTING ${state.title}")
    }

    /** 解析进度：委托 [HostAdaptCard.updateProgress] 原地刷新不打断用户点击。 */
    fun progress(done: Int, total: Int) {
        val c = delegate ?: return
        val fraction = AdaptCardText.fraction(done, total)
        val right = if (total > 0) "${(fraction * 100).toInt()}%" else ""
        c.updateProgress(fraction, counterLeft = AdaptCardText.counter(done, total), counterRight = right)
    }

    /** 适配结果：[card] 为假（用户关了适配卡片）时：全部正常就不弹，有问题只给一行提示。 */
    fun result(activity: Activity?, report: AdaptReport, card: Boolean = true) {
        val wasBg = dismissedToBackground
        dismissedToBackground = false
        resultShown = true
        val live = resolveActivity(activity)
        val c = card(live)
        if (!card) {
            if (report.tier == AdaptReport.Tier.OK) {
                if (c.state?.mode == HostAdaptCardMode.ADAPTING) c.dismiss(animate = true)
                return
            }
            val (line, warn) = AdaptCardText.loadedLine(report, firstForVersion = false)
            c.show(
                live,
                HostAdaptCardState(
                    mode = HostAdaptCardMode.NOTICE,
                    title = AdaptCardText.resultTitle(report),
                    subtitle = line,
                    tone = if (warn) HostToastTone.WARN else HostToastTone.INFO,
                    headActionLabel = "看看",
                    onHeadAction = { showResult(resolveActivity(), report, RESULT_MS) },
                    autoCloseMs = NOTICE_WARN_MS,
                ),
            )
            return
        }
        showResult(live, report, if (wasBg) READY_MS else RESULT_MS)
    }

    /** 等太久还没好。 */
    fun timeout(activity: Activity?, versionName: String, detail: String) {
        dismissedToBackground = false
        val live = resolveActivity(activity)
        val c = card(live)
        val subtitle = if (detail.isNotBlank()) "现在照常能用：$detail" else "现在照常能用，适配好后自动生效"
        c.show(
            live,
            HostAdaptCardState(
                mode = HostAdaptCardMode.WARNING,
                title = "$versionName 还没适配完成",
                subtitle = subtitle,
                tone = HostToastTone.WARN,
                secondaryActionLabel = "重试",
                onSecondaryAction = {
                    c.dismiss(animate = true)
                    actions?.retry()
                },
                primaryActionLabel = "打开【模块】",
                onPrimaryAction = {
                    c.dismiss(animate = true)
                    resolveActivity()?.let { actions?.open(it, "adapt") }
                },
            ),
        )
    }

    /** 启动时的一行提示（已加载、生效几项）；这次运行里弹过适配结果或卡片正忙时不显示。 */
    fun loaded(activity: Activity, title: String, detail: String, warn: Boolean, action: String, onAction: () -> Unit) {
        if (resultShown || showing) return
        val live = resolveActivity(activity) ?: return
        val c = card(live)
        c.show(
            live,
            HostAdaptCardState(
                mode = HostAdaptCardMode.NOTICE,
                title = title,
                subtitle = detail,
                tone = if (warn) HostToastTone.WARN else HostToastTone.OK,
                headActionLabel = action,
                onHeadAction = {
                    c.dismiss(animate = true)
                    onAction()
                },
                autoCloseMs = if (warn) NOTICE_WARN_MS else NOTICE_MS,
            ),
        )
    }

    /** 其它提示（功能被自动停用等）。 */
    fun notice(
        activity: Activity,
        title: String,
        detail: String?,
        action: String?,
        durationMs: Long = NOTICE_WARN_MS,
        onAction: (() -> Unit)?,
    ) {
        val live = resolveActivity(activity) ?: return
        val c = card(live)
        c.show(
            live,
            HostAdaptCardState(
                mode = HostAdaptCardMode.NOTICE,
                title = title,
                subtitle = detail.orEmpty(),
                tone = HostToastTone.WARN,
                headActionLabel = action,
                onHeadAction = if (onAction != null) {
                    {
                        c.dismiss(animate = true)
                        onAction()
                    }
                } else {
                    null
                },
                autoCloseMs = durationMs,
            ),
        )
    }

    /** 重开失败提醒。 */
    fun restartFailed(activity: Activity) {
        val live = resolveActivity(activity) ?: return
        card(live).show(
            live,
            HostAdaptCardState(
                mode = HostAdaptCardMode.NOTICE,
                title = "没能自动重开",
                subtitle = "请从最近任务里关掉【宿主】，再重新打开",
                tone = HostToastTone.WARN,
                autoCloseMs = 8000L,
            ),
        )
    }

    /** 当前页面切换时跨 Activity 迁移卡片或边沿胶囊，并刷新当前存活页面引用。 */
    fun moveTo(activity: Activity) {
        rememberActivity(activity)
        delegate?.moveTo(activity)
    }

    private fun showResult(activity: Activity?, report: AdaptReport, okCloseMs: Long) {
        val live = resolveActivity(activity)
        val c = card(live)
        val pending = actions?.restartPending()?.takeIf { it > 0 } ?: report.restart.size
        val playing = live != null && isAudioPlaying(live)
        val state = buildResultState(
            report = report,
            pendingRestart = pending,
            playing = playing,
            okCloseMs = okCloseMs,
            onClose = { c.dismiss(animate = true) },
            onLater = {
                val pill = if (pending > 0) "重开生效 $pending" else ""
                c.collapseToEdgePill(resolveActivity(), pill)
            },
            onRestart = {
                val target = resolveActivity() ?: return@buildResultState
                c.show(
                    target,
                    HostAdaptCardState(
                        mode = HostAdaptCardMode.ADAPTING,
                        title = "正在重开【宿主】",
                        subtitle = "几秒后自动打开，不用手动点；中间会短暂回到桌面",
                        tone = HostToastTone.INFO,
                        indeterminate = true,
                    ),
                )
                actions?.restart(target)
            },
            onOpenDetails = {
                c.dismiss(animate = true)
                resolveActivity()?.let { actions?.open(it, "adapt") }
            },
        )
        c.show(live, state)
    }

    internal fun buildResultState(
        report: AdaptReport,
        pendingRestart: Int,
        playing: Boolean = false,
        okCloseMs: Long = RESULT_MS,
        onClose: () -> Unit = {},
        onLater: () -> Unit = {},
        onRestart: () -> Unit = {},
        onOpenDetails: () -> Unit = {},
    ): HostAdaptCardState {
        val progress = AdaptCardText.fraction(report.found, report.total)
            .coerceAtLeast(if (report.found >= report.total) 1f else 0f)
        val subtitleParts = buildList {
            add(AdaptCardText.resultSubtitle(report))
            if (report.restart.isNotEmpty()) {
                add("重开生效：${AdaptCardText.restartList(report)}")
            }
            if (report.unavailable.isNotEmpty()) {
                add("暂不可用：${report.unavailable.take(2).joinToString(" · ") { it.title }}")
            }
        }
        val tone = when (report.tier) {
            AdaptReport.Tier.OK -> HostToastTone.OK
            AdaptReport.Tier.RESTART -> HostToastTone.INFO
            AdaptReport.Tier.UNAVAILABLE -> HostToastTone.WARN
        }
        return when (report.tier) {
            AdaptReport.Tier.OK -> HostAdaptCardState(
                mode = HostAdaptCardMode.RESULT,
                title = AdaptCardText.resultTitle(report),
                subtitle = subtitleParts.joinToString("\n"),
                tone = tone,
                progress = progress,
                counterLeft = AdaptCardText.foundLine(report),
                counterRight = if (report.found >= report.total) "完成" else "",
                headActionLabel = "好的",
                onHeadAction = onClose,
                autoCloseMs = okCloseMs,
            )

            AdaptReport.Tier.RESTART -> HostAdaptCardState(
                mode = HostAdaptCardMode.RESULT,
                title = AdaptCardText.resultTitle(report),
                subtitle = subtitleParts.joinToString("\n"),
                statusBadge = "重开生效 $pendingRestart",
                tone = tone,
                progress = progress,
                counterLeft = AdaptCardText.foundLine(report),
                counterRight = AdaptCardText.restartWarning(playing),
                primaryActionLabel = if (playing) "稍后" else "立即重开",
                onPrimaryAction = if (playing) onLater else onRestart,
                secondaryActionLabel = if (playing) "立即重开" else "稍后",
                onSecondaryAction = if (playing) onRestart else onLater,
                collapsedPillLabel = if (pendingRestart > 0) "重开生效 $pendingRestart" else null,
            )

            AdaptReport.Tier.UNAVAILABLE -> HostAdaptCardState(
                mode = HostAdaptCardMode.WARNING,
                title = AdaptCardText.resultTitle(report),
                subtitle = subtitleParts.joinToString("\n"),
                statusBadge = "${report.unavailable.size} 项用不了",
                tone = tone,
                progress = progress,
                counterLeft = AdaptCardText.foundLine(report),
                counterRight = if (report.restart.isNotEmpty()) "重开生效 $pendingRestart" else "",
                primaryActionLabel = if (report.restart.isNotEmpty()) "立即重开" else "查看详情",
                onPrimaryAction = if (report.restart.isNotEmpty()) onRestart else onOpenDetails,
                secondaryActionLabel = if (report.restart.isNotEmpty()) "稍后" else "知道了",
                onSecondaryAction = if (report.restart.isNotEmpty()) onLater else onClose,
                collapsedPillLabel = if (report.restart.isNotEmpty() && pendingRestart > 0) "重开生效 $pendingRestart" else null,
            )
        }
    }

    private fun isAudioPlaying(activity: Activity): Boolean = try {
        (activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true
    } catch (_: Exception) {
        false
    }
}
