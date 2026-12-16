package com.example.ui.theme.materialyou

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Manages runtime switching of the Cinencci Android launcher icon via <activity-alias> entries.
 * Preserves app package identity, shortcuts, VIEW audio intent filters, and all local user data.
 */
object AppIconSwitcher {

    fun getCurrentVariant(context: Context): AppIconVariant {
        val pm = context.packageManager
        for (variant in AppIconVariant.entries) {
            val cn = ComponentName(context.packageName, variant.aliasClassName)
            val state = try {
                pm.getComponentEnabledSetting(cn)
            } catch (_: Throwable) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            }
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                return variant
            }
        }
        return AppIconVariant.DEFAULT
    }

    fun applyVariant(context: Context, target: AppIconVariant): Boolean {
        val appCtx = context.applicationContext ?: context
        val pm = appCtx.packageManager
        return try {
            // Enable the target launcher alias first so the launcher always resolves at least one active entry.
            val targetCn = ComponentName(appCtx.packageName, target.aliasClassName)
            pm.setComponentEnabledSetting(
                targetCn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            for (variant in AppIconVariant.entries) {
                if (variant != target) {
                    val otherCn = ComponentName(appCtx.packageName, variant.aliasClassName)
                    pm.setComponentEnabledSetting(
                        otherCn,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
