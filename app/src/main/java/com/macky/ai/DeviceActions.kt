package com.macky.ai

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import java.util.Locale

object DeviceActions {
    fun launchApp(ctx: Context, query: String): String {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0)
        val match = apps.firstOrNull { it.loadLabel(pm).toString().equals(query, ignoreCase = true) }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(query, ignoreCase = true) }
            ?: return "Mujhe '$query' naam ka installed app nahi mila."
        val label = match.loadLabel(pm).toString()
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "$label abhi open nahi ho sakta."
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "$label khol raha hoon."
    }

    fun openSettings(ctx: Context): String {
        ctx.startActivity(Intent(AndroidSettings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Settings khol di."
    }

    fun youtubeSearch(ctx: Context, query: String): String {
        val uri = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "YouTube par '$query' search khol raha hoon."
    }
}

object Commands {
    fun route(ctx: Context, input: String): String? {
        val t = input.trim()
        val lower = t.lowercase(Locale.ROOT)
        return try {
            when {
                lower.startsWith("open ") && lower.contains("setting") -> DeviceActions.openSettings(ctx)
                lower.startsWith("open ") -> DeviceActions.launchApp(ctx, t.substring(5).trim())
                lower.startsWith("youtube ") -> DeviceActions.youtubeSearch(ctx, t.substring(8).trim())
                else -> null
            }
        } catch (e: ActivityNotFoundException) {
            "Is device par ye action support nahi hai."
        } catch (e: Exception) {
            "Action fail ho gaya: ${e.message ?: "unknown error"}"
        }
    }
}
