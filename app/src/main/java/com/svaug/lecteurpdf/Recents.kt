package com.svaug.lecteurpdf

import android.content.Context
import android.net.Uri

/** Un fichier récemment ouvert : son adresse (Uri) et son nom affiché. */
data class RecentFile(val uri: Uri, val name: String)

/**
 * Petite "base de données" maison dans les SharedPreferences
 * (le stockage clé/valeur simple d'Android) :
 *  - la liste des fichiers récents
 *  - la dernière page lue pour chaque fichier
 */
object Recents {
    private const val PREFS = "lecteur_pdf"
    private const val KEY_LIST = "recents"
    private const val MAX = 15

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Lit la liste : une ligne par fichier, au format "uri<TAB>nom". */
    fun load(ctx: Context): List<RecentFile> =
        prefs(ctx).getString(KEY_LIST, "").orEmpty()
            .lines()
            .filter { it.contains('\t') }
            .map {
                val (uri, name) = it.split('\t', limit = 2)
                RecentFile(Uri.parse(uri), name)
            }

    /** Ajoute (ou remonte) un fichier en tête de liste. */
    fun add(ctx: Context, uri: Uri, name: String) {
        val clean = name.replace('\t', ' ').replace('\n', ' ')
        val list = load(ctx).filter { it.uri != uri }.toMutableList()
        list.add(0, RecentFile(uri, clean))
        save(ctx, list.take(MAX))
    }

    fun remove(ctx: Context, uri: Uri) = save(ctx, load(ctx).filter { it.uri != uri })

    private fun save(ctx: Context, list: List<RecentFile>) {
        val text = list.joinToString("\n") { "${it.uri}\t${it.name}" }
        prefs(ctx).edit().putString(KEY_LIST, text).apply()
    }

    // --- Dernière page lue (pour reprendre là où on s'était arrêté) ---
    fun getLastPage(ctx: Context, uri: Uri) = prefs(ctx).getInt("page_$uri", 0)
    fun setLastPage(ctx: Context, uri: Uri, page: Int) =
        prefs(ctx).edit().putInt("page_$uri", page).apply()

    // --- Mode nuit mémorisé d'une ouverture à l'autre ---
    fun isNightMode(ctx: Context) = prefs(ctx).getBoolean("night", false)
    fun setNightMode(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("night", on).apply()
}
