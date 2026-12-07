package org.maun.messenger

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A cover is local to this installation and is never shared as a profile photo. */
object HomeCover {
    private const val PREFS = "maun_home"
    private const val HERO_ENABLED = "show_hero_image"

    fun isHeroEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(HERO_ENABLED, false)

    fun setHeroEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(HERO_ENABLED, enabled).apply()
    }

    private fun id(accountId: String): String = "home-cover:$accountId"

    /** A separately chosen cover wins; otherwise show the current profile photo. */
    suspend fun load(context: Context, accountId: String): Bitmap? = withContext(Dispatchers.IO) {
        if (accountId.isNotEmpty() && Avatars.hasShared(context, id(accountId))) {
            Avatars.loadShared(context, id(accountId))
        } else {
            Avatars.loadShared(context, Avatars.SELF)
        }
    }

    suspend fun choose(context: Context, accountId: String, uri: Uri): Boolean {
        require(accountId.isNotEmpty())
        return Avatars.save(context, id(accountId), uri)
    }

    /** Removes only the local cover; it does not change or share the profile photo. */
    suspend fun useProfile(context: Context, accountId: String) = withContext(Dispatchers.IO) {
        require(accountId.isNotEmpty())
        Avatars.remove(context, id(accountId))
    }
}
