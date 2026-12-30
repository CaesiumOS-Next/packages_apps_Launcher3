/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.widget.stack

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.dragndrop.DraggableView
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WidgetStackInfo
import com.android.launcher3.popup.Poppable
import com.android.launcher3.popup.PoppableType
import com.android.launcher3.widget.LauncherAppWidgetHostView
import com.android.launcher3.widget.RoundedCornerEnforcement
import com.android.launcher3.widget.util.WidgetSizeHandler.Companion.updateSizeRanges
import kotlin.math.abs

/**
 * Home screen view for a [WidgetStackInfo]. It shows one member widget at a time; swiping
 * vertically moves to the next or previous widget, like a widget stack on iOS. While swiping, a
 * vertical pill on the right edge shows the position in the stack, then fades out.
 */
class WidgetStackView(context: Context) :
    FrameLayout(context), DraggableView, Poppable {

    private val launcher: Launcher = Launcher.getLauncher(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val density = context.resources.displayMetrics.density

    private val pages = ArrayList<Page>()
    private var currentIndex = 0

    /** Vertical offset of the current page while swiping, in pixels. */
    private var offset = 0f

    /** Page that slides in while swiping, or -1. */
    private var incomingIndex = -1
    private var settleAnimator: ValueAnimator? = null

    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private var velocityTracker: VelocityTracker? = null

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var indicatorAlpha = 0f
    private var indicatorAnimator: ValueAnimator? = null
    private val hideIndicator = Runnable { fadeIndicator(0f, 350) }

    /** Set when the shown widget scrolls vertically itself, so it keeps the current gesture. */
    private var childScrolls = false

    private class Page(val info: LauncherAppWidgetInfo, val view: View)

    init {
        clipChildren = true
        clipToPadding = true
        isFocusable = true
        setWillNotDraw(false)
        val radius = RoundedCornerEnforcement.computeEnforcedRadius(context)
        outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
        clipToOutline = true
    }

    val stackInfo: WidgetStackInfo?
        get() = tag as? WidgetStackInfo

    /** The widget that is currently shown. */
    val currentWidgetInfo: LauncherAppWidgetInfo?
        get() = pages.getOrNull(currentIndex)?.info

    val pageCount: Int
        get() = pages.size

    /** Binds the view to [info], creating the member widget views that are not shown yet. */
    fun bind(info: WidgetStackInfo) {
        tag = info
        refresh()
    }

    /**
     * Makes the shown pages match the members of the stack: new members get a view, removed
     * members lose theirs and the order follows the ranks.
     */
    fun refresh() {
        val info = stackInfo ?: return
        val old = pages.associateBy { it.info }
        val shownInfo = currentWidgetInfo
        removeAllViews()
        pages.clear()
        for (widget in info.getWidgets()) {
            val view = old[widget]?.view ?: createMemberView(widget) ?: continue
            pages.add(Page(widget, view))
            val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            addView(view, lp)
        }
        currentIndex =
            pages.indexOfFirst { it.info === shownInfo }.takeIf { it >= 0 }
                ?: currentIndex.coerceIn(0, maxOf(pages.size - 1, 0))
        resetPages()
        contentDescription = context.getString(R.string.widget_stack_description, pages.size)
        invalidate()
    }

    private fun createMemberView(widget: LauncherAppWidgetInfo): View? {
        widget.spanX = stackInfo?.spanX ?: widget.spanX
        widget.spanY = stackInfo?.spanY ?: widget.spanY
        var view = launcher.itemInflater.inflateItem(widget, this) ?: return null
        if (view is LauncherAppWidgetHostView) {
            view = launcher.appWidgetHolder?.attachViewToHostAndGetAttachedView(view) ?: view
        }
        (view as? AppWidgetHostView)?.updateSizeRanges(widget.spanX, widget.spanY)
        // A long press on a member widget is a long press on the whole stack.
        view.setOnLongClickListener { performLongClick() }
        view.isHapticFeedbackEnabled = false
        return view
    }

    /** Recreates the view of one member, after its pending or restored state changed. */
    fun reloadWidget(widget: LauncherAppWidgetInfo) {
        val shown = currentIndex
        if (!pages.removeAll { it.info === widget }) return
        refresh()
        currentIndex = shown.coerceIn(0, maxOf(pages.size - 1, 0))
        resetPages()
        invalidate()
    }

    /** Returns the view of the member widget with the given app widget id, if any. */
    fun findWidgetView(appWidgetId: Int): LauncherAppWidgetHostView? =
        pages
            .firstOrNull { it.info.appWidgetId == appWidgetId }
            ?.view as? LauncherAppWidgetHostView

    /** Index of the member shown right now. */
    fun getCurrentIndex(): Int = currentIndex

    /** Shows the member widget [index] without animation. */
    fun setCurrentIndex(index: Int) {
        settleAnimator?.cancel()
        currentIndex = index.coerceIn(0, maxOf(pages.size - 1, 0))
        resetPages()
        fadeIndicator(1f, 120)
        scheduleIndicatorHide()
        invalidate()
    }

    private fun resetPages() {
        offset = 0f
        incomingIndex = -1
        pages.forEachIndexed { i, page ->
            page.view.translationY = 0f
            page.view.visibility = if (i == currentIndex) VISIBLE else INVISIBLE
        }
    }

    private fun applyOffset() {
        val h = height.toFloat()
        pages.getOrNull(currentIndex)?.view?.translationY = offset
        if (pages.size > 1 && offset != 0f) {
            val target = if (offset < 0) nextIndex(currentIndex) else previousIndex(currentIndex)
            if (incomingIndex != target) {
                pages.getOrNull(incomingIndex)?.view?.visibility = INVISIBLE
                incomingIndex = target
            }
            pages[target].view.apply {
                visibility = VISIBLE
                translationY = if (offset < 0) offset + h else offset - h
            }
        }
        invalidate()
    }

    private fun nextIndex(i: Int) = (i + 1) % pages.size

    private fun previousIndex(i: Int) = (i - 1 + pages.size) % pages.size

    // ---------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------

    private fun canSwipe(): Boolean = pages.size > 1 && launcher.isInState(LauncherState.NORMAL)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!canSwipe()) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                swiping = false
                childScrolls = false
                // Finish a running page change rather than freezing it half way.
                settleAnimator?.takeIf { it.isRunning }?.end()
                // Vertical swipes belong to the stack, not to the all apps / notification
                // gestures. Horizontal ones are given back to the workspace as soon as they start.
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!childScrolls && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                    val shown = pages.getOrNull(currentIndex)?.view
                    childScrolls = shown != null && canScroll(shown, if (dy < 0) 1 else -1)
                    if (childScrolls) return false
                    startSwipe(ev)
                    return true
                } else if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        return false
    }

    private fun canScroll(view: View, direction: Int): Boolean =
        view.visibility == VISIBLE &&
            (view.canScrollVertically(direction) ||
                (view is ViewGroup &&
                    (0 until view.childCount).any { canScroll(view.getChildAt(it), direction) }))

    private fun startSwipe(ev: MotionEvent) {
        swiping = true
        removeCallbacks(hideIndicator)
        fadeIndicator(1f, 120)
        downY = ev.y
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(ev)
        cancelChildLongPress()
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun cancelChildLongPress() {
        // The children get a cancel so that they stop their own long press / click handling.
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        pages.forEach { it.view.dispatchTouchEvent(cancel) }
        cancel.recycle()
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!canSwipe()) return super.onTouchEvent(ev)
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_MOVE -> {
                if (!swiping) {
                    if (abs(ev.y - downY) > touchSlop) startSwipe(ev) else return true
                }
                offset = (ev.y - downY).coerceIn(-height.toFloat(), height.toFloat())
                applyOffset()
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (swiping) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    settle(vy, ev.actionMasked == MotionEvent.ACTION_CANCEL)
                }
                swiping = false
                velocityTracker?.recycle()
                velocityTracker = null
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    /** Animates to the next/previous page or back to the current one. */
    private fun settle(velocityY: Float, cancelled: Boolean) {
        val h = height.toFloat()
        val flings = abs(velocityY) > minFlingVelocity * 4
        val goesOn =
            !cancelled &&
                    incomingIndex >= 0 &&
                    (abs(offset) > h * 0.3f || (flings && velocityY * offset > 0))
        val endOffset = if (goesOn) (if (offset < 0) -h else h) else 0f
        val target = incomingIndex
        settleAnimator?.cancel()
        settleAnimator =
            ValueAnimator.ofFloat(offset, endOffset).apply {
                duration = 220
                addUpdateListener {
                    offset = it.animatedValue as Float
                    applyOffset()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        private var canceled = false

                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (canceled) return
                            if (goesOn && target >= 0) currentIndex = target
                            resetPages()
                            scheduleIndicatorHide()
                            invalidate()
                        }
                    }
                )
                start()
            }
    }

    // ---------------------------------------------------------------------------------------
    // Page indicator
    // ---------------------------------------------------------------------------------------

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val n = pages.size
        if (n < 2 || indicatorAlpha <= 0f) return
        val dot = 4f * density
        val active = 10f * density
        val gap = 4f * density
        val pad = 3f * density
        val right = width - 6f * density
        val left = right - dot
        // The long segment follows the swipe, sliding from one position to the next.
        val progress = if (height > 0) -offset / height else 0f
        val shownPosition = currentIndex + progress
        val strengths =
            FloatArray(n) { i ->
                var distance = abs(i - shownPosition)
                distance = minOf(distance, n - distance)
                (1f - distance).coerceIn(0f, 1f)
            }
        val total = n * dot + (active - dot) * strengths.sum() + (n - 1) * gap
        var top = (height - total) / 2f

        dotPaint.color = Color.argb((90 * indicatorAlpha).toInt(), 0, 0, 0)
        val trackRadius = dot / 2f + pad
        canvas.drawRoundRect(
            left - pad, top - pad, right + pad, top + total + pad,
            trackRadius, trackRadius, dotPaint,
        )
        for (strength in strengths) {
            val length = dot + (active - dot) * strength
            dotPaint.color =
                Color.argb(((120 + 135 * strength) * indicatorAlpha).toInt(), 255, 255, 255)
            canvas.drawRoundRect(left, top, right, top + length, dot / 2f, dot / 2f, dotPaint)
            top += length + gap
        }
    }

    private fun fadeIndicator(target: Float, millis: Long) {
        indicatorAnimator?.cancel()
        indicatorAnimator =
            ValueAnimator.ofFloat(indicatorAlpha, target).apply {
                duration = millis
                addUpdateListener {
                    indicatorAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
    }

    private fun scheduleIndicatorHide() {
        removeCallbacks(hideIndicator)
        postDelayed(hideIndicator, 900)
    }

    // ---------------------------------------------------------------------------------------
    // DraggableView / Poppable
    // ---------------------------------------------------------------------------------------

    override fun getViewType(): Int = DraggableView.DRAGGABLE_ICON

    override fun getWorkspaceVisualDragBounds(bounds: Rect) {
        bounds.set(0, 0, width, height)
    }

    override fun getPoppableType(): PoppableType = PoppableType.WIDGET_STACK

    override fun onDetachedFromWindow() {
        settleAnimator?.cancel()
        indicatorAnimator?.cancel()
        removeCallbacks(hideIndicator)
        indicatorAlpha = 0f
        super.onDetachedFromWindow()
    }
}