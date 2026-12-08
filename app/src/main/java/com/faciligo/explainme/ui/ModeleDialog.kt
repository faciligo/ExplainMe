package com.faciligo.explainme.ui

import android.net.Uri
import android.text.format.Formatter
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import com.faciligo.explainme.App
import com.faciligo.explainme.BuildConfig
import com.faciligo.explainme.R
import com.faciligo.explainme.data.modele.Catalogue
import com.faciligo.explainme.data.modele.ModeleDisponible
import com.faciligo.explainme.data.modele.ModeleSource

/**
 * Choix et obtention du modèle : catalogue avec recommandation selon la RAM, téléchargement
 * suivi en direct, ou import d'un fichier en développement. À construire dans `onCreate`.
 */
class ModeleDialog(
    private val activity: AppCompatActivity,
    private val onPret: () -> Unit,
) {
    private val app get() = activity.application as App
    private val source: ModeleSource get() = app.modeleSource

    private val ouvrirFichier: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importer(uri)
        }

    fun proposer() {
        source.telechargementEnCours()?.let { id ->
            suivre(source.suivre(id), source.modeleChoisi?.nom ?: "")
            return
        }

        // Un seul modèle au catalogue : pas de liste à choix unique, une simple
        // confirmation. La taille reste annoncée, car 2 Go sur données mobiles se voient.
        if (Catalogue.tous.size == 1) {
            val seul = Catalogue.tous.first()
            val b = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.modele_titre)
                .setMessage(
                    activity.getString(
                        R.string.modele_message,
                        Formatter.formatShortFileSize(activity, seul.octets),
                    )
                )
                .setPositiveButton(R.string.modele_telecharger) { _, _ -> telecharger(seul) }
                .setNegativeButton(R.string.annuler, null)
            if (BuildConfig.IMPORT_MODELE) {
                b.setNeutralButton(R.string.modele_importer) { _, _ -> ouvrirFichier.launch(arrayOf("*/*")) }
            }
            b.show()
            return
        }

        val ram = Catalogue.ramGo(activity)
        val recommande = Catalogue.recommande(ram)
        val marge = (20 * activity.resources.displayMetrics.density).toInt()

        val intro = TextView(activity).apply {
            text = activity.getString(R.string.modele_intro, ram)
            setPadding(0, 0, 0, marge / 2)
        }
        val groupe = RadioGroup(activity)
        Catalogue.tous.forEachIndexed { i, m ->
            groupe.addView(RadioButton(activity).apply {
                id = i
                val taille = Formatter.formatShortFileSize(activity, m.octets)
                val etoile = if (m == recommande) " ★" else ""
                text = "${m.nom} — $taille$etoile\n${activity.getString(m.descriptionRes)}"
                setPadding(paddingLeft, marge / 2, paddingRight, marge / 2)
            })
        }
        groupe.check(Catalogue.tous.indexOf(recommande))

        val colonne = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(marge, marge / 2, marge, 0)
            addView(intro)
            addView(groupe)
        }

        val b = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.modele_choisir_titre)
            .setView(colonne)
            .setPositiveButton(R.string.modele_telecharger) { _, _ ->
                val choisi = Catalogue.tous.getOrElse(groupe.checkedRadioButtonId) { recommande }
                telecharger(choisi)
            }
            .setNegativeButton(R.string.annuler, null)
        if (BuildConfig.IMPORT_MODELE) {
            b.setNeutralButton(R.string.modele_importer) { _, _ -> ouvrirFichier.launch(arrayOf("*/*")) }
        }
        b.show()
    }

    private fun telecharger(m: ModeleDisponible) {
        if (source.estComplet(m)) {
            app.prefs.modeleId = m.id
            onPret()
            return
        }
        if (connexionFacturee()) {
            // 2 Go sur données mobiles se voient sur la facture : on prévient et on laisse choisir.
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.modele_mobile_titre)
                .setMessage(
                    activity.getString(R.string.modele_mobile_message, Formatter.formatShortFileSize(activity, m.octets))
                )
                // Le système reprend tout seul dès que le Wi‑Fi revient, appli fermée ou non.
                .setPositiveButton(R.string.modele_mobile_wifi) { _, _ ->
                    suivre(source.telecharger(m, surDonneesMobiles = false), m.nom, attenteWifi = true)
                }
                .setNegativeButton(R.string.modele_mobile_quand_meme) { _, _ ->
                    suivre(source.telecharger(m), m.nom)
                }
                .setNeutralButton(R.string.annuler, null)
                .show()
            return
        }
        suivre(source.telecharger(m), m.nom)
    }

    /** Vrai sur données mobiles (ou tout réseau facturé au volume). */
    private fun connexionFacturee(): Boolean {
        val cm = activity.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun suivre(etats: Flow<ModeleSource.Etat>, nom: String, attenteWifi: Boolean = false) {
        val (dialogue, barre, texte) = progression(nom)
        activity.lifecycleScope.launch {
            etats
                .catch { e ->
                    app.journaliser("modele suivi exception ${e.javaClass.simpleName}: ${e.message}")
                    echec(dialogue, e.message ?: e.javaClass.simpleName)
                }
                .collect { etat ->
                    when (etat) {
                        is ModeleSource.Etat.EnCours -> {
                            barre.isIndeterminate = etat.total <= 0
                            barre.progress = etat.pourcent
                            // Rien reçu et téléchargement réservé au Wi‑Fi : on le dit, sinon la barre semble bloquée.
                            if (attenteWifi && etat.recu == 0L) {
                                texte.setText(R.string.modele_attente_wifi)
                                return@collect
                            }
                            texte.text = activity.getString(
                                R.string.modele_progression_detail,
                                etat.pourcent,
                                Formatter.formatShortFileSize(activity, etat.recu),
                                Formatter.formatShortFileSize(activity, etat.total.coerceAtLeast(0)),
                            )
                        }
                        ModeleSource.Etat.Pret -> pret(dialogue)
                        is ModeleSource.Etat.Echec -> echec(dialogue, etat.raison)
                    }
                }
        }
    }

    private fun importer(uri: Uri) {
        val (dialogue, barre, texte) = progression(activity.getString(R.string.modele_importer))
        activity.lifecycleScope.launch {
            source.importer(uri)
                .catch { e ->
                    app.journaliser("modele import exception ${e.javaClass.simpleName}: ${e.message}")
                    echec(dialogue, e.message ?: e.javaClass.simpleName)
                }
                .collect { pourcent ->
                    barre.isIndeterminate = false
                    barre.progress = pourcent
                    texte.text = activity.getString(R.string.modele_progression, pourcent)
                    if (pourcent >= 100) pret(dialogue)
                }
        }
    }

    private fun progression(titre: String): Triple<AlertDialog, ProgressBar, TextView> {
        val marge = (24 * activity.resources.displayMetrics.density).toInt()
        val barre = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
        }
        val texte = TextView(activity).apply { text = activity.getString(R.string.modele_progression, 0) }
        val colonne = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(marge, marge, marge, 0)
            addView(texte)
            addView(barre)
        }
        // Fermer la fenêtre n'interrompt pas le téléchargement : il continue en arrière-plan
        // et sera repris au prochain lancement.
        val dialogue = MaterialAlertDialogBuilder(activity)
            .setTitle(titre)
            .setView(colonne)
            .setNegativeButton(R.string.modele_arriere_plan, null)
            .show()
        return Triple(dialogue, barre, texte)
    }

    private fun pret(dialogue: AlertDialog) {
        dialogue.dismiss()
        MaterialAlertDialogBuilder(activity)
            .setMessage(R.string.modele_pret)
            .setPositiveButton(android.R.string.ok) { _, _ -> onPret() }
            .show()
    }

    private fun echec(dialogue: AlertDialog, detail: String) {
        dialogue.dismiss()
        MaterialAlertDialogBuilder(activity)
            .setMessage(activity.getString(R.string.modele_echec, detail))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
