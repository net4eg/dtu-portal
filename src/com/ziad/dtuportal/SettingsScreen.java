package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Language, appearance, glass, app lock, reminders and updates. */
final class SettingsScreen {

    /** The update offer on screen right now; it belongs to this section, not to the activity. */
    private static final class State {
        String version = "";
        String url = "";
        boolean bindingLockSwitch;
    }

    private SettingsScreen() {
    }

    /** Builds the section once; the tab host keeps this view. */
    static View create(final Activity host) {
        final View root = LayoutInflater.from(host).inflate(R.layout.content_settings, null, false);
        final State state = new State();
        root.setTag(state);
        if (PreviewCountdown.INCLUDED) {
            PreviewCountdown.bind(host, root);
        }

        TextView honesty = (TextView) root.findViewById(R.id.glass_desc);
        boolean glassSupported = Glass.deviceSupports(host);
        if (honesty != null) {
            if (!glassSupported) {
                honesty.setText(R.string.glass_unsupported);
            } else {
                honesty.setText(Glass.isBlurAvailable()
                        ? R.string.glass_desc_blur : R.string.glass_desc_frost);
            }
        }

        // The hero names this copy of the app: its own version, straight from the build.
        TextView heroVersion = (TextView) root.findViewById(R.id.hero_version);
        if (heroVersion != null) {
            String name = BuildConfig.VERSION_NAME == null ? "" : BuildConfig.VERSION_NAME.trim();
            if (name.length() > 0 && !name.startsWith("v")) {
                name = "v" + name;
            }
            heroVersion.setText(name);
        }

        final TextView langEn = (TextView) root.findViewById(R.id.lang_en);
        final TextView langAr = (TextView) root.findViewById(R.id.lang_ar);
        final TextView appSystem = (TextView) root.findViewById(R.id.app_system);
        final TextView appLight = (TextView) root.findViewById(R.id.app_light);
        final TextView appDark = (TextView) root.findViewById(R.id.app_dark);
        final TextView glassSolid = (TextView) root.findViewById(R.id.glass_solid);
        final TextView glassLight = (TextView) root.findViewById(R.id.glass_light);
        final TextView glassFull = (TextView) root.findViewById(R.id.glass_full);

        if (!glassSupported) {
            // No choice to offer: the phone keeps the plain surface, and the line above says why.
            View choices = root.findViewById(R.id.glass_choices);
            if (choices != null) {
                choices.setVisibility(View.GONE);
            }
        }
        glassSolid.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setGlass(host, root, Glass.SOLID);
            }
        });
        glassLight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setGlass(host, root, Glass.LIGHT);
            }
        });
        glassFull.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setGlass(host, root, Glass.FULL);
            }
        });
        appSystem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance(host, LocaleManager.SYSTEM);
            }
        });
        appLight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance(host, LocaleManager.LIGHT);
            }
        });
        appDark.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAppearance(host, LocaleManager.DARK);
            }
        });

        final TextView appLockDesc = (TextView) root.findViewById(R.id.app_lock_desc);
        final Switch appLockSwitch = (Switch) root.findViewById(R.id.app_lock_switch);
        final TextView updateStatus = (TextView) root.findViewById(R.id.update_status);
        final View updateNow = root.findViewById(R.id.btn_update_now);
        updateNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.downloadAndInstall(host, state.version, state.url);
            }
        });

        TextView versionView = (TextView) root.findViewById(R.id.current_version);
        versionView.setText(host.getString(R.string.current_version,
                UpdateChecker.displayVersion(host)));

        final Switch autoCheckSwitch = (Switch) root.findViewById(R.id.auto_check_switch);
        if (autoCheckSwitch != null) {
            autoCheckSwitch.setChecked(UpdateChecker.autoCheck(host));
            autoCheckSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    UpdateChecker.setAutoCheck(host, isChecked);
                }
            });
        }

        root.findViewById(R.id.btn_check_updates).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                updateStatus.setText(R.string.update_status_checking);
                setHeroUpdate(root, R.string.hero_update_checking);
                updateNow.setVisibility(View.GONE);
                UpdateChecker.checkNow(host, new UpdateChecker.Listener() {
                    @Override
                    public void onResult(int status, String latestVersion, String downloadUrl) {
                        showUpdateStatus(host, root, updateStatus, updateNow, state, status,
                                latestVersion, downloadUrl);
                    }
                });
            }
        });

        langEn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchLanguage(host, LocaleManager.EN);
            }
        });
        langAr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchLanguage(host, LocaleManager.AR);
            }
        });

        appLockDesc.setText(AppLock.describeMethods(host));
        state.bindingLockSwitch = true;
        appLockSwitch.setChecked(AppLock.isEnabled(host));
        state.bindingLockSwitch = false;
        appLockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (state.bindingLockSwitch) {
                    return;
                }
                if (isChecked) {
                    if (!AppLock.isDeviceSecure(host)) {
                        state.bindingLockSwitch = true;
                        appLockSwitch.setChecked(false);
                        state.bindingLockSwitch = false;
                        Toast.makeText(host, R.string.app_lock_needs_pin, Toast.LENGTH_LONG).show();
                        return;
                    }
                    AppLock.setEnabled(host, true);
                } else {
                    AppLock.setEnabled(host, false);
                }
                appLockDesc.setText(AppLock.describeMethods(host));
                paintLockMode(host, root);
                paintStateChips(host, root);
            }
        });

        final int[] modeIds = {R.id.lock_mode_0, R.id.lock_mode_1, R.id.lock_mode_2,
                R.id.lock_mode_3, R.id.lock_mode_4};
        for (int i = 0; i < modeIds.length; i++) {
            final int mode = i;
            View row = root.findViewById(modeIds[i]);
            if (row == null) {
                continue;
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppLock.setMode(host, mode);
                    paintLockMode(host, root);
                }
            });
        }
        paintLockMode(host, root);

        final TextView sessionStatus = (TextView) root.findViewById(R.id.session_status);
        if (sessionStatus != null) {
            sessionStatus.setText(SessionVault.anySaved(host)
                    ? R.string.session_status_saved : R.string.session_status_none);
        }
        final Switch rememberSwitch = (Switch) root.findViewById(R.id.remember_switch);
        if (rememberSwitch != null) {
            rememberSwitch.setChecked(SessionVault.rememberEnabled(host));
            rememberSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    SessionVault.setRememberEnabled(host, isChecked);
                }
            });
        }
        View clearSession = root.findViewById(R.id.btn_clear_session);
        if (clearSession != null) {
            clearSession.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppDialog.show(host, host.getString(R.string.session_clear_title),
                            host.getString(R.string.session_clear_body),
                            host.getString(R.string.session_clear_confirm), new AppDialog.Action() {
                                @Override
                                public void run() {
                                    SessionVault.clearAll(host);
                                    if (sessionStatus != null) {
                                        sessionStatus.setText(R.string.session_status_none);
                                    }
                                    Toast.makeText(host, R.string.session_cleared,
                                            Toast.LENGTH_SHORT).show();
                                }
                            }, host.getString(R.string.cancel), null);
                }
            });
        }

        final Switch datesSwitch = (Switch) root.findViewById(R.id.dates_switch);
        datesSwitch.setChecked(Dates.enabled(host));
        datesSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Dates.setEnabled(host, isChecked);
            }
        });

        View clearCache = root.findViewById(R.id.btn_clear_cache);
        if (clearCache != null) {
            clearCache.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FileCache.clear(host);
                    paintCache(host, root);
                    Toast.makeText(host, R.string.files_cache_cleared, Toast.LENGTH_SHORT).show();
                }
            });
        }
        paintCache(host, root);

        View resetData = root.findViewById(R.id.btn_reset_data);
        if (resetData != null) {
            resetData.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DataUsage.reset(host);
                    paintData(host, root);
                    Toast.makeText(host, R.string.data_reset_done, Toast.LENGTH_SHORT).show();
                }
            });
        }
        paintData(host, root);

        View addWidget = root.findViewById(R.id.btn_add_widget);
        if (addWidget != null) {
            addWidget.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    WidgetPinner.request(host, root);
                }
            });
        }

        root.findViewById(R.id.btn_enable_exact).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = Dates.exactSettingsIntent(host);
                if (intent == null) {
                    Toast.makeText(host, R.string.exact_unavailable, Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    host.startActivity(intent);
                } catch (Throwable t) {
                    Toast.makeText(host, R.string.exact_unavailable, Toast.LENGTH_SHORT).show();
                }
            }
        });

        paintLanguageSwitch(host, root);
        paintAppearanceSwitch(host, root);
        paintGlassSwitch(host, root);
        paintExactAlarm(host, root);
        paintPermissions(host, root);
        paintStateChips(host, root);
        paintValues(host, root);
        return root;
    }

    /** Says plainly whether reminders can fire at the exact minute on this phone. */
    static void refresh(Activity host, View root) {
        if (root == null) {
            return;
        }
        paintExactAlarm(host, root);
        paintPermissions(host, root);
        paintCache(host, root);
        paintStateChips(host, root);
        paintValues(host, root);
        TextView sessionStatus = (TextView) root.findViewById(R.id.session_status);
        if (sessionStatus != null) {
            sessionStatus.setText(SessionVault.anySaved(host)
                    ? R.string.session_status_saved : R.string.session_status_none);
        }
    }

    /** What the app itself downloaded this month, and what it was. */
    private static void paintData(Activity host, View root) {
        TextView total = (TextView) root.findViewById(R.id.data_total);
        TextView split = (TextView) root.findViewById(R.id.data_split);
        if (total == null || split == null) {
            return;
        }
        long files = DataUsage.files(host);
        long updates = DataUsage.updates(host);
        total.setText(host.getString(R.string.data_total,
                android.text.format.Formatter.formatShortFileSize(host, files + updates)));
        split.setText(host.getString(R.string.data_split,
                android.text.format.Formatter.formatShortFileSize(host, files),
                android.text.format.Formatter.formatShortFileSize(host, updates)));
        TextView value = (TextView) root.findViewById(R.id.data_value);
        if (value != null) {
            value.setText(android.text.format.Formatter.formatShortFileSize(host, files + updates));
        }
    }

    /** How much room the file copies take, said in plain numbers. */
    private static void paintCache(Activity host, View root) {
        TextView size = (TextView) root.findViewById(R.id.files_cache_size);
        if (size == null) {
            return;
        }
        long bytes = FileCache.bytes(host);
        TextView value = (TextView) root.findViewById(R.id.cache_value);
        if (value != null) {
            value.setText(bytes <= 0L
                    ? host.getString(R.string.files_cache_none)
                    : android.text.format.Formatter.formatShortFileSize(host, bytes));
        }
        if (bytes <= 0L) {
            size.setText(R.string.files_cache_empty);
        } else if (bytes < 1024L * 1024L) {
            size.setText(host.getString(R.string.files_cache_size_kb, bytes / 1024L));
        } else {
            size.setText(host.getString(R.string.files_cache_size_mb,
                    String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0))));
        }
    }

    private static void paintExactAlarm(Activity host, View root) {
        boolean allowed = Dates.exactAllowed(host);
        TextView title = (TextView) root.findViewById(R.id.exact_title);
        TextView desc = (TextView) root.findViewById(R.id.exact_desc);
        View button = root.findViewById(R.id.btn_enable_exact);
        title.setText(allowed ? R.string.exact_title : R.string.exact_action_required);
        title.setTextColor(host.getResources().getColor(
                allowed ? R.color.text_primary : R.color.warn_text, host.getTheme()));
        desc.setText(allowed ? R.string.exact_on : R.string.exact_off);
        root.findViewById(R.id.exact_enabled_chip).setVisibility(allowed ? View.VISIBLE : View.GONE);
        button.setVisibility(allowed ? View.GONE : View.VISIBLE);
    }

    /**
     * The two answers Android holds about this app, shown as they are, each one a tap away
     * from being changed: notifications allowed, and whether battery saving may hold the
     * hourly check back.
     */
    private static void paintPermissions(final Activity host, View root) {
        TextView notifState = (TextView) root.findViewById(R.id.perm_notif_state);
        if (notifState != null) {
            notifState.setText(Permissions.notificationsAllowed(host)
                    ? R.string.perm_notif_on : R.string.perm_notif_off);
        }
        View notifRow = root.findViewById(R.id.perm_notif_row);
        if (notifRow != null) {
            notifRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        host.startActivity(Permissions.notificationSettings(host));
                    } catch (Throwable t) {
                        Toast.makeText(host, R.string.perm_notif_off, Toast.LENGTH_LONG).show();
                    }
                }
            });
        }
        TextView batteryState = (TextView) root.findViewById(R.id.perm_battery_state);
        if (batteryState != null) {
            batteryState.setText(Permissions.batteryExempt(host)
                    ? R.string.perm_battery_on : R.string.perm_battery_off);
        }
        View batteryRow = root.findViewById(R.id.perm_battery_row);
        if (batteryRow != null) {
            batteryRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Permissions.openBatterySettings(host);
                }
            });
        }
    }

    /** The three states the hero carries, straight from the phone's own answers. */
    private static void paintStateChips(Activity host, View root) {
        paintChip(root, R.id.hero_notif_state, R.id.hero_notif_dot,
                Permissions.notificationsAllowed(host), R.string.chip_on, R.string.chip_off);
        paintChip(root, R.id.hero_check_state, R.id.hero_check_dot,
                Permissions.batteryExempt(host), R.string.chip_running, R.string.chip_stopped);
        paintChip(root, R.id.hero_lock_state, R.id.hero_lock_dot,
                AppLock.isEnabled(host), R.string.chip_locked, R.string.chip_unlocked);
    }

    private static void paintChip(View root, int textId, int dotId, boolean on,
                                  int onText, int offText) {
        TextView text = (TextView) root.findViewById(textId);
        if (text != null) {
            text.setText(on ? onText : offText);
        }
        View dot = root.findViewById(dotId);
        if (dot != null) {
            dot.setBackgroundResource(on ? R.drawable.bg_dot_on : R.drawable.bg_dot_off);
        }
    }

    /** The value shown at the trailing edge of each row. */
    private static void paintValues(Activity host, View root) {
        setValue(root, R.id.lang_value,
                LocaleManager.EN.equals(LocaleManager.getLanguage(host))
                        ? R.string.lang_en : R.string.lang_ar);
        String appearance = LocaleManager.getAppearance(host);
        setValue(root, R.id.appearance_value,
                LocaleManager.LIGHT.equals(appearance) ? R.string.app_light
                        : LocaleManager.DARK.equals(appearance) ? R.string.app_dark
                        : R.string.app_system);
        boolean glassSupported = Glass.deviceSupports(host);
        int level = Glass.level(host);
        setValue(root, R.id.glass_value,
                level == Glass.SOLID ? R.string.glass_solid
                        : level == Glass.LIGHT ? R.string.glass_light : R.string.glass_full);
        TextView glassValue = (TextView) root.findViewById(R.id.glass_value);
        if (glassValue != null) {
            // No glass on this phone: the row says why, so the value would only contradict it.
            glassValue.setVisibility(glassSupported ? View.VISIBLE : View.GONE);
        }
        setValue(root, R.id.notif_value,
                Permissions.notificationsAllowed(host) ? R.string.chip_on : R.string.chip_off);
        setValue(root, R.id.battery_value,
                Permissions.batteryExempt(host) ? R.string.battery_value_on
                        : R.string.battery_value_off);
    }

    private static void setValue(View root, int id, int text) {
        TextView view = (TextView) root.findViewById(id);
        if (view != null) {
            view.setText(text);
        }
    }

    /** The hero's update pill, which must never claim more than the last check found. */
    private static void setHeroUpdate(View root, int text) {
        TextView pill = (TextView) root.findViewById(R.id.hero_update_state);
        if (pill != null) {
            pill.setText(text);
        }
    }

    private static void showUpdateStatus(Activity host, View root, TextView updateStatus,
                                         View updateNow, State state, int status,
                                         String latestVersion, String downloadUrl) {
        if (updateStatus == null) {
            return;
        }
        switch (status) {
            case UpdateChecker.STATUS_AVAILABLE:
                updateStatus.setText(host.getString(R.string.update_status_available,
                        UpdateChecker.prettyVersion(latestVersion)));
                state.version = latestVersion;
                state.url = downloadUrl;
                updateNow.setVisibility(downloadUrl.length() > 0 ? View.VISIBLE : View.GONE);
                TextView pill = (TextView) root.findViewById(R.id.hero_update_state);
                if (pill != null) {
                    pill.setText(host.getString(R.string.hero_update_available,
                            UpdateChecker.prettyVersion(latestVersion)));
                }
                break;
            case UpdateChecker.STATUS_UP_TO_DATE:
                updateStatus.setText(R.string.update_status_uptodate);
                setHeroUpdate(root, R.string.hero_update_current);
                break;
            case UpdateChecker.STATUS_DISABLED:
                updateStatus.setText(R.string.update_status_disabled);
                setHeroUpdate(root, R.string.hero_update_disabled);
                break;
            default:
                updateStatus.setText(R.string.update_status_failed);
                setHeroUpdate(root, R.string.hero_update_failed);
                break;
        }
    }

    private static void switchLanguage(Activity host, String language) {
        LocaleManager.setLanguage(host, language);
        host.recreate();
    }

    private static void switchAppearance(Activity host, String appearance) {
        if (appearance.equals(LocaleManager.getAppearance(host))) {
            return;
        }
        LocaleManager.setAppearance(host, appearance);
        host.recreate();
    }

    private static void paintLanguageSwitch(Activity host, View root) {
        String stored = LocaleManager.getLanguage(host);
        TextView langEn = (TextView) root.findViewById(R.id.lang_en);
        TextView langAr = (TextView) root.findViewById(R.id.lang_ar);
        TextView selected = LocaleManager.EN.equals(stored) ? langEn : langAr;
        for (TextView view : new TextView[]{langEn, langAr}) {
            if (view == null) {
                continue;
            }
            boolean on = view == selected;
            view.setBackgroundResource(on ? R.drawable.bg_pill_active : android.R.color.transparent);
            view.setTextColor(host.getResources().getColor(
                    on ? R.color.on_brand : R.color.text_secondary, host.getTheme()));
        }
    }

    private static void paintAppearanceSwitch(Activity host, View root) {
        String current = LocaleManager.getAppearance(host);
        paintSegment(host, (TextView) root.findViewById(R.id.app_system),
                LocaleManager.SYSTEM.equals(current));
        paintSegment(host, (TextView) root.findViewById(R.id.app_light),
                LocaleManager.LIGHT.equals(current));
        paintSegment(host, (TextView) root.findViewById(R.id.app_dark),
                LocaleManager.DARK.equals(current));
    }

    private static void paintSegment(Activity host, TextView view, boolean selected) {
        if (view == null) {
            return;
        }
        if (selected) {
            view.setBackgroundResource(R.drawable.bg_pill_active);
            view.setTextColor(host.getResources().getColor(R.color.on_brand, host.getTheme()));
        } else {
            view.setBackgroundResource(android.R.color.transparent);
            view.setTextColor(host.getResources().getColor(R.color.text_secondary,
                    host.getTheme()));
        }
    }

    /** Saves the level and repaints the screen on the spot, no relaunch. */
    private static void setGlass(Activity host, View root, int level) {
        Glass.set(host, level);
        Glass.apply(host, root);
        paintGlassSwitch(host, root);
        paintValues(host, root);
    }

    /**
     * Shows the five moments only while the lock is on, and marks the chosen one with the same
     * pill the other choices in this screen use.
     */
    private static void paintLockMode(Activity host, View root) {
        View block = root.findViewById(R.id.lock_mode_block);
        boolean on = AppLock.isEnabled(host);
        if (block != null) {
            block.setVisibility(on ? View.VISIBLE : View.GONE);
        }
        if (!on) {
            return;
        }
        int[] ids = {R.id.lock_mode_0, R.id.lock_mode_1, R.id.lock_mode_2,
                R.id.lock_mode_3, R.id.lock_mode_4};
        int mode = AppLock.getMode(host);
        for (int i = 0; i < ids.length; i++) {
            TextView view = (TextView) root.findViewById(ids[i]);
            if (view == null) {
                continue;
            }
            boolean selected = i == mode;
            view.setBackgroundResource(selected ? R.drawable.bg_pill_active
                    : android.R.color.transparent);
            view.setTextColor(host.getResources().getColor(
                    selected ? R.color.on_brand : R.color.text_secondary, host.getTheme()));
        }
    }

    private static void paintGlassSwitch(Activity host, View root) {
        int level = Glass.level(host);
        TextView[] views = {(TextView) root.findViewById(R.id.glass_solid),
                (TextView) root.findViewById(R.id.glass_light),
                (TextView) root.findViewById(R.id.glass_full)};
        int[] levels = {Glass.SOLID, Glass.LIGHT, Glass.FULL};
        for (int i = 0; i < views.length; i++) {
            if (views[i] == null) {
                continue;
            }
            boolean on = levels[i] == level;
            views[i].setBackgroundResource(on ? R.drawable.bg_pill_active
                    : android.R.color.transparent);
            views[i].setTextColor(host.getResources().getColor(
                    on ? R.color.on_brand : R.color.text_secondary, host.getTheme()));
        }
    }
}
