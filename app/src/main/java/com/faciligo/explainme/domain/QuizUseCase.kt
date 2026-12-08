package com.faciligo.explainme.domain

import com.faciligo.explainme.data.cache.MotAppris
import com.faciligo.explainme.data.cache.MotDao
import java.util.concurrent.TimeUnit

data class Question(val mot: MotAppris, val choix: List<String>, val bonneReponse: Int)

sealed class Preparation {
    data class Prete(val questions: List<Question>, val revisionAnticipee: Boolean) : Preparation()
    object PasAssezDeMots : Preparation()
}

/**
 * Quiz à choix multiples : le mot est donné, il faut reconnaître son explication parmi
 * celles d'autres mots appris. Aucun appel au modèle : les leurres sont les vraies
 * explications des autres mots, ce qui les rend crédibles et instantanés.
 */
class QuizUseCase(
    private val dao: MotDao,
    private val maintenant: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun preparer(langue: String, taille: Int = 5): Preparation {
        val tous = dao.tous(langue)
        if (tous.size < MINIMUM) return Preparation.PasAssezDeMots

        val dus = dao.aRevoir(langue, maintenant(), taille)
        // Aucun mot n'est encore à revoir : on repropose les derniers, pour que le bouton serve toujours.
        val aInterroger = if (dus.isNotEmpty()) dus else tous.take(taille)

        val questions = aInterroger.map { cible ->
            val leurres = tous.filter { it.mot != cible.mot }.shuffled().take(2)
            val propositions = (leurres + cible).shuffled()
            // Chaque proposition est masquée avec SON propre mot : n'en masquer qu'une
            // désignerait la bonne réponse aussi sûrement que de laisser le mot visible.
            val choix = propositions.map { masquer(it.explication, it.mot) }
            Question(cible, choix, propositions.indexOf(cible))
        }
        return Preparation.Prete(questions, revisionAnticipee = dus.isEmpty())
    }

    /** Enregistre la réponse et replanifie le mot ; renvoie vrai si c'était la bonne. */
    suspend fun repondre(question: Question, index: Int): Boolean {
        val correct = index == question.bonneReponse
        val m = question.mot
        val boite = if (correct) minOf(m.boite + 1, BOITE_MAX) else 1
        dao.enregistrer(
            m.copy(
                boite = boite,
                prochaineRevision = maintenant() + intervalle(boite),
                reussites = m.reussites + if (correct) 1 else 0,
                echecs = m.echecs + if (correct) 0 else 1,
            )
        )
        return correct
    }

    companion object {
        const val MINIMUM = 3
        private const val BOITE_MAX = 3
        private const val MASQUE = "…"

        /**
         * Remplace le mot par « … » dans son explication, formes fléchies comprises
         * (« creuser » masque aussi « creuse » et « creusé »), sinon la bonne réponse se
         * reconnaît sans rien avoir compris.
         */
        fun masquer(explication: String, mot: String): String {
            val racine = mot.trim().lowercase().let { if (it.length > 5) it.dropLast(2) else it }
            if (racine.length < 3) return explication
            return explication.replace(Regex("(?iu)\\p{L}*${Regex.escape(racine)}\\p{L}*"), MASQUE)
        }

        fun intervalle(boite: Int): Long = when (boite) {
            1 -> TimeUnit.DAYS.toMillis(1)
            2 -> TimeUnit.DAYS.toMillis(3)
            else -> TimeUnit.DAYS.toMillis(7)
        }
    }
}
