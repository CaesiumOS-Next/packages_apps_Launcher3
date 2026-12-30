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

package com.android.launcher3.widget.stack;

import android.app.Dialog;
import android.appwidget.AppWidgetProviderInfo;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;
import com.android.launcher3.model.data.WidgetStackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Bottom sheet for editing a widget stack: the widgets can be reordered and removed. Changes are
 * applied right away; the stack is dissolved when only one widget is left.
 */
public final class WidgetStackEditSheet {

    private WidgetStackEditSheet() { }

    /** Shows the editor for the given stack. */
    public static void show(Launcher launcher, WidgetStackView stackView) {
        Dialog dialog = new Dialog(launcher, R.style.LargeFolderSizeDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        int pad = launcher.getResources().getDimensionPixelSize(R.dimen.large_folder_sheet_padding);
        LinearLayout root = new LinearLayout(launcher);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(launcher.getColor(R.color.materialColorSurfaceContainer));
        float r = dp(launcher, 28);
        bg.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        root.setBackground(bg);

        // Header: title and done button.
        LinearLayout header = new LinearLayout(launcher);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(launcher);
        title.setText(R.string.widget_stack_edit_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(launcher.getColor(R.color.materialColorOnSurface));
        title.setPadding((int) dp(launcher, 12), 0, 0, 0);
        ImageView done = new ImageView(launcher);
        done.setImageResource(R.drawable.ic_check_sheet);
        done.setColorFilter(launcher.getColor(R.color.materialColorPrimary));
        done.setContentDescription(launcher.getString(R.string.widget_stack_done));
        int p = (int) dp(launcher, 12);
        done.setPadding(p, p, p, p);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(done, new LinearLayout.LayoutParams((int) dp(launcher, 48),
                (int) dp(launcher, 48)));
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout list = new LinearLayout(launcher);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(launcher);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            WidgetStackInfo info = stackView.getStackInfo();
            // The stack view is replaced when it is dissolved.
            if (info == null || stackView.getParent() == null
                    || info.getWidgets().size() < WidgetStackInfo.MIN_ITEMS) {
                dialog.dismiss();
                return;
            }
            list.removeAllViews();
            List<LauncherAppWidgetInfo> widgets = new ArrayList<>(info.getWidgets());
            for (int i = 0; i < widgets.size(); i++) {
                list.addView(row(launcher, stackView, widgets, i, rebuild[0]));
            }
        };
        rebuild[0].run();

        done.setOnClickListener(v -> dialog.dismiss());
        dialog.setContentView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }
        dialog.show();
    }

    private static View row(Launcher launcher, WidgetStackView stackView,
            List<LauncherAppWidgetInfo> widgets, int index, Runnable rebuild) {
        LauncherAppWidgetInfo widget = widgets.get(index);
        LinearLayout row = new LinearLayout(launcher);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) dp(launcher, 12), 0, 0, 0);

        TextView label = new TextView(launcher);
        label.setText(labelOf(launcher, widget));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        label.setTextColor(launcher.getColor(R.color.materialColorOnSurface));
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT,
                1f));

        TextView up = button(launcher, "▲", R.string.widget_stack_move_up, index > 0);
        TextView down = button(launcher, "▼", R.string.widget_stack_move_down,
                index < widgets.size() - 1);
        TextView takeOut = button(launcher, "\u2197", R.string.widget_stack_take_out, true);
        takeOut.setOnClickListener(v -> {
            WidgetStackActions.takeOut(launcher, stackView, widget);
            rebuild.run();
        });
        ImageView remove = new ImageView(launcher);
        remove.setImageResource(R.drawable.ic_remove_no_shadow);
        remove.setContentDescription(launcher.getString(R.string.widget_stack_remove_widget));
        int p = (int) dp(launcher, 12);
        remove.setPadding(p, p, p, p);

        up.setOnClickListener(v -> {
            WidgetStackActions.reorder(launcher, stackView, index, index - 1);
            rebuild.run();
        });
        down.setOnClickListener(v -> {
            WidgetStackActions.reorder(launcher, stackView, index, index + 1);
            rebuild.run();
        });
        remove.setOnClickListener(v -> {
            launcher.getActivityComponent().getItemDeleteHandler().removeItem(widget, true,
                    "widget removed from widget stack");
            rebuild.run();
        });
        row.addView(up);
        row.addView(down);
        row.addView(takeOut);
        row.addView(remove, new LinearLayout.LayoutParams((int) dp(launcher, 48),
                (int) dp(launcher, 48)));
        row.setMinimumHeight((int) dp(launcher, 52));
        return row;
    }

    private static TextView button(Launcher launcher, String glyph, int descriptionRes,
            boolean enabled) {
        TextView button = new TextView(launcher);
        button.setText(glyph);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        button.setTextColor(launcher.getColor(R.color.materialColorOnSurface));
        button.setContentDescription(launcher.getString(descriptionRes));
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.3f);
        button.setLayoutParams(new LinearLayout.LayoutParams((int) dp(launcher, 44),
                (int) dp(launcher, 48)));
        return button;
    }

    private static CharSequence labelOf(Launcher launcher, LauncherAppWidgetInfo widget) {
        AppWidgetProviderInfo provider = android.appwidget.AppWidgetManager.getInstance(launcher)
                .getAppWidgetInfo(widget.appWidgetId);
        if (provider != null) {
            CharSequence label = provider.loadLabel(launcher.getPackageManager());
            if (!TextUtils.isEmpty(label)) return label;
        }
        return widget.providerName != null ? widget.providerName.getShortClassName() : "";
    }

    private static float dp(Launcher launcher, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                launcher.getResources().getDisplayMetrics());
    }
}
