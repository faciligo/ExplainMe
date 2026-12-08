package com.faciligo.explainme.data.ia

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.faciligo.explainme.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/** Ce que le modèle a répondu, une fois le format analysé. */
data class ReponseModele(val explication: String, val exemple: String)

/**
 * Gemma exécuté sur le téléphone par LiteRT-LM. Aucune donnée ne quitte l'appareil.
 * L'initialisation du moteur est lente (plusieurs secondes) : une seule fois, puis réutilisée.
 */
class MoteurLocal(
    private val cheminModele: String,
    private val cacheDir: File,
    private val backendVoulu: String,
    private val journaliser: (String) -> Unit,
) : Closeable {

    private var engine: Engine? = null
    private val verrou = Mutex()

    val estPret: Boolean get() = engine != null

    suspend fun preparer() = verrou.withLock {
        if (engine != null) return@withLock
        withContext(Dispatchers.IO) {
            // Le GPU décode plus vite, mais compile ses noyaux au chargement — jusqu'à 45 s
            // sur certains téléphones. Le CPU démarre presque instantanément, ce qui peut
            // gagner sur une réponse courte, d'où le choix laissé à l'utilisateur.
            engine = when (backendVoulu) {
                Prefs.CPU -> creer(Backend.CPU())
                Prefs.GPU -> creer(Backend.GPU()) ?: creer(Backend.CPU())
                else -> creer(Backend.CPU()) ?: creer(Backend.GPU())
            } ?: throw IllegalStateException("aucun backend LiteRT-LM utilisable")
        }
    }

    private fun creer(backend: Backend): Engine? = try {
        val debut = System.currentTimeMillis()
        Engine(EngineConfig(modelPath = cheminModele, backend = backend, cacheDir = cacheDir.path)).also {
            it.initialize()
            journaliser("moteur prêt ($backend) en ${System.currentTimeMillis() - debut} ms")
        }
    } catch (e: Throwable) {
        journaliser("moteur échec ($backend) : ${e.javaClass.simpleName} ${e.message}")
        null
    }

    /** Émet le texte cumulé à chaque morceau reçu, pour l'afficher au fil de l'eau. */
    fun generer(instructionSysteme: String, prompt: String, maxJetons: Int = MAX_JETONS): Flow<String> = flow {
        val moteur = engine ?: throw IllegalStateException("moteur non préparé")
        val conversation = moteur.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(instructionSysteme),
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
                // Sans plafond, la génération tourne jusqu'à ce que le modèle s'arrête de
                // lui-même : en repli CPU, cela coûtait des dizaines de secondes. Deux
                // phrases et un exemple tiennent largement dans cette limite.
                maxOutputToken = maxJetons,
            )
        )
        try {
            val debut = System.currentTimeMillis()
            var premierMorceau = 0L
            val cumul = StringBuilder()
            conversation.sendMessageAsync(prompt).collect { morceau ->
                if (premierMorceau == 0L) premierMorceau = System.currentTimeMillis() - debut
                cumul.append(morceau.toString())
                emit(cumul.toString())
            }
            val total = System.currentTimeMillis() - debut
            journaliser("génération ${total} ms (1er morceau ${premierMorceau} ms, ${cumul.length} caractères)")
            journaliser("brut «${cumul.toString().replace("\n", "⏎").take(300)}»")
        } finally {
            conversation.close()
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        engine?.close()
        engine = null
    }

    companion object {
        private const val MAX_JETONS = 200

        /** Étape 1 : une expression de remplacement, pas une explication. */
        const val MAX_JETONS_SENS = 40

        /** Ne garde que la première ligne utile, débarrassée des guillemets et libellés. */
        fun premiereLigne(brut: String): String =
            brut.replace(REFLEXION, "")
                .lineSequence()
                .map { it.trim().trim('"', '«', '»', '*', '-', '.', ' ') }
                .firstOrNull { it.length in 2..120 }
                .orEmpty()

        /** Bloc de raisonnement des modèles « à réflexion » (Qwen3), à ne jamais afficher. */
        private val REFLEXION = Regex("(?is)<think>.*?(</think>|$)")

        /**
         * Lit le format demandé (« MEANING: … EXAMPLE: … »). Si le modèle ne l'a pas
         * respecté, tout le texte devient l'explication plutôt que de perdre la réponse.
         */
        fun analyser(texte: String): ReponseModele {
            val propre = texte.replace(REFLEXION, "").trim()
            // Les deux-points sont optionnels : le modèle écrit parfois « MEANING » seul
            // sur sa ligne, et l'analyse échouait alors en affichant les libellés brutes.
            val regex = Regex("(?is)MEANING\\s*:?\\s*(.*?)\\s*EXAMPLE\\s*:?\\s*(.*)")
            val m = regex.find(propre)
            if (m != null) {
                return ReponseModele(nettoyer(m.groupValues[1]), nettoyer(m.groupValues[2]))
            }
            val sansEtiquette = propre.replaceFirst(Regex("(?i)^MEANING\\s*:?\\s*"), "")
            return ReponseModele(nettoyer(sansEtiquette), "")
        }

        private fun nettoyer(s: String) = s.trim().trim('*', '_', '"', '«', '»', ' ')
    }
}
