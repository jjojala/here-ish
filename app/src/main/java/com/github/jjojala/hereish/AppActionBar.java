// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.app.ActionBar;
import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.github.jjojala.hereish.nmea.StatusText;

final class AppActionBar {
    private AppActionBar() { }

    static void configure(Activity activity, int title, boolean upEnabled) {
        ActionBar actionBar = activity.getActionBar();
        if (actionBar == null) {
            return;
        }
        actionBar.setCustomView(R.layout.action_bar_header);
        View header = actionBar.getCustomView();
        ((TextView) header.findViewById(R.id.action_bar_title)).setText(title);
        ((TextView) header.findViewById(R.id.action_bar_version))
                .setText(StatusText.appVersion(BuildConfig.VERSION_NAME));
        actionBar.setTitle(title);
        actionBar.setDisplayShowTitleEnabled(false);
        actionBar.setDisplayShowHomeEnabled(false);
        actionBar.setDisplayHomeAsUpEnabled(upEnabled);
        header.setLayoutParams(new ActionBar.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START | Gravity.CENTER_VERTICAL));
        actionBar.setDisplayShowCustomEnabled(true);
    }
}
