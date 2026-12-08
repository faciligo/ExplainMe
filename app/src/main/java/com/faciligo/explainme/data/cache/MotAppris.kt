package com.faciligo.explainme.data.cache

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase

/**
 * Un mot déjà expliqué. Sert de cache (pas de recalcul) et de matière au quiz de révision,
 * avec un système de boîtes de Leitner : bonne réponse → boîte suivante et révision plus
 * lointaine ; mauvaise réponse → retour en boîte 1.
 */
@Entity(tableName = "mots", primaryKeys = ["mot", "langue"])
data class MotAppris(
    val mot: String,
    /** Code langue ISO à deux lettres (« fr »), la langue dans laquelle il a été expliqué. */
    val langue: String,
    val explication: String,
    val exemple: String,
    val phrase: String?,
    val date: Long,
    val boite: Int,
    val prochaineRevision: Long,
    val reussites: Int,
    val echecs: Int,
)

@Dao
interface MotDao {
    @Query("SELECT * FROM mots WHERE mot = :mot AND langue = :langue LIMIT 1")
    suspend fun trouver(mot: String, langue: String): MotAppris?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enregistrer(m: MotAppris)

    @Query("SELECT * FROM mots ORDER BY date DESC LIMIT :limite")
    suspend fun recents(limite: Int): List<MotAppris>

    @Query("SELECT * FROM mots WHERE langue = :langue ORDER BY date DESC")
    suspend fun tous(langue: String): List<MotAppris>

    @Query("SELECT COUNT(*) FROM mots WHERE langue = :langue")
    suspend fun compter(langue: String): Int

    @Query("SELECT * FROM mots WHERE langue = :langue AND prochaineRevision <= :maintenant ORDER BY prochaineRevision ASC LIMIT :limite")
    suspend fun aRevoir(langue: String, maintenant: Long, limite: Int): List<MotAppris>

    @Query("DELETE FROM mots")
    suspend fun toutSupprimer()
}

@Database(entities = [MotAppris::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun motDao(): MotDao
}
