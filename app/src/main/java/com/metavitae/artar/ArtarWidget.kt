package com.metavitae.artar

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews

/**
 * The moving ARTAR.io icon as a home-screen widget (founder picked route A, 2026-11-28: Android app
 * icons cannot move). The launcher flips the 18 striped-picture frames itself, so the app never runs
 * in the background and nothing is refreshed on a timer. Tap opens the app the same way the icon does.
 * Redrawn after an install, a resize and a restore, because LightComm's widget lost its tap action
 * on the 8T's launcher in those moments.
 */
class ArtarWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            ?: Intent(ctx, IntroActivity::class.java)
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val v = RemoteViews(ctx.packageName, R.layout.widget_artar)
        v.setOnClickPendingIntent(R.id.widget_root, tap)
        v.setOnClickPendingIntent(R.id.widget_flip, tap)
        for (id in ids) mgr.updateAppWidget(id, v)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) redrawAll(ctx)
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) =
        onUpdate(ctx, mgr, intArrayOf(id))

    override fun onRestored(ctx: Context, oldIds: IntArray, newIds: IntArray) =
        onUpdate(ctx, AppWidgetManager.getInstance(ctx), newIds)

    private fun redrawAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        onUpdate(ctx, mgr, mgr.getAppWidgetIds(ComponentName(ctx, ArtarWidget::class.java)))
    }
}
