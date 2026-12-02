package com.ivy.legacy.domain.deprecated.logic

import androidx.compose.ui.graphics.Color
import com.ivy.base.model.AccountSaveResult
import com.ivy.data.account.AccountBalanceWriteCommand
import com.ivy.data.model.AccountHistoryException
import com.ivy.data.model.AccountId
import com.ivy.legacy.datamodel.Account
import com.ivy.ui.account.AccountSaveController
import com.ivy.wallet.domain.deprecated.logic.model.CreateAccountData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import com.ivy.data.model.Account as DomainAccount

class AccountCreatorTest {
    private val writer = mockk<AccountBalanceWriteCommand>()
    private val creator = AccountCreator(
        accountLogic = mockk(),
        accountDao = mockk(),
        accountWrite = writer,
        currencyRepository = mockk(),
    )
    private val data = CreateAccountData("Synthetic account", "USD", Color.Blue, null, 10.0)

    @Test
    fun refreshAndSuccessWaitForTheConfirmedWrite() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var refreshed = 0
        coEvery { writer.save(any(), any()) } coAnswers {
            started.complete(Unit)
            release.await()
        }
        val operation = async { creator.createAccount(data) { refreshed++ } }
        started.await()
        assertFalse(operation.isCompleted)
        assertEquals(0, refreshed)
        release.complete(Unit)
        assertEquals(AccountSaveResult.Saved, operation.await())
        assertEquals(1, refreshed)
        coVerify(exactly = 1) { writer.save(any(), any()) }
    }

    @Test
    fun writeFailurePropagatesWithoutAttemptingRefresh() = runBlocking {
        val failure = IllegalStateException("disk full")
        var refreshed = false
        coEvery { writer.save(any(), any()) } throws failure
        try {
            creator.createAccount(data) { refreshed = true }
            fail("Expected the write failure")
        } catch (actual: IllegalStateException) {
            assertEquals(failure.message, actual.message)
        }
        assertFalse(refreshed)
        coVerify(exactly = 1) { writer.save(any(), any()) }
    }

    @Test
    fun refreshFailureReportsConfirmedPersistenceWithoutRetryingTheWrite() = runBlocking {
        coEvery { writer.save(any(), any()) } returns Unit
        val result = creator.createAccount(data) { error("refresh failed after commit") }
        assertEquals(AccountSaveResult.RefreshFailed, result)
        coVerify(exactly = 1) { writer.save(any(), any()) }
    }

    @Test
    fun refreshCancellationRemainsCancellation() = runBlocking {
        coEvery { writer.save(any(), any()) } returns Unit
        val cancelled = CancellationException("screen disposed")
        try {
            creator.createAccount(data) { throw cancelled }
            fail("Expected cancellation")
        } catch (actual: CancellationException) {
            assertSame(cancelled, actual)
        }
        coVerify(exactly = 1) { writer.save(any(), any()) }
    }

    @Test
    fun editingAlsoDistinguishesCommittedWriteFromRefreshFailure() = runBlocking {
        coEvery { writer.save(any(), any()) } returns Unit
        val account = com.ivy.legacy.datamodel.Account(
            name = "Existing synthetic account",
            color = 0,
            currency = "USD",
            archived = false,
        )
        val result = creator.editAccount(account, 20.0) { error("refresh failed after edit") }
        assertEquals(AccountSaveResult.RefreshFailed, result)
        coVerify(exactly = 1) { writer.save(any(), any()) }
    }

    @Test
    fun archivesExistingAccountThroughConfirmedWrite() = runBlocking {
        assertArchiveStateSaved(archived = true)
    }

    @Test
    fun unarchivesExistingAccountThroughConfirmedWrite() = runBlocking {
        assertArchiveStateSaved(archived = false)
    }

    @Test
    fun rejectedArchiveKeepsDraftOpenAndRetriesWithArchiveChecked() = runBlocking {
        val draft = existingAccount(archived = false).copy(archived = true)
        coEvery { writer.save(any(), any()) } coAnswers {
            assertTrue(firstArg<suspend () -> DomainAccount>().invoke().archived)
            throw AccountHistoryException(
                "Move or remove this account's active planned payment rules before archiving it."
            )
        }
        var refreshed = false
        var closedWith: AccountSaveResult? = null
        val controller = coroutineScope {
            val saveController = AccountSaveController(
                scope = this,
                isCurrent = { true },
                onSaved = { closedWith = it },
            )
            val saveDraft: suspend () -> AccountSaveResult = {
                creator.editAccount(draft, 0.0) { refreshed = true }
            }
            saveController.submit(saveDraft)
            coroutineContext.job.children.single().join()

            assertTrue(saveController.failed)
            assertFalse(saveController.isSaving)
            assertEquals(null, closedWith)
            assertFalse(refreshed)
            coVerify(exactly = 1) { writer.save(any(), any()) }

            coEvery { writer.save(any(), any()) } coAnswers {
                assertTrue(firstArg<suspend () -> DomainAccount>().invoke().archived)
            }
            saveController.submit(saveDraft)
            saveController
        }

        assertFalse(controller.failed)
        assertFalse(controller.isSaving)
        assertEquals(AccountSaveResult.Saved, closedWith)
        assertTrue(refreshed)
        coVerify(exactly = 2) { writer.save(any(), any()) }
    }

    private suspend fun assertArchiveStateSaved(archived: Boolean) {
        val existing = existingAccount(archived = !archived)
        coEvery { writer.save(any(), any()) } coAnswers {
            val saved = firstArg<suspend () -> DomainAccount>().invoke()
            assertEquals(AccountId(existing.id), saved.id)
            assertEquals(archived, saved.archived)
            assertEquals(existing.includeInBalance, saved.includeInBalance)
        }
        var refreshed = false

        val result = creator.editAccount(existing.copy(archived = archived), 0.0) { refreshed = true }

        assertEquals(AccountSaveResult.Saved, result)
        assertTrue(refreshed)
        coVerify(exactly = 1) { writer.save(any(), any()) }
    }

    private fun existingAccount(archived: Boolean): Account = Account(
        name = "Existing synthetic account",
        color = 0,
        currency = "USD",
        archived = archived,
    )
}
