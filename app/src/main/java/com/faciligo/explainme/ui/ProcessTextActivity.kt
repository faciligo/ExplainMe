package com.faciligo.explainme.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.faciligo.explainme.App

/**
 * Activité invisible ouverte depuis le menu de sélection de texte d'une autre appli, ou
 * depuis « Partager ». Elle affiche la feuille d'explication par-dessus l'appli d'origine.
 *
 * Quand une tâche de même affinité existe déjà, Android livre le nouveau texte via
 * [onNewIntent] plutôt que [onCreate] : sans cette méthode, le second mot ne serait jamais lu.
 */
class ProcessTextActivity : AppCompatActivity() {

    private val app get() = application as App

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) traiter(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        traiter(intent)
    }

    private fun traiter(intent: Intent) {
        val texte = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
        app.journaliser("sélection reçue «${texte?.take(40)}»")

        if (texte.isNullOrBlank()) {
            finish()
            return
        }

        // onFerme de l'ancienne feuille finirait l'activité qu'on réutilise : on le neutralise.
        (supportFragmentManager.findFragmentByTag(ExplainBottomSheet.TAG) as? ExplainBottomSheet)?.let {
            it.onFerme = null
            it.dismissAllowingStateLoss()
        }

        ExplainBottomSheet.nouvelle(texte).apply {
            onFerme = { finish() }
        }.show(supportFragmentManager, ExplainBottomSheet.TAG)
    }
}
