package com.ivy.data.backup

import com.ivy.data.db.entity.TagAssociationEntity
import com.ivy.data.model.TagId
import com.ivy.data.model.TransactionId
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import java.util.UUID

internal data class BackupRecoveryReport(
    val repairCandidates: ImmutableList<TagAssociationRepairCandidate>,
    val tombstoned: ImmutableList<TagAssociationKey>,
    val errors: ImmutableList<BackupRecoveryError>,
) {
    val isRecoverable: Boolean get() = errors.isEmpty()
    val isClean: Boolean get() = repairCandidates.isEmpty() && errors.isEmpty()
}

internal data class TagAssociationKey(val tag: TagId, val transaction: TransactionId)

internal enum class MissingTagAssociationSide {
    TAG,
    TRANSACTION,
    BOTH,
}

internal data class TagAssociationRepairCandidate(
    val associationKey: TagAssociationKey,
    val missingSide: MissingTagAssociationSide,
    val missingTag: TagId?,
    val missingTransaction: TransactionId?,
)

internal sealed interface BackupRecoveryError {
    data class ConflictingTagState(val tag: TagId) : BackupRecoveryError
    data class ConflictingTransactionState(val transaction: TransactionId) : BackupRecoveryError
    data class DuplicateAssociationKey(val associationKey: TagAssociationKey) : BackupRecoveryError
}

/** Inspects the decoded payload for tag-link recovery without changing it. */
internal object BackupRecoveryPlanner {
    fun plan(payload: IvyWalletCompleteData): BackupRecoveryReport {
        val (deletedTags, activeTags) = payload.tags.partition { it.isDeleted }
        val (deletedTransactions, activeTransactions) = payload.transactions.partition { it.isDeleted }
        val deletedTagIds = deletedTags.map { it.id }.toSet()
        val activeTagIds = activeTags.map { it.id }.toSet()
        val deletedTransactionIds = deletedTransactions.map { it.id }.toSet()
        val activeTransactionIds = activeTransactions.map { it.id }.toSet()

        val conflictingTags = deletedTagIds.intersect(activeTagIds) +
            conflictingIds(activeTags.map { it.backupMergeValue() }) { it.id }
        val conflictingTransactions = deletedTransactionIds.intersect(activeTransactionIds) +
            conflictingIds(activeTransactions.map { it.backupMergeValue() }) { it.id }
        val duplicateAssociations = payload.tagAssociations.groupingBy { it.associationKey() }
            .eachCount().filterValues { it > 1 }.keys
        val errors = buildList<BackupRecoveryError> {
            conflictingTags.mapTo(this) { BackupRecoveryError.ConflictingTagState(TagId(it)) }
            conflictingTransactions.mapTo(this) {
                BackupRecoveryError.ConflictingTransactionState(TransactionId(it))
            }
            duplicateAssociations.mapTo(this) { BackupRecoveryError.DuplicateAssociationKey(it) }
        }

        val unambiguousLiveLinks = payload.tagAssociations.filter {
            !it.isDeleted && it.tagId !in conflictingTags && it.associatedId !in conflictingTransactions &&
                it.associationKey() !in duplicateAssociations
        }
        val (tombstoned, remaining) = unambiguousLiveLinks.partition {
            it.hasDeletedEndpoint(deletedTagIds, deletedTransactionIds)
        }
        return BackupRecoveryReport(
            repairCandidates = remaining.mapNotNull { it.repairCandidate(activeTagIds, activeTransactionIds) }
                .toPersistentList(),
            tombstoned = tombstoned.map { it.associationKey() }.toPersistentList(),
            errors = errors.toPersistentList(),
        )
    }

    private fun <T : Any> conflictingIds(records: List<T>, id: (T) -> UUID): Set<UUID> {
        val firstById = mutableMapOf<UUID, T>()
        return buildSet {
            for (record in records) {
                val key = id(record)
                val first = firstById.putIfAbsent(key, record)
                if (first != null && first != record) {
                    add(key)
                }
            }
        }
    }

    private fun TagAssociationEntity.associationKey(): TagAssociationKey =
        TagAssociationKey(TagId(tagId), TransactionId(associatedId))

    private fun TagAssociationEntity.repairCandidate(
        activeTagIds: Set<UUID>,
        activeTransactionIds: Set<UUID>,
    ): TagAssociationRepairCandidate? {
        val missingTag = tagId.takeUnless { it in activeTagIds }?.let(::TagId)
        val missingTransaction = associatedId.takeUnless { it in activeTransactionIds }?.let(::TransactionId)
        val missingSide = when {
            missingTag != null && missingTransaction != null -> MissingTagAssociationSide.BOTH
            missingTag != null -> MissingTagAssociationSide.TAG
            missingTransaction != null -> MissingTagAssociationSide.TRANSACTION
            else -> return null
        }
        return TagAssociationRepairCandidate(associationKey(), missingSide, missingTag, missingTransaction)
    }
}
