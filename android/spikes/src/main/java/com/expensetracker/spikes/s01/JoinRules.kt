package com.expensetracker.spikes.s01

enum class RowType(val wire: String) { Joined("joined"), Left("left"), Removing("removing"), Ended("ended") }

/**
 * One membership row in the shared Sheet. [accountId] is Drive's permission id for the account, so no email
 * address is stored. [operationId] stays the same when a write is retried.
 */
data class MemberRow(val type: RowType, val accountId: String, val at: String, val operationId: String) {
    fun cells(): List<String> = listOf(type.wire, accountId, at, operationId)
}

enum class Problem { UnexpectedAccess, SecondJoin, WrongAccount, AccessAfterEnded }

sealed interface Membership {
    data object NotJoined : Membership
    data object Withdrawn : Membership
    data object Active : Membership
    data object Left : Membership
    data object RemovalPending : Membership
    data object EndedNotRecorded : Membership
    data object Ended : Membership
    data class Recovery(val problem: Problem) : Membership
}

sealed interface Choice {
    data object None : Choice
    data class One(val sheetId: String) : Choice
    data object Several : Choice
}

enum class OwnerStep { Nothing, RemoveAccess, WriteEnded }

/** The share list plus the rows are the membership record (MEM 01, MEM 03). Both apps judge it the same way. */
object JoinRules {
    fun membership(access: List<DrivePermission>, rows: List<MemberRow>): Membership {
        val others = access.filter { it.role != "owner" }
        if (others.size > 1 || others.any { it.type != "user" }) return Membership.Recovery(Problem.UnexpectedAccess)
        val invited = others.firstOrNull()

        val unique = rows.distinctBy { it.operationId }
        val joins = unique.filter { it.type == RowType.Joined }
        if (joins.size > 1) return Membership.Recovery(Problem.SecondJoin)
        val join = joins.firstOrNull()
            ?: return if (invited == null) Membership.Withdrawn else Membership.NotJoined

        val wrongJoiner = invited != null && join.accountId != invited.id
        val wrongLeaver = unique.any { it.type == RowType.Left && it.accountId != join.accountId }
        if (wrongJoiner || wrongLeaver) return Membership.Recovery(Problem.WrongAccount)

        val types = unique.map { it.type }.toSet()
        return when {
            RowType.Ended in types && invited != null -> Membership.Recovery(Problem.AccessAfterEnded)
            RowType.Ended in types -> Membership.Ended
            invited == null -> Membership.EndedNotRecorded
            RowType.Removing in types -> Membership.RemovalPending
            RowType.Left in types -> Membership.Left
            else -> Membership.Active
        }
    }

    /** Joining is automatic, so it must be impossible to join twice, or to join again after leaving. */
    fun shouldJoin(access: List<DrivePermission>, rows: List<MemberRow>, me: String, alreadyShared: Boolean): Boolean =
        !alreadyShared &&
            membership(access, rows) == Membership.NotJoined &&
            access.any { it.id == me && it.role != "owner" }

    /** The requirements do not say which to take when two arrive together, so the app takes neither. */
    fun choose(sheetIds: List<String>): Choice = when (sheetIds.size) {
        0 -> Choice.None
        1 -> Choice.One(sheetIds.single())
        else -> Choice.Several
    }

    fun ownerStep(membership: Membership): OwnerStep = when (membership) {
        Membership.Left, Membership.RemovalPending -> OwnerStep.RemoveAccess
        Membership.EndedNotRecorded -> OwnerStep.WriteEnded
        else -> OwnerStep.Nothing
    }

    /** Rows that are not complete membership rows are somebody else's data and are skipped. */
    fun parseRows(values: List<List<String>>): List<MemberRow> = values.mapNotNull { cells ->
        val type = RowType.entries.firstOrNull { it.wire == cells.getOrNull(0) }
        if (type == null || cells.size < 4) null else MemberRow(type, cells[1], cells[2], cells[3])
    }
}
