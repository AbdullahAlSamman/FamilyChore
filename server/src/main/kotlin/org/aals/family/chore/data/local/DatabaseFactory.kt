package org.aals.family.chore.data.local

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import org.aals.family.chore.core.domain.validation.BehaviorValidator
import org.aals.family.chore.core.domain.validation.RewardValidator
import org.aals.family.chore.data.repository.insertMissingDefaultBehaviors
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.experimental.newSuspendedTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File

object DatabaseFactory {
    fun init() {
        val databasePath = "data"
        val directory = File(databasePath)
        if (!directory.exists()) {
            directory.mkdirs()
        }

        val config = HikariConfig().apply {
            jdbcUrl = "jdbc:sqlite:$databasePath/familychore.db"
            driverClassName = "org.sqlite.JDBC"
            maximumPoolSize = 3
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_SERIALIZABLE"
            validate()
        }
        val dataSource = HikariDataSource(config)
        Database.connect(dataSource)

        transaction {
            SchemaUtils.createMissingTablesAndColumns(FamiliesTable, UsersTable, PinsTable, TransactionsTable, RewardsTable, RewardRequestsTable, RewardAuditTable, ChoresTable, ChoreProofsTable, ChoreAuditTable, AuthTokensTable, BehaviorsTable, BehaviorAuditTable, ServerInfoTable)
            insertMissingDefaultBehaviors()
        }
    }

    suspend fun <T> dbQuery(block: suspend () -> T): T =
        newSuspendedTransaction(Dispatchers.IO) { block() }
}

/** One row. */
object ServerInfoTable : Table("server_info") {
    val id = varchar("id", 50)

    override val primaryKey = PrimaryKey(id)
}

object FamiliesTable : Table("families") {
    val id = varchar("id", 50)
    val name = varchar("name", 100)

    override val primaryKey = PrimaryKey(id)
}

object UsersTable : Table("users") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val nickname = varchar("nickname", 100)
    val role = varchar("role", 20)
    val points = integer("points").default(0)
    val requiresPin = bool("requires_pin").default(true)

    override val primaryKey = PrimaryKey(id)
}

/** Issued bearer tokens, stored as SHA-256 so a leaked database cannot be replayed. A revoked token is deleted. */
object AuthTokensTable : Table("auth_tokens") {
    val tokenHash = varchar("token_hash", 64)
    val kind = varchar("kind", 10)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val userId = varchar("user_id", 50).references(UsersTable.id).nullable()
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(tokenHash)
}

object PinsTable : Table("pins") {
    val userId = varchar("user_id", 50) references UsersTable.id
    val pin = varchar("pin", 64)

    override val primaryKey = PrimaryKey(userId)
}

object TransactionsTable : Table("transactions") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val userId = varchar("user_id", 50) references UsersTable.id
    val adminId = varchar("admin_id", 50).nullable()
    val amount = integer("amount")
    val type = varchar("type", 20)
    val timestamp = long("timestamp")
    val note = varchar("note", BehaviorValidator.NOTE_MAX_LENGTH).nullable()
    // No references: an entry stays as recorded, whatever happens to its behavior.
    val behaviorId = varchar("behavior_id", 50).nullable()
    val comment = varchar("comment", BehaviorValidator.COMMENT_MAX_LENGTH).nullable()
    val revertsId = varchar("reverts_id", 50).nullable()

    override val primaryKey = PrimaryKey(id)
}

/** A family's rewards. Rows are only hidden ([isRemoved]), never deleted. New columns need defaults: older databases have the table. */
object RewardsTable : Table("rewards") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val title = varchar("title", 100)
    val description = varchar("description", RewardValidator.DESCRIPTION_MAX_LENGTH)
    val pointCost = integer("point_cost")
    val iconName = text("icon_name").nullable()
    val createdAt = long("created_at").default(0)
    val isRemoved = bool("is_removed").default(false)

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId)
    }
}

/** The children's requests. Title, price and icon are those of the reward when the child asked. Rows are never deleted. */
object RewardRequestsTable : Table("reward_requests") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val rewardId = varchar("reward_id", 50)
    val userId = varchar("user_id", 50) references UsersTable.id
    val rewardTitle = varchar("reward_title", 100)
    val pointCost = integer("point_cost")
    val iconName = text("icon_name").nullable()
    val status = varchar("status", 20)
    val createdAt = long("created_at")
    val decidedBy = varchar("decided_by", 50).nullable()
    val decidedAt = long("decided_at").nullable()

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId, userId)
    }
}

/** Who changed a reward or a request, written in the DB transaction of the change. Rows are never changed or deleted. */
object RewardAuditTable : Table("reward_audit") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val rewardId = varchar("reward_id", 50)
    /** Null for a change of the reward itself. */
    val requestId = varchar("request_id", 50).nullable()
    val actorId = varchar("actor_id", 50)
    val action = varchar("action", 20)
    val detail = text("detail")
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId, rewardId)
    }
}

object ChoresTable : Table("chores") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val name = varchar("name", 100)
    val description = varchar("description", 255).nullable()
    val points = integer("points")
    val status = varchar("status", 20)
    val assignedTo = varchar("assigned_to", 50) references UsersTable.id
    val createdBy = varchar("created_by", 50) references UsersTable.id
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    val recurrence = varchar("recurrence", 20).default("NONE")
    val activeDays = varchar("active_days", 50).default("")
    val activeWindowStart = integer("active_window_start").nullable()
    val activeWindowEnd = integer("active_window_end").nullable()
    val penalty = integer("penalty").default(0)
    val requiresPhotoProof = bool("requires_photo_proof").default(false)
    // Unbounded: holds a preset key ("bundled:..."), a stored file name ("<uuid>_<original name>", 37 + name length)
    // or, until the image upload replaces it, the creating device's local file path. A fixed varchar overflowed (T43).
    // The size cap lives in the shared ChoreValidator.ICON_NAME_MAX_LENGTH (checked on create), not in the column.
    val iconName = text("icon_name").nullable()
    val parentChoreId = varchar("parent_chore_id", 50).nullable()
    val dueDate = long("due_date").nullable()
    val proofFileId = varchar("proof_file_id", 255).nullable()

    override val primaryKey = PrimaryKey(id)
}

/** A family's behavior list. Rows are only hidden ([isRemoved]), never deleted. */
object BehaviorsTable : Table("behaviors") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val name = varchar("name", BehaviorValidator.NAME_MAX_LENGTH)
    val points = integer("points")
    val createdAt = long("created_at")
    val isRemoved = bool("is_removed").default(false)

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId)
    }
}

/** Who changed the behavior list, written in the DB transaction of the change. Rows are never changed or deleted. */
object BehaviorAuditTable : Table("behavior_audit") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val behaviorId = varchar("behavior_id", 50)
    // No reference to users: the defaults are added by SYSTEM_ACTOR_ID.
    val actorId = varchar("actor_id", 50)
    val action = varchar("action", 20)
    val detail = text("detail")
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId, behaviorId)
    }
}

/** Every photo-proof submission. Rows are never deleted: parents compare attempts and the table is the proof audit trail. */
object ChoreProofsTable : Table("chore_proofs") {
    val id = varchar("id", 50)
    val choreId = varchar("chore_id", 100)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val fileId = varchar("file_id", 255)
    val uploadedAt = long("uploaded_at")
    val outcome = varchar("outcome", 20)
    val decidedAt = long("decided_at").nullable()
    val decidedBy = varchar("decided_by", 50).nullable()

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId, choreId)
    }
}

/** Who did what to a chore, written in the DB transaction of the change. Rows are never changed or deleted. */
object ChoreAuditTable : Table("chore_audit") {
    val id = varchar("id", 50)
    val familyId = varchar("family_id", 50) references FamiliesTable.id
    val choreId = varchar("chore_id", 50)
    // No reference to users: the chore job acts as SYSTEM_ACTOR_ID.
    val actorId = varchar("actor_id", 50)
    val action = varchar("action", 20)
    val fromStatus = varchar("from_status", 20).nullable()
    val toStatus = varchar("to_status", 20).nullable()
    /** Proof file, the old and new icon, or whose work someone else's session submitted. */
    val detail = text("detail").nullable()
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)

    init {
        index(isUnique = false, familyId, choreId)
    }
}
