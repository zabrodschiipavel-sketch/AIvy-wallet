package com.ivy.data.backup

import com.ivy.data.db.entity.TagAssociationEntity
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import java.util.UUID

internal data class BackupRecoveryReport(
    val repairCandidates: ImmutableList<TagAssociationRepairCandidate>,
    val tombstoned: ImmutableList<TagAssociationId>,
    val errors: ImmutableList<BackupRecoveryError>,
) {
    val isRecoverable: Boolean get() = errors.isEmpty()
    val isClean: Boolean get() = repairCandidates.isEmpty() && errors.isEmpty()
}

internal data class TagAssociationId(val tagId: UUID, val transactionId: UUID)

internal enum class MissingTagAssociationSide {
    TAG,
    TRANSACTION,
    BOTH,
}

internal data class TagAssociationRepairCandidate(
    val associationId: TagAssociationId,
    val missingSide: MissingTagAssociationSide,
    val missingTagId: UUID?,
    val missingTransactionId: UUID?,
)

internal sealed interface BackupRecoveryError {
    data class ConflictingTagState(val tagId: UUID) : BackupRecoveryError
    data class ConflictingTransactionState(val transactionId: UUID) : BackupRecoveryError
    data class DuplicateAssociationId(val associationId: TagAssociationId) : BackupRecoveryError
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
        val duplicateAssociations = payload.tagAssociations.groupingBy { it.associationId() }
            .eachCount().filterValues { it > 1 }.keys
        val errors = buildList<BackupRecoveryError> {
            conflictingTags.mapTo(this) { BackupRecoveryError.ConflictingTagState(it) }
            conflictingTransactions.mapTo(this) { BackupRecoveryError.ConflictingTransactionState(it) }
            duplicateAssociations.mapTo(this) { BackupRecoveryError.DuplicateAssociationId(it) }
        }

        val unambiguousLiveLinks = payload.tagAssociations.filter {
            !it.isDeleted && it.tagId !in conflictingTags && it.associatedId !in conflictingTransactions &&
                it.associationId() !in duplicateAssociations
        }
        val (tombstoned, remaining) = unambiguousLiveLinks.partition {
            it.hasDeletedEndpoint(deletedTagIds, deletedTransactionIds)
        }
        return BackupRecoveryReport(
            repairCandidates = remaining.mapNotNull { it.repairCandidate(activeTagIds, activeTransactionIds) }
                .toPersistentList(),
            tombstoned = tombstoned.map { it.associationId() }.toPersistentList(),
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

    private fun TagAssociationEntity.associationId(): TagAssociationId = TagAssociationId(tagId, associatedId)

    private fun TagAssociationEntity.repairCandidate(
        activeTagIds: Set<UUID>,
        activeTransactionIds: Set<UUID>,
    ): TagAssociationRepairCandidate? {
        val missingTagId = tagId.takeUnless { it in activeTagIds }
        val missingTransactionId = associatedId.takeUnless { it in activeTransactionIds }
        val missingSide = when {
            missingTagId != null && missingTransactionId != null -> MissingTagAssociationSide.BOTH
            missingTagId != null -> MissingTagAssociationSide.TAG
            missingTransactionId != null -> MissingTagAssociationSide.TRANSACTION
            else -> return null
        }
        return TagAssociationRepairCandidate(associationId(), missingSide, missingTagId, missingTransactionId)
    }
}
