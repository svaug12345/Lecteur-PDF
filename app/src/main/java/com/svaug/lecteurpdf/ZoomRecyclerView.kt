package com.svaug.lecteurpdf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.recyclerview.widget.RecyclerView

/**
 * Une RecyclerView (liste qui défile) à laquelle on ajoute le zoom :
 *  - pincer pour zoomer / dézoomer
 *  - double-tap pour zoomer ou revenir à 100 %
 *  - glisser pour se déplacer quand on est zoomé
 *
 * Principe : on ne change pas la taille des pages, on "grossit" simplement
 * le dessin de toute la liste (canvas.scale) et on la décale (posX, posY).
 */
class ZoomRecyclerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : RecyclerView(context, attrs) {

    /** Appelé lors d'un tap simple (pour afficher/cacher la barre du haut). */
    var onSingleTap: (() -> Unit)? = null

    private var scale = 1f      // 1 = 100 %
    private var posX = 0f       // décalage horizontal du dessin (≤ 0)
    private var posY = 0f       // décalage vertical du dessin (≤ 0)
    private var scaling = false // vrai pendant un pincement
    private val maxScale = 5f

    // Détecte le pincement à deux doigts
    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                scaling = true
                cancelListScroll()  // évite les sauts pendant le pincement
                return true
            }

            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomTo(scale * d.scaleFactor, d.focusX, d.focusY)
                return true
            }
        }).apply { isQuickScaleEnabled = false }  // le double-tap est géré plus bas

    /** Arrête le défilement en cours de la liste. */
    private fun cancelListScroll() {
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        super.onTouchEvent(cancel)
        cancel.recycle()
    }

    // Détecte tap, double-tap et glissement
    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap?.invoke(); return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoomTo(if (scale > 1.2f) 1f else 2.5f, e.x, e.y); return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scale <= 1f || scaling) return false
                // Gauche/droite : c'est nous qui déplaçons le dessin
                posX -= dx
                // Haut/bas : la liste défile normalement ; on ne décale le dessin
                // que quand elle est arrivée tout en haut ou tout en bas.
                if ((dy > 0 && !canScrollVertically(1)) || (dy < 0 && !canScrollVertically(-1))) {
                    posY -= dy
                }
                clamp(); invalidate()
                return false
            }
        })

    /** Zoome jusqu'à [newScale] en gardant le point (fx, fy) sous le doigt. */
    private fun zoomTo(newScale: Float, fx: Float, fy: Float) {
        val s = newScale.coerceIn(1f, maxScale)
        val ratio = s / scale
        posX = fx - (fx - posX) * ratio
        posY = fy - (fy - posY) * ratio
        scale = s
        clamp(); invalidate()
    }

    /** Empêche de sortir des bords du document. */
    private fun clamp() {
        posX = posX.coerceIn(width - width * scale, 0f)
        posY = posY.coerceIn(height - height * scale, 0f)
    }

    /** Ordonnée (dans la liste non zoomée) du milieu de ce qu'on voit à l'écran. */
    fun visibleCenterY() = (height / 2f - posY) / scale

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clamp()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(ev)
        gestureDetector.onTouchEvent(ev)

        val action = ev.actionMasked
        if (scaling) {
            // Fin du geste : on repasse en mode normal au prochain toucher
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) scaling = false
            return true
        }

        // On "dézoome" les coordonnées du doigt avant de les donner à la liste :
        // ainsi, quand on est zoomé, la page suit exactement le doigt.
        val copy = MotionEvent.obtain(ev)
        copy.transform(Matrix().apply { setScale(1f / scale, 1f / scale) })
        super.onTouchEvent(copy)
        copy.recycle()
        return true
    }

    // Dessin : on applique le décalage puis l'agrandissement, puis on dessine la liste
    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(posX, posY)
        canvas.scale(scale, scale)
        super.dispatchDraw(canvas)
        canvas.restore()
    }
}
