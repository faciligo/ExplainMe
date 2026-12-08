package com.faciligo.explainme.ui

import android.content.DialogInterface
import android.content.Intent
import android.graphics.Typeface
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.faciligo.explainme.App
import com.faciligo.explainme.BuildConfig
import com.faciligo.explainme.R
import com.faciligo.explainme.databinding.SheetExplicationBinding
import com.faciligo.explainme.domain.ExpliquerUseCase
import com.faciligo.explainme.domain.Resultat

/**
 * La feuille d'explication. Si le texte reçu contient plusieurs mots, elle propose
 * d'abord de choisir lequel expliquer ; la phrase complète sert alors de contexte.
 */
class ExplainBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetExplicationBinding? = null
    private val binding get() = _binding!!

    private var tts: TextToSpeech? = null
    private var ttsPret = false
    private var texteALire: String? = null
    private var lireDesQuePret = false
    private var travail: Job? = null

    private var motCourant: String = ""
    private var phrase: String? = null

    var onFerme: (() -> Unit)? = null

    private val app get() = requireActivity().application as App
    private val texteRecu: String get() = requireArguments().getString(ARG_TEXTE).orEmpty()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetExplicationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.btnFermer.setOnClickListener { dismiss() }
        binding.btnLire.setOnClickListener { lire() }
        binding.titreMot.setOnClickListener { corrigerLeMot() }
        binding.astuceMot.setOnClickListener { corrigerLeMot() }

        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }

        initialiserTts()
        // Nécessaire pour connaître le prix et l'état du déblocage si l'essai se termine ici.
        app.achat.connecter {}

        val mots = ExpliquerUseCase.motsDe(texteRecu)
        if (mots.size > 1) proposerLeChoix(mots) else lancer(texteRecu.trim(), null)
    }

    private fun proposerLeChoix(mots: List<String>) {
        binding.titreMot.text = texteRecu.trim().take(80)
        binding.astuceMot.isVisible = false
        binding.choisirTitre.isVisible = true
        binding.choixMots.isVisible = true
        binding.btnLire.isVisible = false
        binding.choixMots.removeAllViews()
        mots.forEach { mot ->
            binding.choixMots.addView(Chip(requireContext()).apply {
                text = mot
                textSize = 18f
                setOnClickListener { lancer(mot, texteRecu.trim()) }
            })
        }
    }

    private fun lancer(mot: String, contexte: String?) {
        motCourant = mot
        phrase = contexte
        binding.choisirTitre.isVisible = false
        binding.choixMots.isVisible = false
        binding.astuceMot.isVisible = true
        binding.btnLire.isVisible = true
        binding.titreMot.text = mot
        montrerChargement()

        travail?.cancel()
        travail = viewLifecycleOwner.lifecycleScope.launch {
            app.expliquer.expliquer(mot, contexte).collect { afficher(it) }
        }
    }

    private fun montrerChargement() {
        binding.chargement.isVisible = true
        messageSysteme(getString(R.string.je_cherche))
        binding.exempleTitre.isVisible = false
        binding.exemple.isVisible = false
        binding.detailDebug.isVisible = false
        binding.btnAction.isVisible = false
        binding.btnLire.isEnabled = false
        texteALire = null
    }

    /** Message de l'appli : en gris et en italique, pour ne pas le confondre avec une explication. */
    private fun messageSysteme(texte: String) {
        binding.texte.text = texte
        binding.texte.setTypeface(null, Typeface.ITALIC)
        binding.texte.setTextColor(ContextCompat.getColor(requireContext(), R.color.texte_systeme))
    }

    private fun explication(texte: String) {
        binding.texte.text = texte
        binding.texte.setTypeface(null, Typeface.NORMAL)
        binding.texte.setTextColor(ContextCompat.getColor(requireContext(), R.color.texte))
    }

    private fun afficher(r: Resultat) {
        when (r) {
            Resultat.Preparation -> {
                binding.chargement.isVisible = true
                messageSysteme(getString(R.string.modele_chargement))
            }
            is Resultat.SensTrouve -> messageSysteme(getString(R.string.sens_trouve, r.sens))
            is Resultat.NatureTrouvee -> messageSysteme(getString(R.string.nature_trouvee, r.nature))
            is Resultat.EnCours -> {
                binding.chargement.isVisible = true
                if (r.texte.isNotBlank()) explication(r.texte)
                if (r.exemple.isNotBlank()) {
                    binding.exempleTitre.isVisible = true
                    binding.exemple.isVisible = true
                    binding.exemple.text = r.exemple
                }
            }
            is Resultat.Ok -> {
                binding.chargement.isVisible = false
                binding.btnLire.isEnabled = true
                binding.titreMot.text = r.mot
                explication(r.explication)
                if (r.exemple.isNotBlank()) {
                    binding.exempleTitre.isVisible = true
                    binding.exemple.isVisible = true
                    binding.exemple.text = r.exemple
                }
                texteALire = listOf(r.explication, r.exemple).filter { it.isNotBlank() }.joinToString(" ")
                if (app.prefs.lectureAuto) lireDesQuePretOuMaintenant()
            }
            Resultat.EssaiTermine -> {
                binding.chargement.isVisible = false
                binding.btnLire.isEnabled = false
                messageSysteme(getString(R.string.essai_termine))
                binding.btnAction.isVisible = true
                binding.btnAction.text = app.achat.prix
                    ?.let { getString(R.string.achat_debloquer_prix, it) }
                    ?: getString(R.string.achat_debloquer)
                binding.btnAction.setOnClickListener {
                    val activite = activity ?: return@setOnClickListener
                    if (!app.achat.acheter(activite)) {
                        Toast.makeText(activite, R.string.achat_indisponible, Toast.LENGTH_LONG).show()
                    }
                }
            }
            is Resultat.Erreur -> {
                binding.chargement.isVisible = false
                binding.btnLire.isEnabled = false
                messageSysteme(
                    getString(
                        when (r.genre) {
                            Resultat.Erreur.Genre.MOT_VIDE -> R.string.erreur_mot_vide
                            Resultat.Erreur.Genre.MODELE_ABSENT -> R.string.erreur_modele_absent
                            Resultat.Erreur.Genre.AUTRE -> R.string.erreur_modele
                        }
                    )
                )
                if (BuildConfig.DEBUG && r.detail != null) {
                    binding.detailDebug.isVisible = true
                    binding.detailDebug.text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n${r.detail}"
                }
                when (r.genre) {
                    Resultat.Erreur.Genre.MODELE_ABSENT -> {
                        binding.btnAction.isVisible = true
                        binding.btnAction.text = getString(R.string.modele_telecharger)
                        binding.btnAction.setOnClickListener { ouvrirAccueilPourLeModele() }
                    }
                    Resultat.Erreur.Genre.AUTRE -> {
                        binding.btnAction.isVisible = true
                        binding.btnAction.text = getString(R.string.bouton_reessayer)
                        binding.btnAction.setOnClickListener { lancer(motCourant, phrase) }
                    }
                    Resultat.Erreur.Genre.MOT_VIDE -> Unit
                }
            }
        }
    }

    private fun ouvrirAccueilPourLeModele() {
        if (activity is MainActivity) {
            (activity as MainActivity).proposerLeModele()
        } else {
            startActivity(
                Intent(requireContext(), MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_MODELE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        dismiss()
    }

    /** Permet de repartir du bon mot quand le navigateur a envoyé la sélection précédente. */
    private fun corrigerLeMot() {
        val activite = activity ?: return
        val champ = EditText(activite).apply {
            setText(motCourant.ifBlank { texteRecu.trim() })
            inputType = InputType.TYPE_CLASS_TEXT
            setSelectAllOnFocus(true)
            val marge = (24 * resources.displayMetrics.density).toInt()
            setPadding(marge, paddingTop, marge, paddingBottom)
        }
        MaterialAlertDialogBuilder(activite)
            .setTitle(R.string.autre_mot_titre)
            .setView(champ)
            .setPositiveButton(R.string.autre_mot_chercher) { _, _ ->
                val nouveau = champ.text.toString().trim()
                if (nouveau.isNotEmpty()) lancer(nouveau, phrase)
            }
            .setNegativeButton(R.string.annuler, null)
            .show()
    }

    // --- Lecture à voix haute : moteur du système, dans la langue des explications ---

    private fun initialiserTts() {
        tts = TextToSpeech(requireContext()) { statut ->
            ttsPret = statut == TextToSpeech.SUCCESS
            app.journaliser("tts init statut=$statut moteur=${tts?.defaultEngine}")
            if (!ttsPret) return@TextToSpeech
            val langue = tts?.setLanguage(app.prefs.localeExplication)
            app.journaliser("tts setLanguage(${app.prefs.localeExplication.toLanguageTag()})=$langue")
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = Unit
                @Deprecated("requis par l'interface")
                override fun onError(id: String?) = signalerEchecLecture()
                override fun onError(id: String?, code: Int) {
                    app.journaliser("tts onError code=$code")
                    signalerEchecLecture()
                }
            })
            if (lireDesQuePret) lire()
        }
    }

    private fun lireDesQuePretOuMaintenant() {
        if (ttsPret) lire() else lireDesQuePret = true
    }

    private fun lire() {
        val t = texteALire ?: return
        if (!ttsPret) return
        tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "explication-${System.nanoTime()}")
    }

    private fun signalerEchecLecture() {
        activity?.runOnUiThread {
            if (isAdded) Toast.makeText(requireContext(), R.string.erreur_lecture, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        onFerme?.invoke()
    }

    override fun onDestroyView() {
        travail?.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_TEXTE = "texte"
        const val TAG = "explication"

        fun nouvelle(texte: String) = ExplainBottomSheet().apply {
            arguments = Bundle().apply { putString(ARG_TEXTE, texte) }
        }
    }
}
