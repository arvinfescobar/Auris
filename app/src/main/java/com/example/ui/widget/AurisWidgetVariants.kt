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

class AurisCompactWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        AurisMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = AurisCompactWidgetProvider::class.java,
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
        AurisMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = AurisCompactWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            AurisMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = AurisCompactWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}

class AurisCoverWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        AurisMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = AurisCoverWidgetProvider::class.java,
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
        AurisMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = AurisCoverWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            AurisMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = AurisCoverWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}

class AurisFrostWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        AurisMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = AurisFrostWidgetProvider::class.java,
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
        AurisMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = AurisFrostWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            AurisMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = AurisFrostWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}

class AurisStudioWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        AurisMusicWidgetProvider.handleWidgetUpdate(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetIds = appWidgetIds,
            providerClass = AurisStudioWidgetProvider::class.java,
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
        AurisMusicWidgetProvider.handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = AurisStudioWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (!intent.isStandardAppWidgetLifecycleAction()) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            AurisMusicWidgetProvider.handleWidgetReceive(
                context = context,
                providerClass = AurisStudioWidgetProvider::class.java,
                pendingResult = pending
            )
        }
    }
}
