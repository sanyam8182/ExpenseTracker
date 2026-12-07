package com.expensetracker.spikes.s01

import org.junit.Assert.assertEquals
import org.junit.Test

class JoinRulesTest {
    private val owner = DrivePermission("owner-id", "owner", "user")
    private val partner = DrivePermission("partner-id", "writer", "user")
    private val stranger = DrivePermission("stranger-id", "writer", "user")

    private fun row(type: RowType, account: String = "partner-id", op: String = type.name) =
        MemberRow(type, account, "2026-12-07T10:00:00Z", op)

    private val joined = row(RowType.Joined)

    private fun state(access: List<DrivePermission>, vararg rows: MemberRow) = JoinRules.membership(access, rows.toList())

    // Before joining

    @Test
    fun `shared but nobody has joined`() {
        assertEquals(Membership.NotJoined, state(listOf(owner, partner)))
    }

    @Test
    fun `a share withdrawn before joining changes nothing`() {
        assertEquals(Membership.Withdrawn, state(listOf(owner)))
    }

    // Joining

    @Test
    fun `the invited account joining makes it active`() {
        assertEquals(Membership.Active, state(listOf(owner, partner), joined))
    }

    @Test
    fun `a retried join row with the same operation id counts once`() {
        assertEquals(Membership.Active, state(listOf(owner, partner), joined, joined))
    }

    @Test
    fun `a second join stops shared writes`() {
        val again = row(RowType.Joined, op = "another")
        assertEquals(Membership.Recovery(Problem.SecondJoin), state(listOf(owner, partner), joined, again))
    }

    @Test
    fun `a join row naming another account is rejected`() {
        val wrong = row(RowType.Joined, account = "stranger-id")
        assertEquals(Membership.Recovery(Problem.WrongAccount), state(listOf(owner, partner), wrong))
    }

    @Test
    fun `a third account with access stops shared writes`() {
        assertEquals(Membership.Recovery(Problem.UnexpectedAccess), state(listOf(owner, partner, stranger), joined))
    }

    @Test
    fun `link sharing stops shared writes`() {
        val anyone = DrivePermission("anyoneWithLink", "reader", "anyone")
        assertEquals(Membership.Recovery(Problem.UnexpectedAccess), state(listOf(owner, anyone)))
    }

    // Leaving and removal

    @Test
    fun `leaving is not complete until the owner removes access`() {
        assertEquals(Membership.Left, state(listOf(owner, partner), joined, row(RowType.Left)))
    }

    @Test
    fun `only the person who joined can write the left row`() {
        val forged = row(RowType.Left, account = "owner-id")
        assertEquals(Membership.Recovery(Problem.WrongAccount), state(listOf(owner, partner), joined, forged))
    }

    @Test
    fun `removal is pending while access remains`() {
        val removing = row(RowType.Removing, account = "owner-id")
        assertEquals(Membership.RemovalPending, state(listOf(owner, partner), joined, removing))
    }

    @Test
    fun `access removed but ended not written is a partial failure`() {
        val removing = row(RowType.Removing, account = "owner-id")
        assertEquals(Membership.EndedNotRecorded, state(listOf(owner), joined, removing))
        assertEquals(Membership.EndedNotRecorded, state(listOf(owner), joined))
        assertEquals(Membership.EndedNotRecorded, state(listOf(owner), joined, row(RowType.Left)))
    }

    @Test
    fun `ended with access removed is ended`() {
        assertEquals(Membership.Ended, state(listOf(owner), joined, row(RowType.Ended, account = "owner-id")))
    }

    @Test
    fun `an ended sheet shared again is not reused`() {
        val ended = row(RowType.Ended, account = "owner-id")
        assertEquals(Membership.Recovery(Problem.AccessAfterEnded), state(listOf(owner, partner), joined, ended))
    }

    // What each app does next

    @Test
    fun `only the invited account joins, and only when it has no other shared budget`() {
        assertEquals(true, JoinRules.shouldJoin(listOf(owner, partner), emptyList(), me = "partner-id", alreadyShared = false))
        assertEquals(false, JoinRules.shouldJoin(listOf(owner, partner), emptyList(), me = "partner-id", alreadyShared = true))
        assertEquals(false, JoinRules.shouldJoin(listOf(owner, partner), emptyList(), me = "stranger-id", alreadyShared = false))
    }

    @Test
    fun `discovery never joins again after leaving`() {
        val rows = listOf(joined, row(RowType.Left))
        assertEquals(false, JoinRules.shouldJoin(listOf(owner, partner), rows, me = "partner-id", alreadyShared = false))
    }

    @Test
    fun `two shared budgets at once are not joined by guessing`() {
        assertEquals(Choice.None, JoinRules.choose(emptyList()))
        assertEquals(Choice.One("a"), JoinRules.choose(listOf("a")))
        assertEquals(Choice.Several, JoinRules.choose(listOf("a", "b")))
    }

    @Test
    fun `the owner's app knows its next step`() {
        assertEquals(OwnerStep.RemoveAccess, JoinRules.ownerStep(Membership.Left))
        assertEquals(OwnerStep.RemoveAccess, JoinRules.ownerStep(Membership.RemovalPending))
        assertEquals(OwnerStep.WriteEnded, JoinRules.ownerStep(Membership.EndedNotRecorded))
        assertEquals(OwnerStep.Nothing, JoinRules.ownerStep(Membership.Active))
        assertEquals(OwnerStep.Nothing, JoinRules.ownerStep(Membership.Recovery(Problem.SecondJoin)))
    }

    // Sheet rows

    @Test
    fun `membership rows survive a round trip and other rows are ignored`() {
        val values = listOf(listOf("synthetic row 1"), joined.cells(), listOf("joined", "x"), listOf("report", "a", "b", "c"))
        assertEquals(listOf(joined), JoinRules.parseRows(values))
    }
}
