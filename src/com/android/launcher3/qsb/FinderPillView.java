/*
 * Copyright (C) 2026 CaesiumOS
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

package com.android.launcher3.qsb;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.android.launcher3.R;
import com.android.launcher3.Reorderable;
import com.android.launcher3.dagger.LauncherComponentProvider;
import com.android.launcher3.util.MultiTranslateDelegate;
import com.android.launcher3.views.ActivityContext;

/**
 * Compact search pill shown above the hotseat icons. The view itself spans the search bar slot and
 * is transparent to touches; only the centred pill is clickable.
 */
public class FinderPillView extends FrameLayout implements Reorderable {

    private final MultiTranslateDelegate mTranslateDelegate = new MultiTranslateDelegate(this);
    private float mReorderBounceScale = 1f;

    public FinderPillView(Context context) {
        super(context);
        setId(R.id.search_container_hotseat);
        setClipChildren(false);
        setClipToPadding(false);

        TextView pill = new TextView(context);
        pill.setText(R.string.finder_pill_label);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pill.setTextColor(context.getColor(R.color.materialColorOnSurface));
        pill.setGravity(Gravity.CENTER);
        pill.setSingleLine(true);
        pill.setBackgroundResource(R.drawable.bg_finder_pill);
        pill.setElevation(dp(3));
        pill.setMinWidth(dp(112));
        pill.setPaddingRelative(dp(16), 0, dp(18), 0);

        Drawable icon = context.getDrawable(R.drawable.ic_allapps_search).mutate();
        icon.setTint(context.getColor(R.color.materialColorOnSurface));
        icon.setBounds(0, 0, dp(18), dp(18));
        pill.setCompoundDrawablesRelative(icon, null, null, null);
        pill.setCompoundDrawablePadding(dp(6));
        pill.setOnClickListener(this::launchSearch);

        addView(pill, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Opens the configured search app, the same target the default search bar falls back to. */
    private void launchSearch(View v) {
        OSEManager.OSEInfo info =
                LauncherComponentProvider.get(getContext()).getOseManager().getOseInfo().getValue();
        String pkg = info.getPkg();

        Intent intent = null;
        if (pkg != null) {
            intent = info.getSupportsSearchIntent()
                    ? new Intent(Intent.ACTION_SEARCH).setPackage(pkg)
                    : getContext().getPackageManager().getLaunchIntentForPackage(pkg);
        }
        if (intent == null) {
            intent = LauncherComponentProvider.get(getContext())
                    .getSearchRoleApi().getRoleConfigIntent();
        }
        if (intent == null) {
            intent = new Intent(Intent.ACTION_WEB_SEARCH);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);

        ActivityContext activityContext = ActivityContext.lookupContext(getContext());
        activityContext.startActivitySafely(v, intent, null);
    }

    @Override
    public MultiTranslateDelegate getTranslateDelegate() {
        return mTranslateDelegate;
    }

    @Override
    public float getReorderBounceScale() {
        return mReorderBounceScale;
    }

    @Override
    public void setReorderBounceScale(float scale) {
        mReorderBounceScale = scale;
        setScaleX(scale);
        setScaleY(scale);
    }
}
