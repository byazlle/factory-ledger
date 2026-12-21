package com.factory.ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MergeEngineTest {

    private fun baseState(txns: List<Txn> = emptyList()): AppState = AppState(
        accounts = Defs.defaultAccounts(),
        modules = Defs.MODULES,
        categories = Defs.CATEGORIES,
        txns = txns
    )

    private fun txn(
        id: String = "",
        date: String = "2026-12-20",
        amount: Double = 100.0,
        direction: String = "OUT",
        remark: String = "",
        party: String = "",
        settle: String = "CASH"
    ): Txn = Txn(
        id = id, txnDate = date, direction = direction, amount = amount,
        moduleId = if (direction == "IN") "m-receive" else "m-payment",
        accountId = "acc-1", counterparty = party, remark = remark, settleType = settle,
        voucherNo = "PZ-20261220-001"
    )

    @Test
    fun identicalFingerprintIsAutoMerged() {
        val local = baseState(listOf(txn(id = "L1", party = "张三", remark = "货款")))
        val remote = baseState(listOf(txn(id = "R1", party = "张三", remark = "货款")))
        val plan = MergeEngine.plan(local, remote)
        assertEquals(1, plan.autoMerged.size)
        assertTrue(plan.candidates.isEmpty())
        val result = MergeEngine.apply(plan, emptyMap(), "/tmp/att")
        assertEquals(1, result.state.txns.size)
    }

    @Test
    fun similarTxnNeedsReviewAndDefaultsToBoth() {
        val local = baseState(listOf(txn(id = "L1", party = "张三", remark = "货款")))
        val remote = baseState(listOf(txn(id = "R1", date = "2026-12-21", party = "张三", remark = "货款-次日")))
        val plan = MergeEngine.plan(local, remote)
        assertTrue(plan.autoMerged.isEmpty())
        assertEquals(1, plan.candidates.size)
        assertEquals("SIMILAR", plan.candidates[0].reason)
        val both = MergeEngine.apply(plan, emptyMap(), "/tmp/att")
        assertEquals(2, both.state.txns.size)
        val localWins = MergeEngine.apply(plan, mapOf(plan.candidates[0].id to MergeChoice.LOCAL), "/tmp/att")
        assertEquals(1, localWins.state.txns.size)
        val remoteWins = MergeEngine.apply(plan, mapOf(plan.candidates[0].id to MergeChoice.REMOTE), "/tmp/att")
        assertEquals(1, remoteWins.state.txns.size)
        assertEquals("R1", remoteWins.state.txns[0].id)
    }

    @Test
    fun sameIdDifferentContentIsConflict() {
        val local = baseState(listOf(txn(id = "X1", amount = 100.0)))
        val remote = baseState(listOf(txn(id = "X1", amount = 200.0)))
        val plan = MergeEngine.plan(local, remote)
        assertEquals(1, plan.candidates.size)
        assertEquals("SAME_ID_DIFF", plan.candidates[0].reason)
        val keepLocal = MergeEngine.apply(plan, emptyMap(), "/tmp/att")
        assertEquals(100.0, keepLocal.state.txns[0].amount)
        val useRemote = MergeEngine.apply(plan, mapOf(plan.candidates[0].id to MergeChoice.REMOTE), "/tmp/att")
        assertEquals(200.0, useRemote.state.txns[0].amount)
    }

    @Test
    fun creditNeverMergesWithCash() {
        val local = baseState(listOf(txn(id = "L1", party = "张三", settle = "CASH")))
        val remote = baseState(listOf(txn(id = "R1", party = "张三", settle = "CREDIT")))
        val plan = MergeEngine.plan(local, remote)
        assertTrue(plan.autoMerged.isEmpty())
        assertTrue(plan.candidates.isEmpty())
        val result = MergeEngine.apply(plan, emptyMap(), "/tmp/att")
        assertEquals(2, result.state.txns.size)
    }

    @Test
    fun mergeIsIdempotent() {
        val local = baseState(listOf(txn(id = "L1", party = "张三"), txn(id = "L2", amount = 50.0)))
        val remote = baseState(listOf(txn(id = "R1", party = "张三"), txn(id = "R2", amount = 80.0, date = "2026-12-19", remark = "新记录")))
        val plan = MergeEngine.plan(local, remote)
        val merged = MergeEngine.apply(plan, emptyMap(), "/tmp/att").state
        val again = MergeEngine.plan(merged, remote)
        assertTrue(again.autoMerged.isEmpty())
        assertTrue(again.candidates.isEmpty())
        assertTrue(again.remoteOnly.isEmpty())
        val mergedAgain = MergeEngine.apply(again, emptyMap(), "/tmp/att").state
        assertEquals(merged.txns.size, mergedAgain.txns.size)
    }
}
