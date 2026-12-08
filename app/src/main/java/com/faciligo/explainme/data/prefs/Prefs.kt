package com.faciligo.explainme.data.prefs

import android.content.Context
import java.util.Locale

/** Réglages simples ; rien de secret ici (le modèle tourne sur le téléphone, pas de clé). */
class Prefs(context: Context) {

    private val p = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Étiquette BCP‑47 de la langue des explications ; vide = langue du téléphone. */
    var langue: String
        get() = p.getString(LANGUE, "").orEmpty()
        set(v) = p.edit().putString(LANGUE, v).apply()

    /**
     * Langue des explications. Si celle du téléphone n'est pas prise en charge, on retombe
     * sur l'anglais : sans exemple type dans la langue visée, le modèle répond en anglais
     * de toute façon, autant l'assumer que de livrer un mélange.
     */
    val localeExplication: Locale
        get() {
            if (langue.isNotBlank()) return Locale.forLanguageTag(langue)
            val systeme = Locale.getDefault()
            return if (systeme.language in LANGUES) systeme else Locale.ENGLISH
        }

    /** Clé de regroupement des mots appris : la langue seule (« fr »), pas la région. */
    val codeLangue: String get() = localeExplication.language

    var profilEnfant: Boolean
        get() = p.getBoolean(PROFIL_ENFANT, false)
        set(v) = p.edit().putBoolean(PROFIL_ENFANT, v).apply()

    var lectureAuto: Boolean
        get() = p.getBoolean(LECTURE_AUTO, true)
        set(v) = p.edit().putBoolean(LECTURE_AUTO, v).apply()

    /**
     * Processeur utilisé par le modèle : "auto", "gpu" ou "cpu". Le GPU décode plus vite
     * mais doit compiler ses noyaux au chargement (jusqu'à 45 s sur certains téléphones),
     * alors que le CPU démarre presque instantanément — ce qui peut gagner sur une réponse
     * courte. "auto" = CPU pour les petits modèles, GPU au-delà.
     */
    var backend: String
        get() = p.getString(BACKEND, AUTO) ?: AUTO
        set(v) = p.edit().putString(BACKEND, v).apply()

    /** Identifiant du modèle choisi dans le catalogue ; vide = aucun. */
    var modeleId: String
        get() = p.getString(MODELE_ID, "").orEmpty()
        set(v) = p.edit().putString(MODELE_ID, v).apply()

    /** Téléchargement en cours dans le gestionnaire Android ; -1 = aucun. */
    var telechargementId: Long
        get() = p.getLong(TELECHARGEMENT_ID, -1L)
        set(v) = p.edit().putLong(TELECHARGEMENT_ID, v).apply()

    var serie: Int
        get() = p.getInt(SERIE, 0)
        set(v) = p.edit().putInt(SERIE, v).apply()

    var meilleureSerie: Int
        get() = p.getInt(MEILLEURE_SERIE, 0)
        set(v) = p.edit().putInt(MEILLEURE_SERIE, v).apply()

    /**
     * Copie locale du droit d'accès acheté. Google Play reste la référence : elle est
     * revérifiée à chaque lancement, cette copie ne sert qu'à fonctionner hors ligne.
     */
    var debloque: Boolean
        get() = p.getBoolean(DEBLOQUE, false)
        set(v) = p.edit().putBoolean(DEBLOQUE, v).apply()

    /**
     * Explications déjà consommées sur l'essai gratuit. Stockée dans le téléphone, donc
     * remise à zéro si l'utilisateur efface les données de l'appli — accepté : seul le
     * déblocage payant a besoin d'être infalsifiable, et lui vient de Google Play.
     */
    var essaiUtilise: Int
        get() = p.getInt(ESSAI_UTILISE, 0)
        set(v) = p.edit().putInt(ESSAI_UTILISE, v).apply()

    val essaiRestant: Int get() = (ESSAI_OFFERT - essaiUtilise).coerceAtLeast(0)

    /** Vrai si une nouvelle explication peut être produite. */
    val peutExpliquer: Boolean get() = debloque || essaiRestant > 0

    companion object {
        const val AUTO = "auto"
        const val GPU = "gpu"
        const val CPU = "cpu"

        /**
         * Explications offertes avant l'achat. Un compte d'explications plutôt qu'une durée :
         * le modèle pèse 2 Go à télécharger, et un essai en jours pourrait s'écouler avant
         * que l'utilisateur ait vraiment essayé.
         */
        const val ESSAI_OFFERT = 15

        /**
         * Seule source de vérité des langues d'explication. Une langue n'entre ici que si
         * `prompt_exemple_*` est rédigé dans `values-xx/` : c'est l'exemple, pas la
         * consigne, qui décide de la langue de sortie du modèle.
         */
        val LANGUES = listOf("en", "fr")

        private const val LANGUE = "langue"
        private const val BACKEND = "backend"
        private const val PROFIL_ENFANT = "profil_enfant"
        private const val LECTURE_AUTO = "lecture_auto"
        private const val MODELE_ID = "modele_id"
        private const val TELECHARGEMENT_ID = "telechargement_id"
        private const val DEBLOQUE = "debloque"
        private const val ESSAI_UTILISE = "essai_utilise"
        private const val SERIE = "serie"
        private const val MEILLEURE_SERIE = "meilleure_serie"
    }
}
