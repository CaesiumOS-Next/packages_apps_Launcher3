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

import android.util.Pair
import android.view.View
import android.widget.Toast
import com.android.launcher3.CellLayout
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.R
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.LauncherAppWidgetInfo
import com.android.launcher3.model.data.WidgetStackInfo
import kotlin.math.abs

/** Model and view changes for widget stacks: creating, extending, reordering and dissolving. */
object WidgetStackActions {

    /**
     * Puts [dragged] into the stack under [target]. [target] is either a stack, in which case the
     * widget is appended, or a plain widget of the same size, in which case a new stack with both
     * widgets is created at its position. The view of [dragged] must already be detached from the
     * workspace.
     */
    @JvmStatic
    fun stackWidgets(launcher: Launcher, target: View, dragged: LauncherAppWidgetInfo): View =
        when (val info = target.tag) {
            is WidgetStackInfo -> {
                addToStack(launcher, target as WidgetStackView, info, dragged)
                target
            }
            is LauncherAppWidgetInfo -> createStack(launcher, target, info, dragged)
            else -> target
        }

    /** Moves every widget of [source] into the widget or stack under [target]. */
    @JvmStatic
    fun mergeStack(launcher: Launcher, target: View, source: WidgetStackInfo) {
        var current = target
        source.getWidgets().toList().forEach { widget ->
            source.remove(widget)
            current = stackWidgets(launcher, current, widget)
        }
        launcher.modelWriter.deleteItemFromDatabase(source, "widget stack merged into another")
    }

    /**
     * Moves [widget] out of the stack into free space on the home screen, nearest page first.
     * Returns false, leaving the stack as it is, if there is no room.
     */
    @JvmStatic
    fun takeOut(
        launcher: Launcher,
        stackView: WidgetStackView,
        widget: LauncherAppWidgetInfo,
    ): Boolean {
        val workspace = launcher.workspace
        val cell = IntArray(2)
        val screenId =
            (0 until workspace.pageCount)
                .sortedBy { abs(it - workspace.currentPage) }
                .firstNotNullOfOrNull { page ->
                    val layout = workspace.getPageAt(page) as? CellLayout
                    val id = layout?.let { workspace.getCellLayoutId(it) } ?: -1
                    id.takeIf {
                        it >= 0 && layout!!.findCellForSpan(cell, widget.spanX, widget.spanY)
                    }
                }
        if (screenId == null) {
            Toast.makeText(launcher, R.string.widget_stack_no_room, Toast.LENGTH_SHORT).show()
            return false
        }

        widget.rank = 0
        launcher.modelWriter.modifyItemInDatabase(
            widget,
            CONTAINER_DESKTOP,
            screenId,
            cell[0],
            cell[1],
            widget.spanX,
            widget.spanY,
        )
        // Drops the member view first, so that the widget only ever has one host view.
        onMemberRemoved(launcher, stackView, widget)
        bindWidget(launcher, widget)
        return true
    }

    /** Places all widgets of the stack on the home screen, as far as there is room. */
    @JvmStatic
    fun unstack(launcher: Launcher, stackView: WidgetStackView) {
        val stack = stackView.stackInfo ?: return
        // The last remaining widget takes over the stack's place when the stack dissolves.
        for (widget in stack.getWidgets().drop(1).toList()) {
            if (!takeOut(launcher, stackView, widget)) return
        }
    }

    private fun bindWidget(launcher: Launcher, widget: LauncherAppWidgetInfo) {
        val view = launcher.itemInflater.inflateItem(widget) ?: return
        launcher.bindInflatedItems(listOf(Pair.create<ItemInfo, View>(widget, view)), null)
    }

    private fun createStack(
        launcher: Launcher,
        target: View,
        targetInfo: LauncherAppWidgetInfo,
        dragged: LauncherAppWidgetInfo,
    ): View {
        val writer = launcher.modelWriter
        val stack =
            WidgetStackInfo().apply {
                spanX = targetInfo.spanX
                spanY = targetInfo.spanY
            }
        (target.parent?.parent as? CellLayout)?.removeView(target)

        writer.addItemToDatabase(
            stack,
            targetInfo.container,
            targetInfo.screenId,
            targetInfo.cellX,
            targetInfo.cellY,
        )
        targetInfo.rank = 0
        dragged.rank = 1
        for (widget in listOf(targetInfo, dragged)) {
            widget.spanX = stack.spanX
            widget.spanY = stack.spanY
            writer.modifyItemInDatabase(widget, stack.id, 0, 0, 0, stack.spanX, stack.spanY)
            stack.add(widget)
        }

        val view = WidgetStackView(launcher)
        view.bind(stack)
        // Show the widget that was just added.
        view.setCurrentIndex(stack.getWidgets().indexOf(dragged))
        launcher.workspace.addInScreenFromBind(view, stack)
        return view
    }

    private fun addToStack(
        launcher: Launcher,
        stackView: WidgetStackView,
        stack: WidgetStackInfo,
        dragged: LauncherAppWidgetInfo,
    ) {
        dragged.rank = stack.getWidgets().size
        dragged.spanX = stack.spanX
        dragged.spanY = stack.spanY
        launcher.modelWriter.modifyItemInDatabase(dragged, stack.id, 0, 0, 0, stack.spanX, stack.spanY)
        stack.add(dragged)
        stackView.refresh()
        stackView.setCurrentIndex(stack.getWidgets().indexOf(dragged))
    }

    /** Moves the widget at [from] to [to] in the stack and saves the new order. */
    @JvmStatic
    fun reorder(launcher: Launcher, stackView: WidgetStackView, from: Int, to: Int) {
        val stack = stackView.stackInfo ?: return
        val shown = stackView.currentWidgetInfo
        stack.move(from, to)
        stack.getWidgets().forEach { launcher.modelWriter.updateItemInDatabase(it) }
        stackView.refresh()
        stackView.setCurrentIndex(stack.getWidgets().indexOf(shown).coerceAtLeast(0))
    }

    /**
     * Called when [widget] was removed from the stack (and is being deleted). Keeps the ranks of
     * the remaining widgets gap free and turns the stack back into a plain widget when only one
     * widget is left.
     */
    @JvmStatic
    fun onMemberRemoved(launcher: Launcher, stackView: WidgetStackView, widget: LauncherAppWidgetInfo) {
        val stack = stackView.stackInfo ?: return
        stack.remove(widget)
        stack.updateRanks()
        stack.getWidgets().forEach { launcher.modelWriter.updateItemInDatabase(it) }
        if (stack.getWidgets().size < WidgetStackInfo.MIN_ITEMS) {
            dissolve(launcher, stackView)
        } else {
            stackView.refresh()
        }
    }

    /** Replaces a stack that has less than two widgets by its remaining widget, if there is one. */
    private fun dissolve(launcher: Launcher, stackView: WidgetStackView) {
        val stack = stackView.stackInfo ?: return
        val writer = launcher.modelWriter
        (stackView.parent?.parent as? CellLayout)?.removeView(stackView)

        val remaining = stack.getWidgets().firstOrNull()
        if (remaining == null) {
            writer.deleteItemFromDatabase(stack, "widget stack is empty")
            return
        }
        remaining.rank = 0
        writer.modifyItemInDatabase(
            remaining,
            stack.container,
            stack.screenId,
            stack.cellX,
            stack.cellY,
            stack.spanX,
            stack.spanY,
        )
        writer.deleteItemFromDatabase(stack, "widget stack dissolved")
        bindWidget(launcher, remaining)
    }
}
