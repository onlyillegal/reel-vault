package com.onlyillegal.reelvault.share

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.onlyillegal.reelvault.R
import com.onlyillegal.reelvault.data.db.VaultCategory

object DirectShareHelper {
    const val SHORTCUT_SFW = "direct_share_sfw"
    const val SHORTCUT_NSFW = "direct_share_nsfw"
    const val EXTRA_TARGET_CATEGORY = "extra_target_category"
    private const val SHARE_CATEGORY = "com.onlyillegal.reelvault.category.SHARE_TARGET"

    fun publishShortcuts(context: Context) {
        runCatching {
            val sfwShortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_SFW)
                .setShortLabel(context.getString(R.string.share_shortcut_sfw_short))
                .setLongLabel(context.getString(R.string.share_shortcut_sfw_long))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_sfw))
                .setCategories(setOf(SHARE_CATEGORY))
                .setLongLived(true)
                .setRank(0)
                .setIntent(
                    Intent(context, ShareReceiverActivity::class.java).apply {
                        action = Intent.ACTION_SEND
                        type = "text/plain"
                        putExtra(EXTRA_TARGET_CATEGORY, VaultCategory.SFW.name)
                    }
                )
                .build()

            val nsfwShortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_NSFW)
                .setShortLabel(context.getString(R.string.share_shortcut_nsfw_short))
                .setLongLabel(context.getString(R.string.share_shortcut_nsfw_long))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_nsfw))
                .setCategories(setOf(SHARE_CATEGORY))
                .setLongLived(true)
                .setRank(1)
                .setIntent(
                    Intent(context, ShareReceiverActivity::class.java).apply {
                        action = Intent.ACTION_SEND
                        type = "text/plain"
                        putExtra(EXTRA_TARGET_CATEGORY, VaultCategory.NSFW.name)
                    }
                )
                .build()

            ShortcutManagerCompat.pushDynamicShortcut(context, sfwShortcut)
            ShortcutManagerCompat.pushDynamicShortcut(context, nsfwShortcut)
        }
    }
}
