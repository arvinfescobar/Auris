package com.example.ui.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

private fun Intent.isStandardAppWidgetLifecycleAction(): Boolean {
    return when (action) {
        AppWidgetManager.ACTION_APPWIDGET_UPDATE,
        AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED,
        AppWidgetManager.ACTION_APPWIDGET_DELETED,
        AppWidgetManager.ACTION_APPWIDGET_ENABLED,
        AppWidgetManager.ACTION_APPWIDGET_DISABLED -> true
        else -> false
    }
}

class CinencciCompactWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = CinencciCompactWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = CinencciCompactWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            CinencciMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = CinencciCompactWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}

class CinencciCoverWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = CinencciCoverWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = CinencciCoverWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            CinencciMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = CinencciCoverWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}

class CinencciFrostWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = CinencciFrostWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = CinencciFrostWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            CinencciMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = CinencciFrostWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}

class CinencciStudioWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = CinencciStudioWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = try { goAsync() } catch (_: Throwable) { null }
        CinencciMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = CinencciStudioWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            CinencciMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = CinencciStudioWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}
