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
    const val SHORTCUT_MUSIC = "direct_share_music"
    const val SHORTCUT_GALLERY = "direct_share_gallery"

    const val EXTRA_TARGET_CATEGORY = "extra_target_category"
    const val EXTRA_EXPORT_GALLERY_ONLY = "extra_export_gallery_only"

    private const val SHARE_CATEGORY = "com.onlyillegal.reelvault.category.SHARE_TARGET"

    fun publishShortcuts(context: Context) {
        runCatching {
            val sfwShortcut = buildShortcut(
                context = context,
                id = SHORTCUT_SFW,
                shortLabelRes = R.string.share_shortcut_sfw_short,
                longLabelRes = R.string.share_shortcut_sfw_long,
                iconRes = R.drawable.ic_shortcut_sfw,
                rank = 0,
                category = VaultCategory.SFW,
                exportToGalleryOnly = false
            )

            val nsfwShortcut = buildShortcut(
                context = context,
                id = SHORTCUT_NSFW,
                shortLabelRes = R.string.share_shortcut_nsfw_short,
                longLabelRes = R.string.share_shortcut_nsfw_long,
                iconRes = R.drawable.ic_shortcut_nsfw,
                rank = 1,
                category = VaultCategory.NSFW,
                exportToGalleryOnly = false
            )

            val musicShortcut = buildShortcut(
                context = context,
                id = SHORTCUT_MUSIC,
                shortLabelRes = R.string.share_shortcut_music_short,
                longLabelRes = R.string.share_shortcut_music_long,
                iconRes = R.drawable.ic_shortcut_music,
                rank = 2,
                category = VaultCategory.MUSIC,
                exportToGalleryOnly = false
            )

            val galleryShortcut = buildShortcut(
                context = context,
                id = SHORTCUT_GALLERY,
                shortLabelRes = R.string.share_shortcut_gallery_short,
                longLabelRes = R.string.share_shortcut_gallery_long,
                iconRes = R.drawable.ic_shortcut_gallery,
                rank = 3,
                category = VaultCategory.SFW,
                exportToGalleryOnly = true
            )

            // Replace dynamic shortcuts cleanly so all 4 share targets appear in exact rank order (0..3)
            ShortcutManagerCompat.setDynamicShortcuts(
                context,
                listOf(sfwShortcut, nsfwShortcut, musicShortcut, galleryShortcut)
            )
        }
    }

    private fun buildShortcut(
        context: Context,
        id: String,
        shortLabelRes: Int,
        longLabelRes: Int,
        iconRes: Int,
        rank: Int,
        category: VaultCategory,
        exportToGalleryOnly: Boolean
    ): ShortcutInfoCompat {
        return ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(shortLabelRes))
            .setLongLabel(context.getString(longLabelRes))
            .setIcon(IconCompat.createWithResource(context, iconRes))
            .setCategories(setOf(SHARE_CATEGORY))
            .setLongLived(true)
            .setRank(rank)
            .setIntent(
                Intent(context, ShareReceiverActivity::class.java).apply {
                    action = Intent.ACTION_SEND
                    type = "text/plain"
                    putExtra(EXTRA_TARGET_CATEGORY, category.name)
                    putExtra(EXTRA_EXPORT_GALLERY_ONLY, exportToGalleryOnly)
                }
            )
            .build()
    }
}
