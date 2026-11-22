package com.svaug.lecteurpdf

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/** Écran d'accueil (quand on lance l'appli depuis son icône). */
class MainActivity : AppCompatActivity() {

    private var recents: List<RecentFile> = emptyList()

    // Ouvre le sélecteur de fichiers d'Android, filtré sur les PDF.
    // Le résultat (l'Uri du fichier choisi) arrive dans ce bloc.
    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // On demande à garder le droit de lecture "pour toujours",
            // sinon on ne pourrait pas rouvrir le fichier depuis les récents.
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { }
            openViewer(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<MaterialButton>(R.id.btnOpen).setOnClickListener {
            pickPdf.launch(arrayOf("application/pdf"))
        }

        // Ouvre la page des applis par défaut du téléphone (ou à défaut les infos de l'appli)
        findViewById<MaterialButton>(R.id.btnDefault).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null))
                )
            }
        }

        findViewById<TextView>(R.id.version).text = "v${BuildConfig.VERSION_NAME}"

        findViewById<ListView>(R.id.recentsList).setOnItemClickListener { _, _, position, _ ->
            openViewer(recents[position].uri)
        }
    }

    // onResume est appelé à chaque retour sur l'écran : on rafraîchit la liste
    override fun onResume() {
        super.onResume()
        recents = Recents.load(this)
        findViewById<ListView>(R.id.recentsList).adapter =
            ArrayAdapter(this, android.R.layout.simple_list_item_1, recents.map { it.name })
        findViewById<View>(R.id.emptyRecents).visibility =
            if (recents.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openViewer(uri: Uri) {
        startActivity(Intent(this, ViewerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}
