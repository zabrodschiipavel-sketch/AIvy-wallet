package com.ivy.data.backup

import com.ivy.base.model.TransactionType
import com.ivy.data.db.entity.AccountEntity
import com.ivy.data.db.entity.TagAssociationEntity
import com.ivy.data.db.entity.TagEntity
import com.ivy.data.db.entity.TransactionEntity
import com.ivy.data.model.TagId
import com.ivy.data.model.TransactionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class BackupRecoveryPlannerTest {
    private val account = AccountEntity(name = "Cash", currency = "USD", color = 0)
    private val transaction = TransactionEntity(
        accountId = account.id,
        type = TransactionType.INCOME,
        amount = 12.0,
        dateTime = Instant.EPOCH,
    )
    private val tag = TagEntity(
        id = UUID.randomUUID(),
        name = "Keep",
        description = null,
        color = 0,
        icon = null,
        orderNum = 0.0,
        dateTime = Instant.EPOCH,
        isDeleted = false,
        lastSyncedTime = Instant.EPOCH,
    )
    private val link = TagAssociationEntity(tag.id, transaction.id, Instant.EPOCH, false)
    private val tagId = TagId(tag.id)
    private val transactionId = TransactionId(transaction.id)
    private val associationKey = TagAssociationKey(tagId, transactionId)
    private val payload = IvyWalletCompleteData(
        formatVersion = 2,
        accounts = listOf(account),
        transactions = listOf(transaction),
        tags = listOf(tag),
        tagAssociations = listOf(link),
    )

    @Test
    fun emptyPayloadIsClean() {
        val report = BackupRecoveryPlanner.plan(IvyWalletCompleteData())

        assertTrue(report.isClean)
        assertTrue(report.isRecoverable)
        assertTrue(report.tombstoned.isEmpty())
    }

    @Test
    fun validLinkIsKept() {
        val report = BackupRecoveryPlanner.plan(payload)

        assertTrue(report.isClean)
        assertTrue(report.tombstoned.isEmpty())
        assertEquals(listOf(link), payload.tagAssociations)
    }

    @Test
    fun missingTagIsARepairCandidate() {
        val report = BackupRecoveryPlanner.plan(payload.copy(tags = emptyList()))

        assertEquals(
            listOf(TagAssociationRepairCandidate(associationKey, MissingTagAssociationSide.TAG, tagId, null)),
            report.repairCandidates,
        )
        assertTrue(report.isRecoverable)
        assertFalse(report.isClean)
    }

    @Test
    fun missingTransactionIsARepairCandidate() {
        val report = BackupRecoveryPlanner.plan(payload.copy(transactions = emptyList()))

        assertEquals(
            TagAssociationRepairCandidate(associationKey, MissingTagAssociationSide.TRANSACTION, null, transactionId),
            report.repairCandidates.single(),
        )
    }

    @Test
    fun bothMissingReferencesProduceOneCandidate() {
        val report = BackupRecoveryPlanner.plan(payload.copy(tags = emptyList(), transactions = emptyList()))

        assertEquals(
            TagAssociationRepairCandidate(associationKey, MissingTagAssociationSide.BOTH, tagId, transactionId),
            report.repairCandidates.single(),
        )
    }

    @Test
    fun tombstonedTagIsReviewOnly() {
        val report = BackupRecoveryPlanner.plan(payload.copy(tags = listOf(tag.copy(isDeleted = true))))

        assertEquals(listOf(associationKey), report.tombstoned)
        assertTrue(report.isClean)
    }

    @Test
    fun tombstonedTransactionIsReviewOnly() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(transactions = listOf(transaction.copy(isDeleted = true))),
        )

        assertEquals(listOf(associationKey), report.tombstoned)
        assertTrue(report.isClean)
    }

    @Test
    fun tombstoneTakesPrecedenceOverMissingOtherSide() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = emptyList(), transactions = listOf(transaction.copy(isDeleted = true))),
        )

        assertEquals(listOf(associationKey), report.tombstoned)
        assertTrue(report.isClean)
    }

    @Test
    fun conflictingTagAndTransactionStatesAreReported() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(
                tags = listOf(tag, tag.copy(isDeleted = true)),
                transactions = listOf(transaction, transaction.copy(isDeleted = true)),
            ),
        )

        assertEquals(
            listOf(
                BackupRecoveryError.ConflictingTagState(tagId),
                BackupRecoveryError.ConflictingTransactionState(transactionId),
            ),
            report.errors,
        )
        assertFalse(report.isRecoverable)
        assertFalse(report.isClean)
        assertTrue(report.repairCandidates.isEmpty())
        assertTrue(report.tombstoned.isEmpty())
    }

    @Test
    fun conflictingActiveTagDuplicatesAreReported() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = listOf(tag, tag.copy(name = "Different")), transactions = emptyList()),
        )

        assertEquals(listOf(BackupRecoveryError.ConflictingTagState(tagId)), report.errors)
        assertFalse(report.isRecoverable)
        assertTrue(report.repairCandidates.isEmpty())
    }

    @Test
    fun conflictingActiveTransactionDuplicatesAreReported() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = emptyList(), transactions = listOf(transaction, transaction.copy(amount = 13.0))),
        )

        assertEquals(listOf(BackupRecoveryError.ConflictingTransactionState(transactionId)), report.errors)
        assertFalse(report.isRecoverable)
        assertTrue(report.repairCandidates.isEmpty())
    }

    @Test
    fun identicalActiveDuplicatesAreAllowed() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = listOf(tag, tag.copy()), transactions = listOf(transaction, transaction.copy())),
        )

        assertTrue(report.isClean)
        assertTrue(report.isRecoverable)
    }

    @Test
    fun duplicatesThatDifferOnlyInSyncMetadataAreAllowed() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(
                tags = listOf(tag, tag.copy(lastSyncedTime = Instant.EPOCH.plusSeconds(1))),
                transactions = listOf(transaction, transaction.copy(isSynced = !transaction.isSynced)),
            ),
        )

        assertTrue(report.isClean)
        assertTrue(report.isRecoverable)
    }

    @Test
    fun duplicateAssociationKeyIsReportedEvenWhenOneLinkIsDeleted() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = emptyList(), tagAssociations = listOf(link, link.copy(isDeleted = true))),
        )

        assertEquals(listOf(BackupRecoveryError.DuplicateAssociationKey(associationKey)), report.errors)
        assertFalse(report.isRecoverable)
        assertTrue(report.repairCandidates.isEmpty())
    }

    @Test
    fun softDeletedDanglingLinkIsIgnored() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = emptyList(), tagAssociations = listOf(link.copy(isDeleted = true))),
        )

        assertTrue(report.isClean)
        assertTrue(report.tombstoned.isEmpty())
    }

    @Test
    fun omissionMetadataDoesNotHideDanglingLinks() {
        val report = BackupRecoveryPlanner.plan(
            payload.copy(tags = emptyList(), omittedDeletedTagAssociations = Int.MAX_VALUE),
        )

        assertEquals(associationKey, report.repairCandidates.single().associationKey)
        assertTrue(report.tombstoned.isEmpty())
        assertTrue(report.isRecoverable)
    }

    @Test
    fun planningLeavesInputUnchanged() {
        val missingTagLink = link.copy(tagId = UUID.randomUUID())
        val originalLinks = listOf(link, missingTagLink, link.copy(tagId = UUID.randomUUID(), isDeleted = true))
        val input = payload.copy(
            tags = mutableListOf(tag),
            transactions = mutableListOf(transaction),
            tagAssociations = originalLinks.toMutableList(),
        )

        val report = BackupRecoveryPlanner.plan(input)

        assertEquals(TagId(missingTagLink.tagId), report.repairCandidates.single().missingTag)
        assertEquals(payload.copy(tagAssociations = originalLinks), input)
    }
}
