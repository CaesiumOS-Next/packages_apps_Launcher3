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

package com.android.launcher3.model.data

import com.android.launcher3.LauncherSettings

/**
 * A stack of widgets of the same size that share one spot on the home screen. The user swipes
 * vertically to switch between the member widgets, like widget stacks on iOS.
 *
 * Members are [LauncherAppWidgetInfo]s whose container is the id of this stack and whose rank is
 * their position in the stack. All members use the span of the stack.
 */
class WidgetStackInfo : CollectionInfo() {

    private val contents = mutableListOf<LauncherAppWidgetInfo>()

    init {
        itemType = LauncherSettings.Favorites.ITEM_TYPE_WIDGET_STACK
        spanX = 2
        spanY = 2
    }

    /** Adds a widget to the stack, keeping the members ordered by rank. */
    override fun add(item: ItemInfo) {
        if (item !is LauncherAppWidgetInfo || item.isCustomWidget) {
            throw RuntimeException("tried to add an illegal type into a widget stack")
        }
        if (contents.contains(item)) return
        contents.add(item)
        contents.sortBy { it.rank }
    }

    /** Appends a widget at the end of the stack and gives it the matching rank. */
    fun append(item: LauncherAppWidgetInfo) {
        item.rank = (contents.maxOfOrNull { it.rank } ?: -1) + 1
        add(item)
    }

    fun remove(item: ItemInfo) {
        contents.remove(item)
    }

    /** Moves the widget at [from] to position [to] and refreshes the ranks. */
    fun move(from: Int, to: Int) {
        if (from !in contents.indices || to !in contents.indices || from == to) return
        contents.add(to, contents.removeAt(from))
        updateRanks()
    }

    /** Makes the ranks match the current order of the members. */
    fun updateRanks() {
        contents.forEachIndexed { index, widget -> widget.rank = index }
    }

    /** The member widgets, in stack order. */
    fun getWidgets(): List<LauncherAppWidgetInfo> = contents

    override fun getContents(): List<ItemInfo> = contents

    /** A widget stack contains no apps. */
    override fun getAppContents(): List<WorkspaceItemInfo> = emptyList()

    companion object {
        /** A stack needs at least two widgets, otherwise it is a plain widget. */
        const val MIN_ITEMS = 2
    }
}
