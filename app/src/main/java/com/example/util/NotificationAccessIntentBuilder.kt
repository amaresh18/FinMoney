package com.example.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.example.service.BankNotificationListenerService

/**
 * Builds the fastest, lowest-friction Android intent to grant Notification Listener access.
 *
 * - On Android 11+ (API 30+): deep-links directly to FinMoney's dedicated toggle screen via
 *   [Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS] + [Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME],
 *   so the user does NOT have to scroll through a list of all installed apps.
 * - On Android 10 and below (or OEM ROMs without detail handler): opens
 *   [Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS] with AOSP/Samsung/Pixel highlight extras
 *   so FinMoney is automatically scrolled into view and highlighted.
 * - Also provides a 1-tap App Info deep-link for unlocking Android 13+ "Restricted Settings" on sideloaded builds.
 */
object NotificationAccessIntentBuilder {

    const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
    const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"

    fun listenerComponentName(context: Context): ComponentName =
        ComponentName(context.applicationContext ?: context, BankNotificationListenerService::class.java)

    /**
     * Builds the direct detail intent on API 30+ when resolvable, otherwise falls back to
     * the highlighted Notification Listener settings list intent.
     */
    fun buildDirectNotificationListenerIntent(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
        canResolve: (Intent) -> Boolean = { intent ->
            try {
                intent.resolveActivity(context.packageManager) != null
            } catch (_: Exception) {
                false
            }
        }
    ): Intent {
        val componentFlat = listenerComponentName(context).flattenToString()

        if (sdkInt >= Build.VERSION_CODES.R) {
            val detailIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, componentFlat)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (canResolve(detailIntent)) {
                return detailIntent
            }
        }

        return buildHighlightedListIntent(componentFlat)
    }

    fun buildHighlightedListIntent(componentFlat: String): Intent {
        val highlightBundle = Bundle().apply {
            putString(EXTRA_FRAGMENT_ARG_KEY, componentFlat)
        }
        return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            putExtra(EXTRA_FRAGMENT_ARG_KEY, componentFlat)
            putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, highlightBundle)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Opens FinMoney's App Info screen so users on Android 13+ sideloaded APKs can tap
     * "⋮ -> Allow restricted settings" if Android greys out Notification Access.
     */
    fun buildAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /**
     * Launches the direct notification access screen with automatic graceful fallbacks.
     * Returns true if notification access settings (detail or list) was opened successfully.
     */
    fun launchDirectNotificationAccess(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        val primary = buildDirectNotificationListenerIntent(context, sdkInt)
        try {
            context.startActivity(primary)
            return true
        } catch (_: Exception) {
            // Fall through to highlighted list if direct detail failed unexpectedly on an OEM device
        }

        if (primary.action != Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) {
            val listFallback = buildHighlightedListIntent(listenerComponentName(context).flattenToString())
            try {
                context.startActivity(listFallback)
                return true
            } catch (_: Exception) {
                // Fall through to App Info
            }
        }

        return try {
            context.startActivity(buildAppDetailsIntent(context))
            false
        } catch (_: Exception) {
            false
        }
    }
}
