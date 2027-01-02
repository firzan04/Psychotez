package id.psychotez.progress

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Query
import androidx.room3.Upsert
import id.psychotez.backup.DecisionKind

/**
 * Something that the user decided about a question. The question bank can be lost together with the phone, because it is never backed up.
 * This table is, so the decision is there again as soon as the same file is imported.
 * @property valueJson ids, letters and numbers. Only for [DecisionKind.OWN_QUESTION] it holds a question, the one that the user wrote
 */
@Entity(tableName = "user_decision", primaryKeys = ["itemId", "kind"])
data class DecisionRow(val itemId: String, val kind: DecisionKind, val valueJson: String, val updatedAt: Long)

@Dao
interface DecisionDao {
    @Upsert suspend fun save(rows: List<DecisionRow>)
    @Query("SELECT * FROM user_decision ORDER BY updatedAt, itemId") suspend fun all(): List<DecisionRow>
    @Query("SELECT * FROM user_decision WHERE kind = :kind ORDER BY updatedAt, itemId") suspend fun all(kind: DecisionKind): List<DecisionRow>
    @Query("SELECT * FROM user_decision WHERE itemId IN (:items)") suspend fun of(items: List<String>): List<DecisionRow>
    @Query("DELETE FROM user_decision WHERE itemId IN (:items) AND kind IN (:kinds)") suspend fun drop(items: List<String>, kinds: List<DecisionKind>)
    @Query("DELETE FROM user_decision WHERE kind = :kind") suspend fun dropAll(kind: DecisionKind)
}
