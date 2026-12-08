package com.faciligo.explainme.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import com.faciligo.explainme.App
import com.faciligo.explainme.BuildConfig
import com.faciligo.explainme.R
import com.faciligo.explainme.databinding.ActivityMainBinding
import com.faciligo.explainme.domain.QuizUseCase

/** Accueil : saisie d'un mot ou d'une phrase, mots récents, accès à la révision et aux réglages. */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var modeleDialog: ModeleDialog
    private val app get() = application as App

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        modeleDialog = ModeleDialog(this) { Toast.makeText(this, R.string.modele_pret, Toast.LENGTH_SHORT).show() }

        binding.btnExpliquer.setOnClickListener { expliquerSaisie() }
        binding.champTexte.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) { expliquerSaisie(); true } else false
        }
        binding.btnReviser.setOnClickListener { startActivity(Intent(this, QuizActivity::class.java)) }
        binding.btnReglages.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }

        binding.version.text = getString(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        if (BuildConfig.DEBUG) {
            montrerDernierPlantage()
            binding.btnJournal.isVisible = true
            binding.btnJournal.setOnClickListener { montrerJournal() }
        }
        app.prechauffer()

        // Un téléchargement interrompu par la fermeture de l'appli reprend son suivi ici.
        if (intent.getBooleanExtra(EXTRA_MODELE, false) ||
            !app.modeleSource.estDisponible ||
            app.modeleSource.telechargementEnCours() != null
        ) {
            proposerLeModele()
        }
    }

    fun proposerLeModele() {
        if (!app.modeleSource.estDisponible || app.modeleSource.telechargementEnCours() != null) {
            modeleDialog.proposer()
        }
    }

    override fun onResume() {
        super.onResume()
        rafraichirRecents()
    }



    private fun rafraichirRecents() {
        lifecycleScope.launch {
            val recents = app.db.motDao().recents(24)
            binding.recents.removeAllViews()
            recents.forEach { m ->
                binding.recents.addView(Chip(this@MainActivity).apply {
                    text = m.mot
                    setOnClickListener { montrer(m.mot) }
                })
            }

            // Le quiz a besoin de leurres : sous 3 mots dans la langue, il n'a rien à proposer.
            val appris = app.db.motDao().compter(app.prefs.codeLangue)
            val assez = appris >= QuizUseCase.MINIMUM
            binding.btnReviser.isEnabled = assez
            binding.reviserBloque.isVisible = !assez
            if (!assez) {
                binding.reviserBloque.text =
                    getString(R.string.accueil_reviser_bloque, QuizUseCase.MINIMUM, appris)
            }
        }
    }

    private fun expliquerSaisie() {
        val texte = binding.champTexte.text?.toString()?.trim().orEmpty()
        if (texte.isEmpty()) {
            Toast.makeText(this, R.string.erreur_mot_vide, Toast.LENGTH_SHORT).show()
            return
        }
        montrer(texte)
    }

    private fun montrer(texte: String) {
        if (!app.modeleSource.estDisponible) {
            proposerLeModele()
            return
        }
        ExplainBottomSheet.nouvelle(texte).apply {
            onFerme = { rafraichirRecents() }
        }.show(supportFragmentManager, ExplainBottomSheet.TAG)
    }

    // --- Diagnostic sans adb ---

    private fun montrerDernierPlantage() {
        val trace = app.dernierPlantage ?: return
        afficherTexteDebug(getString(R.string.plantage_titre), trace) { app.dernierPlantage = null }
    }

    private fun montrerJournal() {
        afficherTexteDebug(getString(R.string.journal), app.journal.ifBlank { "(vide)" }) { app.journal = "" }
    }

    private fun afficherTexteDebug(titre: String, texte: String, effacer: () -> Unit) {
        val champ = TextView(this).apply {
            text = texte
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextIsSelectable(true)
            val marge = (16 * resources.displayMetrics.density).toInt()
            setPadding(marge, marge, marge, marge)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(titre)
            .setView(ScrollView(this).apply { addView(champ) })
            .setPositiveButton(R.string.plantage_copier) { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(titre, texte))
                Toast.makeText(this, R.string.plantage_copie, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.plantage_effacer) { _, _ -> effacer() }
            .show()
    }

    companion object {
        const val EXTRA_MODELE = "modele"
    }
}
