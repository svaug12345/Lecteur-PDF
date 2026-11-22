package com.svaug.lecteurpdf

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.text.InputType
import android.util.Size
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors

/**
 * L'écran de lecture. C'est lui qu'Android ouvre quand on touche un PDF.
 *
 * On utilise PdfRenderer, le moteur PDF intégré à Android :
 * aucune bibliothèque externe, aucune pub, aucun accès Internet.
 */
class ViewerActivity : AppCompatActivity() {

    private lateinit var recycler: ZoomRecyclerView
    private lateinit var toolbar: MaterialToolbar
    private lateinit var pageIndicator: TextView
    private lateinit var progress: ProgressBar
    private lateinit var layoutManager: LinearLayoutManager

    // PdfRenderer n'aime pas être utilisé par plusieurs threads à la fois :
    // on fait donc TOUT le travail PDF sur un seul thread d'arrière-plan.
    private val pdfThread = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var renderer: PdfRenderer? = null
    private var fileDescriptor: ParcelFileDescriptor? = null
    @Volatile private var closed = false

    private var adapter: PdfPageAdapter? = null
    private var docUri: Uri? = null
    private var pageCount = 0
    private var barsVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_viewer)

        recycler = findViewById(R.id.recycler)
        toolbar = findViewById(R.id.toolbar)
        pageIndicator = findViewById(R.id.pageIndicator)
        progress = findViewById(R.id.progress)

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        handleSystemBars()

        layoutManager = LinearLayoutManager(this)
        recycler.layoutManager = layoutManager
        recycler.itemAnimator = null  // pas d'animation quand une page finit de se dessiner
        // Petit espace gris entre les pages
        val gap = (6 * resources.displayMetrics.density).toInt()
        recycler.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(out: Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                out.bottom = gap
            }
        })
        recycler.onSingleTap = { toggleBars() }
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = updateIndicator()
        })
        pageIndicator.setOnClickListener { askPage() }

        // Récupère le fichier à ouvrir, selon comment on a été lancé
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> intent.data
        }
        if (uri == null) {
            Toast.makeText(this, "Aucun fichier à ouvrir", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        docUri = uri

        // Si l'appli qui nous envoie le fichier l'autorise, on garde l'accès pour les récents
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) { }

        // On attend que la liste soit mesurée pour connaître sa largeur
        recycler.post { loadDocument(uri) }
    }

    /**
     * Android 15 affiche l'appli sous la barre d'état et la barre de navigation.
     * On décale donc la barre d'outils, la liste et le numéro de page en conséquence.
     */
    private fun handleSystemBars() {
        val root = findViewById<FrameLayout>(R.id.root)
        val tv = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        val actionBarHeight = resources.getDimensionPixelSize(tv.resourceId)
        val margin = (24 * resources.displayMetrics.density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            toolbar.updatePadding(top = bars.top)
            recycler.updatePadding(top = bars.top + actionBarHeight, bottom = bars.bottom)
            (pageIndicator.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = bars.bottom + margin
            pageIndicator.requestLayout()
            insets
        }
    }

    /** Ouvre le PDF en arrière-plan (ça peut prendre un moment pour un gros fichier). */
    private fun loadDocument(uri: Uri) {
        val name = queryName(uri)
        toolbar.title = name
        progress.visibility = View.VISIBLE

        pdfThread.execute {
            try {
                val pfd = openSeekable(uri)
                val r = PdfRenderer(pfd)
                // On lit la taille de chaque page (rapide, sans la dessiner)
                val sizes = (0 until r.pageCount).map { i ->
                    val page = r.openPage(i)
                    try { Size(page.width, page.height) } finally { page.close() }
                }
                mainHandler.post {
                    if (closed) { r.close(); pfd.close(); return@post }
                    fileDescriptor = pfd
                    renderer = r
                    onDocumentReady(uri, name, sizes)
                }
            } catch (e: SecurityException) {
                showError("Ce PDF est protégé par un mot de passe, il ne peut pas être ouvert ici.")
            } catch (e: Exception) {
                showError("Impossible d'ouvrir ce fichier (${e.message})")
            }
        }
    }

    private fun onDocumentReady(uri: Uri, name: String, sizes: List<Size>) {
        progress.visibility = View.GONE
        pageCount = sizes.size

        // On l'ajoute aux récents seulement si on pourra le rouvrir plus tard
        val canReopen = uri.scheme == "file" ||
            contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        if (canReopen) Recents.add(this, uri, name)

        adapter = PdfPageAdapter(sizes, ::renderPage).also {
            it.viewWidth = recycler.width
            it.nightMode = Recents.isNightMode(this)
        }
        recycler.adapter = adapter

        // Reprend à la dernière page lue
        val last = Recents.getLastPage(this, uri)
        if (last in 1 until pageCount) layoutManager.scrollToPositionWithOffset(last, 0)

        pageIndicator.visibility = View.VISIBLE
        recycler.post { updateIndicator() }
    }

    /** Dessine une page dans une image, sur le thread PDF. */
    private fun renderPage(index: Int, width: Int, onDone: (Bitmap?) -> Unit) {
        pdfThread.execute {
            val r = renderer
            // Si on a déjà fait défiler loin de cette page, inutile de la dessiner
            val wanted = adapter?.boundPages?.contains(index) == true
            val bitmap = if (r == null || closed || !wanted) null else try {
                val page = r.openPage(index)
                try {
                    val height = (width.toLong() * page.height / page.width).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)  // fond blanc (les PDF sont souvent transparents)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                } finally { page.close() }
            } catch (e: Exception) { null }
            mainHandler.post { if (!closed) onDone(bitmap) }
        }
    }

    /**
     * PdfRenderer a besoin de pouvoir "sauter" n'importe où dans le fichier.
     * Certaines applis (pièces jointes, téléchargements…) fournissent un flux
     * qu'on ne peut lire que du début à la fin : dans ce cas on copie le
     * fichier dans le cache de l'appli et on ouvre la copie.
     */
    private fun openSeekable(uri: Uri): ParcelFileDescriptor {
        val pfd = contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("fichier introuvable")
        return try {
            Os.lseek(pfd.fileDescriptor, 0, OsConstants.SEEK_SET)
            pfd
        } catch (e: ErrnoException) {
            pfd.close()
            val copy = File(cacheDir, "document.pdf")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(copy).use { input.copyTo(it) }
            } ?: throw IOException("lecture impossible")
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }

    /** Nom du fichier tel qu'affiché dans l'appli Fichiers. */
    private fun queryName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
            }
        } catch (_: Exception) { }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Document PDF"
    }

    private fun showError(message: String) = mainHandler.post {
        progress.visibility = View.GONE
        docUri?.let { Recents.remove(this, it) }
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton("OK") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /** Page actuellement au centre de l'écran (numérotée à partir de 0). */
    private fun currentPage(): Int {
        val child = recycler.findChildViewUnder(recycler.width / 2f, recycler.visibleCenterY())
        val pos = child?.let { recycler.getChildAdapterPosition(it) } ?: RecyclerView.NO_POSITION
        return if (pos != RecyclerView.NO_POSITION) pos else layoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)
    }

    private fun updateIndicator() {
        if (pageCount == 0) return
        pageIndicator.text = "${currentPage() + 1} / $pageCount"
    }

    /** Tap sur la page : on cache/affiche la barre du haut pour lire en plein écran. */
    private fun toggleBars() {
        barsVisible = !barsVisible
        val target = if (barsVisible) 1f else 0f
        listOf(toolbar, pageIndicator).forEach { v ->
            if (barsVisible) v.visibility = View.VISIBLE
            v.animate().alpha(target).setDuration(150).withEndAction {
                if (!barsVisible) v.visibility = View.INVISIBLE
            }.start()
        }
    }

    /** Petite fenêtre pour taper un numéro de page. */
    private fun askPage() {
        if (pageCount == 0) return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 – $pageCount"
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.goto_page)
            .setView(input)
            .setPositiveButton("Aller") { _, _ ->
                val n = input.text.toString().toIntOrNull() ?: return@setPositiveButton
                layoutManager.scrollToPositionWithOffset((n - 1).coerceIn(0, pageCount - 1), 0)
                recycler.post { updateIndicator() }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // --- Menu de la barre du haut ---
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.viewer, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_goto -> askPage()
            R.id.action_night -> {
                val on = !Recents.isNightMode(this)
                Recents.setNightMode(this, on)
                adapter?.nightMode = on
            }
            R.id.action_share -> share()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun share() {
        val uri = docUri ?: return
        if (uri.scheme == "file") {
            Toast.makeText(this, "Partage impossible pour ce fichier", Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    // On mémorise la page dès qu'on quitte l'écran (retour, appel, rotation…)
    override fun onPause() {
        super.onPause()
        val uri = docUri
        if (uri != null && pageCount > 0) Recents.setLastPage(this, uri, currentPage())
    }

    override fun onDestroy() {
        super.onDestroy()
        closed = true
        // Fermeture sur le thread PDF, une fois les rendus en cours terminés
        pdfThread.execute {
            try { renderer?.close() } catch (_: Exception) { }
            try { fileDescriptor?.close() } catch (_: Exception) { }
        }
        pdfThread.shutdown()
    }
}
