package com.svaug.lecteurpdf

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.util.LruCache
import android.util.Size
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.ConcurrentHashMap

/**
 * Fournit les pages à la liste.
 * Chaque page est une ImageView ; l'image est "dessinée" (rendue) à la demande
 * en arrière-plan, puis gardée en cache pour ne pas la recalculer.
 *
 * @param sizes   taille de chaque page (pour réserver la bonne hauteur avant le rendu)
 * @param render  fonction qui rend la page n° i à la largeur donnée, puis rappelle
 *                le callback avec l'image (ou null si le rendu a été abandonné)
 */
class PdfPageAdapter(
    private val sizes: List<Size>,
    private val render: (page: Int, width: Int, onDone: (Bitmap?) -> Unit) -> Unit
) : RecyclerView.Adapter<PdfPageAdapter.PageHolder>() {

    class PageHolder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        var page = -1
    }

    /** Largeur d'affichage des pages (= largeur de la liste), fixée par l'activité. */
    var viewWidth = 1080

    /** Mode nuit : on inverse les couleurs (fond noir, texte blanc). */
    var nightMode = false
        set(value) { field = value; notifyDataSetChanged() }

    // Cache des images déjà rendues, limité à 1/4 de la mémoire de l'appli.
    // LruCache jette automatiquement les pages les moins récemment vues.
    private val cache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    private val pending = HashSet<Int>()   // pages en cours de rendu

    /** Pages actuellement affichées (lu aussi par le thread de rendu, d'où le type "concurrent"). */
    val boundPages: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    override fun getItemCount() = sizes.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val image = ImageView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100)
            scaleType = ImageView.ScaleType.FIT_XY
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        return PageHolder(image)
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        holder.page = position
        boundPages.add(position)

        // Hauteur = largeur × (proportions de la page)
        val size = sizes[position]
        holder.image.layoutParams.height = (viewWidth.toLong() * size.height / size.width).toInt()

        holder.image.colorFilter = if (nightMode) INVERT else null
        holder.image.setBackgroundColor(if (nightMode) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())

        val cached = cache.get(position)
        if (cached != null) {
            holder.image.setImageBitmap(cached)
        } else {
            holder.image.setImageDrawable(null)
            requestRender(position)
        }
    }

    override fun onViewRecycled(holder: PageHolder) {
        boundPages.remove(holder.page)
        holder.image.setImageDrawable(null)
    }

    private fun requestRender(position: Int) {
        if (!pending.add(position)) return  // déjà demandé
        // On rend 1,5× plus grand que l'écran pour que ce reste net quand on zoome un peu
        val width = (viewWidth * 1.5f).toInt().coerceAtMost(1800)
        render(position, width) { bitmap ->
            pending.remove(position)
            if (bitmap != null) {
                cache.put(position, bitmap)
                notifyItemChanged(position)
            }
        }
    }

    companion object {
        // Matrice qui inverse les couleurs (blanc ↔ noir)
        private val INVERT = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )))
    }
}
