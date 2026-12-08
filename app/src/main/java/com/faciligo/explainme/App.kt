package com.faciligo.explainme

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.room.Room
import com.faciligo.explainme.data.achat.Achat
import com.faciligo.explainme.data.cache.AppDatabase
import com.faciligo.explainme.data.ia.MoteurLocal
import com.faciligo.explainme.data.modele.ModeleSource
import com.faciligo.explainme.data.prefs.Prefs
import com.faciligo.explainme.data.modele.Catalogue
import com.faciligo.explainme.domain.ExpliquerUseCase
import com.faciligo.explainme.domain.Gabarits
import com.faciligo.explainme.domain.QuizUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Point d'assemblage des composants (pas de framework d'injection, pour rester lisible). */
class App : Application() {

    val prefs: Prefs by lazy { Prefs(this) }

    val db: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "explainme.db").build()
    }

    val modeleSource: ModeleSource by lazy { ModeleSource(this, prefs, ::journaliser) }

    private var moteurCourant: MoteurLocal? = null
    private var cheminMoteur: String? = null
    private var backendMoteur: String? = null

    /** Un seul moteur vivant ; recréé si le fichier de modèle a changé (import, suppression). */
    @Synchronized
    fun moteur(): MoteurLocal? {
        val chemin = modeleSource.cheminModele()
        if (chemin != cheminMoteur || backendVoulu() != backendMoteur) {
            moteurCourant?.close()
            moteurCourant = chemin?.let { MoteurLocal(it, cacheNoyaux, backendVoulu(), ::journaliser) }
            cheminMoteur = chemin
            backendMoteur = backendVoulu()
        }
        return moteurCourant
    }

    /** « auto » = CPU pour les petits modèles, dont le décodage suffit sans compiler de noyaux GPU. */
    private fun backendVoulu(): String {
        val modele = modeleSource.modeleChoisi
        if (modele?.gpuSeulement == true) return Prefs.GPU
        if (prefs.backend != Prefs.AUTO) return prefs.backend
        return if ((modele?.octets ?: 0L) < 1_500_000_000L) Prefs.CPU else Prefs.GPU
    }

    /** Recrée le moteur quand l'adulte change de processeur dans les réglages. */
    @Synchronized
    fun oublierMoteur() {
        moteurCourant?.close()
        moteurCourant = null
        cheminMoteur = null
    }

    /**
     * Noyaux GPU compilés : dans `filesDir` et non `cacheDir`, qu'Android vide quand il
     * veut. Les perdre coûte 8 à 24 secondes de recompilation au chargement suivant.
     */
    private val cacheNoyaux: File by lazy { File(filesDir, "litertlm").apply { mkdirs() } }

    /** Chauffe le moteur dès le lancement, pour que l'attente n'arrive pas sur le premier mot. */
    fun prechauffer() {
        val moteur = moteur() ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                moteur.preparer()
            } catch (e: Throwable) {
                journaliser("préchauffage échoué : ${e.javaClass.simpleName} ${e.message}")
            }
        }
    }

    val expliquer: ExpliquerUseCase by lazy {
        ExpliquerUseCase(
            moteurFactory = ::moteur,
            dao = db.motDao(),
            prefs = prefs,
            gabarits = Gabarits(
                systeme = { langue, profil, exemple -> getString(R.string.prompt_systeme, langue, profil, exemple) },
                profilEnfant = getString(R.string.prompt_profil_enfant),
                profilAdulte = getString(R.string.prompt_profil_adulte),
                mot = { mot -> getString(R.string.prompt_mot, mot) },
                motDansPhrase = { mot, phrase -> getString(R.string.prompt_mot_phrase, mot, phrase) },
                motDansPhraseCourt = { mot, phrase -> getString(R.string.prompt_mot_phrase_court, mot, phrase) },
                rappelLangue = { langue -> getString(R.string.prompt_langue, langue) },
                rappelContexte = getString(R.string.prompt_rappel_contexte),
                systemeSens = { exemple -> getString(R.string.prompt_systeme_sens, exemple) },
                demandeSens = { mot, phrase, langue -> getString(R.string.prompt_sens, mot, phrase, langue) },
                sensConnu = { mot, sens -> getString(R.string.prompt_sens_connu, mot, sens) },
                systemeNature = { langue, exemple -> getString(R.string.prompt_systeme_nature, langue, exemple) },
                demandeNature = { mot, langue -> getString(R.string.prompt_nature, mot, langue) },
                natureConnue = { nature -> getString(R.string.prompt_nature_connue, nature) },
                exempleEtape1 = ::exempleEtape1PourLangue,
                exemple = ::exemplePourLangue,
                rappelGrammaire = ::rappelGrammairePourLangue,
            ),
        )
    }

    val quiz: QuizUseCase by lazy { QuizUseCase(db.motDao()) }

    /** Déblocage payant. Google Play reste la référence du droit d'accès. */
    val achat: Achat by lazy { Achat(this, prefs, ::journaliser) }

    /**
     * Exemple de réponse dans la langue demandée, lu dans les ressources de cette langue.
     * Vide si nous n'avons pas rédigé d'exemple pour elle : mieux vaut pas d'exemple qu'un
     * exemple en anglais, qui ferait répondre le modèle en anglais.
     */
    private fun exemplePourLangue(locale: Locale, enfant: Boolean, avecPhrase: Boolean): String {
        if (locale.language !in Prefs.LANGUES) return ""
        val config = Configuration(resources.configuration).apply { setLocale(locale) }
        val res = createConfigurationContext(config)
        return res.getString(
            when {
                avecPhrase && enfant -> R.string.prompt_exemple_phrase_enfant
                avecPhrase -> R.string.prompt_exemple_phrase_adulte
                enfant -> R.string.prompt_exemple_enfant
                else -> R.string.prompt_exemple_adulte
            }
        )
    }

    /**
     * Exemple de l'étape 1, dans la langue demandée. Le prompt par défaut contenait un
     * exemple en français : pour un utilisateur anglophone, l'étape 1 aurait basculé en
     * français, le même piège que pour l'explication elle-même.
     */
    private fun exempleEtape1PourLangue(locale: Locale, nature: Boolean): String {
        val res = if (locale.language in Prefs.LANGUES) {
            val config = Configuration(resources.configuration).apply { setLocale(locale) }
            createConfigurationContext(config)
        } else {
            this
        }
        return res.getString(if (nature) R.string.prompt_exemple_nature else R.string.prompt_exemple_sens)
    }

    /**
     * Rappel d'une règle de grammaire propre à la langue, si nous en avons rédigé une.
     * Ex. : en français, « ton/ta » suit une règle d'élision (« ton histoire », jamais
     * « ta histoire ») que le modèle enfreint parfois — d'où ce rappel explicite.
     */
    private fun rappelGrammairePourLangue(locale: Locale): String {
        if (locale.language != "fr") return ""
        val config = Configuration(resources.configuration).apply { setLocale(locale) }
        return createConfigurationContext(config).getString(R.string.prompt_grammaire_fr)
    }

    // --- Diagnostic sans adb : journal et trace du dernier plantage, relus depuis l'accueil ---

    private val diagnostic by lazy { getSharedPreferences("diagnostic", Context.MODE_PRIVATE) }

    var dernierPlantage: String?
        get() = diagnostic.getString(PLANTAGE, null)
        set(v) {
            diagnostic.edit().apply { if (v == null) remove(PLANTAGE) else putString(PLANTAGE, v) }.commit()
        }

    var journal: String
        get() = diagnostic.getString(JOURNAL, "").orEmpty()
        set(v) = diagnostic.edit().putString(JOURNAL, v).apply()

    fun journaliser(ligne: String) {
        val quand = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date())
        val lignes = journal.split("\n").filter { it.isNotBlank() } + "$quand · $ligne"
        journal = lignes.takeLast(80).joinToString("\n")
    }

    override fun onCreate() {
        super.onCreate()
        installerCapturePlantage()
        // Ici et non dans MainActivity : une sélection venue du navigateur ouvre
        // ProcessTextActivity sans passer par l'accueil, et payait alors les 10 s de
        // chargement après le geste au lieu de pendant.
        prechauffer()
    }

    private fun installerCapturePlantage() {
        val precedent = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { fil, e ->
            try {
                val quand = SimpleDateFormat("dd/MM HH:mm", Locale.ROOT).format(Date())
                val pile = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()
                dernierPlantage = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · $quand · ${fil.name}\n\n$pile"
            } catch (_: Throwable) {
            }
            precedent?.uncaughtException(fil, e)
        }
    }

    private companion object {
        const val PLANTAGE = "plantage"
        const val JOURNAL = "journal"
    }
}
