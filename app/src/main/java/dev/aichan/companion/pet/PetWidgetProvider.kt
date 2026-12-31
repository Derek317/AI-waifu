package dev.aichan.companion.pet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews
import androidx.annotation.StringRes
import dev.aichan.companion.MainActivity
import dev.aichan.companion.R
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.core.state.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime

class PetWidgetProvider : AppWidgetProvider() {
    // Every half hour too (pet_widget_info.xml): if the process died in the middle of a reply, that starts it again,
    // and CompanionBus.init has then turned the old state into idle before this runs.
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        ids.forEach { render(context, manager, it, CompanionBus.snapshot.value) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        render(context, manager, id, CompanionBus.snapshot.value)

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Called once per process by CompanionApp. */
        fun start(context: Context) {
            val app = context.applicationContext
            scope.launch {
                // A StateFlow only hands over the latest value, so the pause limits how often we redraw.
                CompanionBus.snapshot.collect { snapshot ->
                    runCatching {
                        val manager = AppWidgetManager.getInstance(app)
                        manager.getAppWidgetIds(ComponentName(app, PetWidgetProvider::class.java))
                            .forEach { render(app, manager, it, snapshot) }
                    }
                    delay(500)
                }
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int, snapshot: Snapshot) {
            val views = RemoteViews(context.packageName, R.layout.pet_widget)
            val options = manager.getAppWidgetOptions(id)
            val density = context.resources.displayMetrics.density
            fun px(key: String) = (options.getInt(key).takeIf { it > 0 } ?: 110) * density
            // Capped so the bitmap stays far below the RemoteViews memory limit.
            val width = px(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toInt().coerceAtMost(480)
            val height = px(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toInt().coerceAtMost(480)

            val pose = PoseMap.pick(
                snapshot.state, LocalTime.now().hour, 0, null, PoseStore.poses(context, snapshot.characterId),
            )
            PoseStore.load(context, snapshot.characterId, pose, width, height)
                ?.let { views.setImageViewBitmap(R.id.pet_widget_image, it) }
            views.setTextViewText(R.id.pet_widget_name, PoseStore.name(context, snapshot.characterId))
            views.setTextViewText(R.id.pet_widget_status, context.getString(snapshot.state.label))
            views.setTextViewText(R.id.pet_widget_line, snapshot.lastLine.take(200))
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context, 0, MainActivity.openChatIntent(context),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            manager.updateAppWidget(id, views)
        }
    }
}

/** What she is doing, in words. */
@get:StringRes
internal val CompanionState.label
    get() = when (this) {
        CompanionState.IDLE -> R.string.pet_status_idle
        CompanionState.LISTENING -> R.string.pet_status_listening
        CompanionState.THINKING -> R.string.pet_status_thinking
        CompanionState.SPEAKING -> R.string.pet_status_speaking
        CompanionState.HAPPY -> R.string.pet_status_happy
        CompanionState.OOPS -> R.string.pet_status_oops
        CompanionState.SLEEPING -> R.string.pet_status_sleeping
    }
