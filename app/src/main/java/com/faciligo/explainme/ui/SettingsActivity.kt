package com.faciligo.explainme.ui

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import com.faciligo.explainme.App
import com.faciligo.explainme.BuildConfig
import com.faciligo.explainme.R
import com.faciligo.explainme.data.prefs.Prefs
import com.faciligo.explainme.databinding.ActivitySettingsBinding
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var modeleDialog: ModeleDialog
    private val app get() = application as App

    /** Première entrée = langue du téléphone (étiquette vide), puis les langues proposées. */
    private val etiquettes: List<String> = listOf("") + Prefs.LANGUES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        modeleDialog = ModeleDialog(this) { rafraichirModele() }

        val prefs = app.prefs
        val noms = etiquettes.map { nomLangue(it) }
        binding.champLangue.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, noms))
        binding.champLangue.setText(nomLangue(prefs.langue), false)

        // Langue d'interface : limitée aux traductions réellement fournies (locale_config.xml).
        val nomsInterface = INTERFACE.map { nomLangue(it) }
        binding.champLangueInterface.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, nomsInterface)
        )
        val interfaceActuelle = AppCompatDelegate.getApplicationLocales()[0]?.language.orEmpty()
        binding.champLangueInterface.setText(nomLangue(interfaceActuelle), false)

        if (prefs.profilEnfant) binding.radioEnfant.isChecked = true else binding.radioAdulte.isChecked = true
        binding.switchLecture.isChecked = prefs.lectureAuto

        binding.btnEnregistrer.setOnClickListener {
            val position = noms.indexOf(binding.champLangue.text.toString())
            prefs.langue = etiquettes.getOrElse(position) { "" }
            prefs.profilEnfant = binding.radioEnfant.isChecked
            prefs.lectureAuto = binding.switchLecture.isChecked
            Toast.makeText(this, R.string.reglages_enregistre, Toast.LENGTH_SHORT).show()

            // Recrée l'activité, donc à faire en dernier.
            val choisie = INTERFACE.getOrElse(nomsInterface.indexOf(binding.champLangueInterface.text.toString())) { "" }
            if (choisie != interfaceActuelle) {
                AppCompatDelegate.setApplicationLocales(
                    if (choisie.isBlank()) LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(choisie)
                )
            }
        }

        binding.btnVider.setOnClickListener {
            lifecycleScope.launch {
                app.db.motDao().toutSupprimer()
                Toast.makeText(this@SettingsActivity, R.string.reglages_vide, Toast.LENGTH_SHORT).show()
            }
        }

        binding.version.text = getString(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        rafraichirModele()
        app.achat.connecter { runOnUiThread { rafraichirAchat() } }
        rafraichirAchat()
    }

    override fun onResume() {
        super.onResume()
        // Un achat peut avoir abouti ailleurs (autre téléphone, réinstallation).
        app.achat.rafraichir()
    }

    override fun onDestroy() {
        app.achat.fermer()
        super.onDestroy()
    }

    private fun rafraichirAchat() {
        val achat = app.achat
        val prefs = app.prefs
        if (achat.debloque) {
            binding.etatAchat.text = getString(R.string.achat_debloque)
            binding.btnAcheter.isVisible = false
            return
        }
        binding.etatAchat.text = getString(R.string.essai_restant, prefs.essaiRestant, Prefs.ESSAI_OFFERT)
        binding.btnAcheter.isVisible = true
        // Le prix vient de Google Play : il dépend du pays, jamais codé dans l'appli.
        binding.btnAcheter.text = achat.prix
            ?.let { getString(R.string.achat_debloquer_prix, it) }
            ?: getString(R.string.achat_debloquer)
        binding.btnAcheter.setOnClickListener {
            if (!achat.acheter(this)) {
                Toast.makeText(this, R.string.achat_indisponible, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun rafraichirModele() {
        val source = app.modeleSource
        val present = source.estDisponible
        val enCours = source.telechargementEnCours() != null
        binding.etatModele.text = when {
            present -> getString(R.string.modele_actuel, source.modeleChoisi?.nom ?: getString(R.string.modele_importer))
            enCours -> getString(R.string.modele_en_cours)
            else -> getString(R.string.erreur_modele_absent)
        }
        binding.btnModele.text = getString(
            when {
                present -> R.string.modele_supprimer
                enCours -> R.string.modele_en_cours
                else -> R.string.modele_telecharger
            }
        )
        binding.btnModele.setOnClickListener {
            if (present) {
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.modele_supprimer)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        app.modeleSource.supprimer()
                        app.moteur()
                        Toast.makeText(this, R.string.modele_supprime, Toast.LENGTH_SHORT).show()
                        rafraichirModele()
                    }
                    .setNegativeButton(R.string.annuler, null)
                    .show()
            } else {
                modeleDialog.proposer()
            }
        }
    }

    /** Nom de la langue écrit dans cette langue même (« Deutsch », « 日本語 »). */
    private fun nomLangue(etiquette: String): String {
        if (etiquette.isBlank()) {
            val systeme = Locale.getDefault()
            return getString(R.string.reglages_langue_systeme, systeme.getDisplayLanguage(systeme))
        }
        val locale = Locale.forLanguageTag(etiquette)
        return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }

    private companion object {
        /** Doit rester aligné sur res/xml/locale_config.xml et les dossiers values-xx/. */
        val INTERFACE = listOf("", "en", "fr")


    }
}
