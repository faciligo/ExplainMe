package com.faciligo.explainme.data.modele

import android.app.ActivityManager
import android.content.Context
import com.faciligo.explainme.R

/** Un modèle que l'appli sait télécharger et exécuter. Tous sous licence Apache 2.0, dépôts non verrouillés. */
data class ModeleDisponible(
    val id: String,
    val nom: String,
    val fichier: String,
    val url: String,
    val octets: Long,
    /** RAM totale conseillée, en Go ; sert à choisir le modèle proposé par défaut. */
    val ramMinGo: Int,
    val descriptionRes: Int,
    /**
     * Ajouté au prompt pour couper la réflexion des modèles qui en font par défaut :
     * Qwen3 produit sinon un bloc `<think>` de plusieurs centaines de jetons avant de
     * répondre, invisible pour l'utilisateur mais payé en temps d'attente.
     */
    val suffixePrompt: String? = null,
    /**
     * Fichier compilé pour le GPU uniquement : il ne contient pas les signatures
     * `TF_LITE_PREFILL_DECODE` du CPU, qui échouerait avec une erreur obscure.
     */
    val gpuSeulement: Boolean = false,
)

object Catalogue {

    private const val HF = "https://huggingface.co"

    val GEMMA4_E2B = ModeleDisponible(
        id = "gemma4-e2b",
        nom = "Gemma 4 E2B",
        fichier = "gemma-4-E2B-it-gpu.litertlm",
        url = "$HF/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it-gpu.litertlm",
        octets = 2_008_432_640L,
        ramMinGo = 6,
        descriptionRes = R.string.modele_desc_gemma4,
        gpuSeulement = true,
    )

    /**
     * Uniquement des Gemma : seule famille à la fois sous Apache 2.0 et librement
     * téléchargeable. Les Gemma 2 et 3 (dont le 1B de 600 Mo) sont sous licence Gemma et
     * derrière une acceptation de licence, donc impossibles à récupérer sans compte.
     *
     * E4B (2,8 Go) a été essayé puis retiré le 2026-09-21 : 21 s de génération contre 7,6 s
     * pour E2B, sans gain de qualité mesurable sur les cas testés.
     */
    val tous: List<ModeleDisponible> = listOf(GEMMA4_E2B)

    fun parId(id: String): ModeleDisponible? = tous.firstOrNull { it.id == id }

    fun ramGo(context: Context): Int {
        val infos = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(infos)
        return Math.round(infos.totalMem / 1_073_741_824.0).toInt()
    }

    /** Le plus capable que la RAM du téléphone permet raisonnablement. */
    fun recommande(ramGo: Int): ModeleDisponible =
        tous.sortedByDescending { it.ramMinGo }.firstOrNull { ramGo >= it.ramMinGo } ?: GEMMA4_E2B
}
