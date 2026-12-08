package com.faciligo.explainme.data.modele

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.faciligo.explainme.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/**
 * Où se trouve le fichier de modèle (`.litertlm`) et comment l'obtenir.
 *
 * Le téléchargement passe par le gestionnaire de téléchargements d'Android : reprise
 * automatique, notification système, et il continue même si l'appli est fermée. Un modèle
 * n'est considéré disponible que si son fichier a exactement la taille attendue.
 * En développement, un fichier peut aussi être importé depuis le sélecteur de documents.
 */
class ModeleSource(
    private val context: Context,
    private val prefs: Prefs,
    private val journaliser: (String) -> Unit,
) {
    private val dm: DownloadManager by lazy {
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    }

    private val dossier: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, DOSSIER).apply { mkdirs() }

    private val fichierImporte: File get() = File(context.filesDir, FICHIER_IMPORT)

    sealed class Etat {
        data class EnCours(val pourcent: Int, val recu: Long, val total: Long) : Etat()
        object Pret : Etat()
        data class Echec(val raison: String) : Etat()
    }

    fun fichierDe(m: ModeleDisponible): File = File(dossier, m.fichier)

    fun estComplet(m: ModeleDisponible): Boolean = fichierDe(m).length() == m.octets

    val modeleChoisi: ModeleDisponible? get() = Catalogue.parId(prefs.modeleId)

    /** Chemin du modèle prêt à l'emploi, ou null. Le fichier importé (développement) a priorité. */
    fun cheminModele(): String? {
        if (fichierImporte.length() > 0) return fichierImporte.absolutePath
        val m = modeleChoisi ?: return null
        return if (estComplet(m)) fichierDe(m).absolutePath else null
    }

    val estDisponible: Boolean get() = cheminModele() != null

    /** Identifiant d'un téléchargement encore actif, pour reprendre son suivi après un redémarrage. */
    fun telechargementEnCours(): Long? {
        val id = prefs.telechargementId
        if (id < 0) return null
        val statut = interroger(id)?.statut ?: return null
        return if (statut == DownloadManager.STATUS_PENDING || statut == DownloadManager.STATUS_RUNNING ||
            statut == DownloadManager.STATUS_PAUSED
        ) id else null
    }

    /** [surDonneesMobiles] faux : le système attend le Wi‑Fi, sans rien consommer du forfait. */
    fun telecharger(m: ModeleDisponible, surDonneesMobiles: Boolean = true): Flow<Etat> {
        fichierDe(m).delete()
        val requete = DownloadManager.Request(Uri.parse(m.url))
            .setTitle(m.nom)
            .setDestinationInExternalFilesDir(context, null, "$DOSSIER/${m.fichier}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(surDonneesMobiles)
            .setAllowedOverRoaming(false)
        val id = try {
            dm.enqueue(requete)
        } catch (e: Exception) {
            journaliser("modele enqueue impossible : ${e.javaClass.simpleName} ${e.message}")
            return flow { emit(Etat.Echec(e.message ?: e.javaClass.simpleName)) }
        }
        prefs.modeleId = m.id
        prefs.telechargementId = id
        journaliser("modele téléchargement ${m.id} lancé (#$id)")
        return suivre(id)
    }

    fun suivre(id: Long): Flow<Etat> = flow {
        while (true) {
            val info = interroger(id)
            if (info == null) {
                prefs.telechargementId = -1
                emit(Etat.Echec("téléchargement introuvable"))
                return@flow
            }
            when (info.statut) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.telechargementId = -1
                    journaliser("modele téléchargement #$id terminé (${info.recu} octets)")
                    emit(Etat.Pret)
                    return@flow
                }
                DownloadManager.STATUS_FAILED -> {
                    prefs.telechargementId = -1
                    journaliser("modele téléchargement #$id échoué raison=${info.raison}")
                    emit(Etat.Echec(info.raison.toString()))
                    return@flow
                }
                else -> {
                    val pourcent = if (info.total > 0) (100 * info.recu / info.total).toInt() else 0
                    emit(Etat.EnCours(pourcent, info.recu, info.total))
                }
            }
            delay(700)
        }
    }.flowOn(Dispatchers.IO)

    private class Info(val statut: Int, val recu: Long, val total: Long, val raison: Int)

    private fun interroger(id: Long): Info? {
        val curseur = dm.query(DownloadManager.Query().setFilterById(id)) ?: return null
        curseur.use { c ->
            if (!c.moveToFirst()) return null
            return Info(
                statut = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                recu = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                raison = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
            )
        }
    }

    /** Copie un fichier choisi par l'utilisateur ; émet l'avancement en pourcent. */
    fun importer(uri: Uri): Flow<Int> = flow {
        val taille = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        val temporaire = File(context.filesDir, "$FICHIER_IMPORT.partiel")
        context.contentResolver.openInputStream(uri)?.use { entree ->
            temporaire.outputStream().use { sortie ->
                val tampon = ByteArray(1 shl 20)
                var copie = 0L
                var dernierPourcent = -1
                while (true) {
                    val n = entree.read(tampon)
                    if (n < 0) break
                    sortie.write(tampon, 0, n)
                    copie += n
                    if (taille > 0) {
                        val pourcent = (100 * copie / taille).toInt()
                        if (pourcent != dernierPourcent) {
                            dernierPourcent = pourcent
                            emit(pourcent)
                        }
                    }
                }
            }
        } ?: throw IllegalStateException("fichier illisible")
        if (!temporaire.renameTo(fichierImporte)) throw IllegalStateException("renommage impossible")
        journaliser("modele importé ${fichierImporte.length()} octets")
        emit(100)
    }.flowOn(Dispatchers.IO)

    fun supprimer() {
        prefs.telechargementId.takeIf { it >= 0 }?.let { dm.remove(it) }
        fichierImporte.delete()
        dossier.listFiles()?.forEach { it.delete() }
        prefs.modeleId = ""
        prefs.telechargementId = -1
        journaliser("modele(s) supprimé(s)")
    }

    companion object {
        private const val DOSSIER = "modeles"
        private const val FICHIER_IMPORT = "import.litertlm"
    }
}
