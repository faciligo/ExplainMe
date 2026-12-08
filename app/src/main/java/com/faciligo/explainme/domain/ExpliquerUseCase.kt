package com.faciligo.explainme.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import com.faciligo.explainme.data.cache.MotAppris
import com.faciligo.explainme.data.cache.MotDao
import com.faciligo.explainme.data.ia.MoteurLocal
import com.faciligo.explainme.data.modele.Catalogue
import com.faciligo.explainme.data.prefs.Prefs
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** Ce que l'écran affiche, au fil de la génération. */
sealed class Resultat {
    /** Chargement du modèle en mémoire : plusieurs secondes, à annoncer autrement qu'une génération. */
    object Preparation : Resultat()
    /** Sens contextuel établi par l'étape 1 : montré aussitôt, pour ne pas attendre muet. */
    data class SensTrouve(val sens: String) : Resultat()
    /** Nature grammaticale établie par l'étape 1 quand le mot arrive sans phrase. */
    data class NatureTrouvee(val nature: String) : Resultat()
    /** Texte en cours de génération, pour l'afficher au fil de l'eau. */
    data class EnCours(val texte: String, val exemple: String) : Resultat()
    data class Ok(val mot: String, val explication: String, val exemple: String, val depuisCache: Boolean) : Resultat()
    /** Essai gratuit épuisé : l'écran propose l'achat. */
    object EssaiTermine : Resultat()
    data class Erreur(val genre: Genre, val detail: String? = null) : Resultat() {
        enum class Genre { MOT_VIDE, MODELE_ABSENT, AUTRE }
    }
}

/** Gabarits de prompt, injectés depuis strings.xml. */
class Gabarits(
    val systeme: (nomLangue: String, consigneProfil: String, exemple: String) -> String,
    val profilEnfant: String,
    val profilAdulte: String,
    val mot: (mot: String) -> String,
    val motDansPhrase: (mot: String, phrase: String) -> String,
    /** Version sans explications, utilisée quand l'étape 1 a déjà établi le sens. */
    val motDansPhraseCourt: (mot: String, phrase: String) -> String,
    val rappelLangue: (nomLangue: String) -> String,
    /** Placé en toute fin de prompt quand une phrase est fournie : position la plus suivie. */
    val rappelContexte: String,
    /**
     * Étape 1, deux variantes : avec une phrase on cherche le sens contextuel, sans phrase
     * on établit la nature grammaticale du mot. Dans les deux cas une question étroite
     * réussit là où la question combinée « identifie ET explique » échoue.
     */
    val systemeSens: (exemple: String) -> String,
    val demandeSens: (mot: String, phrase: String, nomLangue: String) -> String,
    val sensConnu: (mot: String, sens: String) -> String,
    val systemeNature: (nomLangue: String, exemple: String) -> String,
    val demandeNature: (mot: String, nomLangue: String) -> String,
    val natureConnue: (nature: String) -> String,
    /** Exemple de l'étape 1, dans la langue demandée. [nature] choisit laquelle des deux. */
    val exempleEtape1: (locale: Locale, nature: Boolean) -> String,
    /**
     * Exemple de réponse écrit dans la langue demandée, ou "" si elle n'en a pas.
     * [avecPhrase] choisit un exemple qui démontre l'usage du contexte et un sens figuré.
     */
    val exemple: (locale: Locale, enfant: Boolean, avecPhrase: Boolean) -> String,
    /** Rappel de grammaire propre à la langue demandée (ex. l'élision « ton/ta » en français), ou "" si aucun. */
    val rappelGrammaire: (locale: Locale) -> String,
)

class ExpliquerUseCase(
    private val moteurFactory: () -> MoteurLocal?,
    private val dao: MotDao,
    private val prefs: Prefs,
    private val gabarits: Gabarits,
    private val maintenant: () -> Long = { System.currentTimeMillis() },
) {

    fun expliquer(selection: String, phrase: String? = null): Flow<Resultat> = flow {
        val mot = normaliser(selection)
        if (mot.isEmpty()) {
            emit(Resultat.Erreur(Resultat.Erreur.Genre.MOT_VIDE))
            return@flow
        }

        val langue = prefs.codeLangue
        val contexte = phrase?.trim()?.takeIf { it.isNotEmpty() }

        // Le cache ne doit pas court-circuiter une nouvelle phrase : « avocat » expliqué
        // comme un fruit doit être réexpliqué s'il revient dans une phrase de tribunal.
        // Sans contexte demandé, n'importe quelle explication déjà connue convient.
        val connu = dao.trouver(mot, langue)
        if (connu != null && (contexte == null || contexte == connu.phrase)) {
            emit(Resultat.Ok(connu.mot, connu.explication, connu.exemple, depuisCache = true))
            return@flow
        }

        // Un mot déjà expliqué se revoit librement : l'essai ne compte que les nouvelles
        // explications, celles qui demandent réellement un calcul.
        if (!prefs.peutExpliquer) {
            emit(Resultat.EssaiTermine)
            return@flow
        }

        try {
            val moteur = moteurFactory()
            if (moteur == null) {
                emit(Resultat.Erreur(Resultat.Erreur.Genre.MODELE_ABSENT))
                return@flow
            }
            if (!moteur.estPret) emit(Resultat.Preparation)
            moteur.preparer()

            val locale = prefs.localeExplication
            val consigne = if (prefs.profilEnfant) gabarits.profilEnfant else gabarits.profilAdulte
            // Nom anglais + endonyme (« French (français) ») : les deux ancrent mieux la
            // langue de sortie qu'un nom seul, surtout sur un petit modèle.
            val nomLangue = "${locale.getDisplayLanguage(Locale.ENGLISH)} (${locale.getDisplayLanguage(locale)})"
            val exemple = gabarits.exemple(locale, prefs.profilEnfant, contexte != null)
            val systeme = gabarits.systeme(nomLangue, consigne, exemple)
            val suffixe = Catalogue.parId(prefs.modeleId)?.suffixePrompt

            // Étape 1, toujours exécutée : une question étroite d'abord. Demander au modèle
            // d'identifier ET d'expliquer d'un seul coup échouait sur les sens figurés
            // (« creuser des versets ») comme sur les formes conjuguées (« bénira », pris
            // pour un prénom). Avec une phrase on cherche le sens, sans phrase la nature.
            val sens = if (contexte == null) null else {
                var brut1 = ""
                moteur.generer(
                    gabarits.systemeSens(gabarits.exempleEtape1(locale, false)),
                    listOfNotNull(gabarits.demandeSens(mot, contexte, nomLangue), suffixe).joinToString("\n"),
                    MoteurLocal.MAX_JETONS_SENS,
                ).collect { brut1 = it }
                MoteurLocal.premiereLigne(brut1)
                    .takeIf { it.isNotBlank() && !recopie(it, mot, contexte) }
                    ?.also { emit(Resultat.SensTrouve(it)) }
            }

            val nature = if (contexte != null) null else {
                var brut1 = ""
                moteur.generer(
                    gabarits.systemeNature(nomLangue, gabarits.exempleEtape1(locale, true)),
                    listOfNotNull(gabarits.demandeNature(mot, nomLangue), suffixe).joinToString("\n"),
                    MoteurLocal.MAX_JETONS_SENS,
                ).collect { brut1 = it }
                // Réponse volontairement très courte (« verbe », « nom masculin ») : le
                // contrôle de recopie, calibré pour des phrases, la rejetterait à tort.
                MoteurLocal.premiereLigne(brut1)
                    .takeIf { it.length in 3..80 && normaliser(it) != mot }
                    ?.also { emit(Resultat.NatureTrouvee(it)) }
            }

            // Quand l'étape 1 a réussi, la version courte suffit : les explications de
            // `motDansPhrase` sur le sens figuré deviennent redondantes, et tout ce qu'on
            // retire du prompt est autant de temps gagné avant le premier mot affiché.
            val base = when {
                contexte == null && nature != null -> gabarits.mot(mot) + "\n" + gabarits.natureConnue(nature)
                contexte == null -> gabarits.mot(mot)
                sens != null -> gabarits.motDansPhraseCourt(mot, contexte) + "\n" + gabarits.sensConnu(mot, sens)
                else -> gabarits.motDansPhrase(mot, contexte)
            }
            // Les rappels de langue et de grammaire viennent en dernier : c'est la consigne
            // la plus proche de la génération, donc celle que le modèle suit le mieux.
            val prompt = listOfNotNull(
                base,
                suffixe,
                gabarits.rappelLangue(nomLangue),
                // Redondant quand l'étape 1 a déjà fourni le sens : deux consignes
                // concurrentes s'affaiblissent l'une l'autre.
                gabarits.rappelContexte.takeIf { contexte != null && sens == null },
                gabarits.rappelGrammaire(locale).takeIf { it.isNotBlank() },
            ).joinToString("\n")

            var brut = ""
            moteur.generer(systeme, prompt).collect { cumul ->
                brut = cumul
                val partielle = MoteurLocal.analyser(cumul)
                emit(Resultat.EnCours(partielle.explication, partielle.exemple))
            }

            val analysee = MoteurLocal.analyser(brut)
            // Un exemple qui recopie la phrase donnée n'apprend rien : mieux vaut aucun exemple.
            val reponse = if (contexte != null && recopie(analysee.exemple, mot, contexte)) {
                analysee.copy(exemple = "")
            } else {
                analysee
            }
            // Un petit modèle qui recopie l'entrée au lieu de l'expliquer ne doit pas
            // être affiché comme une définition, ni enregistré dans les mots appris.
            if (reponse.explication.isBlank() || recopie(reponse.explication, mot, contexte) ||
                normaliser(reponse.explication).length < 10
            ) {
                emit(Resultat.Erreur(Resultat.Erreur.Genre.AUTRE, "réponse inutilisable : «${brut.take(200)}»"))
                return@flow
            }

            // Débité seulement maintenant : une explication ratée ne coûte pas un essai.
            if (!prefs.debloque) prefs.essaiUtilise = prefs.essaiUtilise + 1

            // Un mot réexpliqué dans un nouveau contexte garde son avancement de révision.
            val date = maintenant()
            dao.enregistrer(
                MotAppris(
                    mot = mot,
                    langue = langue,
                    explication = reponse.explication,
                    exemple = reponse.exemple,
                    phrase = contexte,
                    date = date,
                    boite = connu?.boite ?: 1,
                    prochaineRevision = connu?.prochaineRevision ?: (date + TimeUnit.DAYS.toMillis(1)),
                    reussites = connu?.reussites ?: 0,
                    echecs = connu?.echecs ?: 0,
                )
            )
            emit(Resultat.Ok(mot, reponse.explication, reponse.exemple, depuisCache = false))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            emit(Resultat.Erreur(Resultat.Erreur.Genre.AUTRE, diagnostic(t)))
        }
    }

    /** Vrai si le modèle s'est contenté de répéter le mot ou la phrase qu'on lui a donnés. */
    private fun recopie(texte: String, mot: String, contexte: String?): Boolean {
        val e = normaliser(texte)
        if (e.isEmpty()) return false
        if (e == mot) return true
        val c = contexte?.let { normaliser(it) } ?: return e.length < 10
        return e == c || c.contains(e) || e.contains(c)
    }

    private fun diagnostic(t: Throwable): String {
        val causes = generateSequence<Throwable>(t) { e -> e.cause?.takeIf { it !== e } }
            .take(4)
            .joinToString("\n<- ") { "${it.javaClass.name}: ${it.message ?: "sans message"}" }
        val pile = t.stackTrace.take(4).joinToString("\n") { "  ${it.className}.${it.methodName}:${it.lineNumber}" }
        return "$causes\n$pile".take(700)
    }

    companion object {
        /** Minuscules, ponctuation retirée, espaces réduits ; accents conservés. */
        fun normaliser(selection: String): String =
            selection
                .replace(Regex("[\\p{P}\\p{S}&&[^'’-]]"), " ")
                .replace(Regex("^[\\s'’-]+|[\\s'’-]+$"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .lowercase()
                .take(120)

        /**
         * Petits mots qui ne veulent rien dire seuls et forment un seul verbe avec le mot suivant :
         * « se séparer », « sich freuen ». Les proposer à part ne servait à rien, et séparait
         * l'expression que la personne voulait comprendre. Seulement les formes sans autre
         * sens courant : « me », « te », « nous », « vous » sont aussi des pronoms ordinaires.
         */
        private val PRONOMS_LIES = setOf("se", "sich")

        /**
         * Découpe une phrase en mots proposables à l'utilisateur (ordre conservé, doublons
         * retirés). Un pronom lié à son verbe reste avec lui (« se séparer »).
         */
        fun motsDe(phrase: String): List<String> {
            val mots = phrase.split(Regex("[\\s\\p{P}\\p{S}&&[^'’-]]+"))
                .map { it.trim('\'', '’', '-') }
                .filter { it.isNotEmpty() }
            val groupes = ArrayList<String>()
            var i = 0
            while (i < mots.size) {
                val mot = mots[i]
                val suivant = mots.getOrNull(i + 1)
                if (mot.lowercase() in PRONOMS_LIES && suivant != null) {
                    groupes += "$mot $suivant"
                    i += 2
                } else {
                    groupes += mot
                    i += 1
                }
            }
            return groupes
                .filter { it.length >= 2 }
                .distinctBy { it.lowercase() }
        }
    }
}
