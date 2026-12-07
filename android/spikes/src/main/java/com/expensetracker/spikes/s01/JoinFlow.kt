package com.expensetracker.spikes.s01

import java.time.Instant
import org.json.JSONObject

private class StepFailed(message: String) : Exception(message)

/** The SPIKE-02 steps against the real APIs. Every returned line is safe to log: states and status codes only. */
class JoinFlow(private val api: DriveApi) {
    private fun Reply.orFail(step: String): String =
        if (ok) body else throw StepFailed("$step failed HTTP $status reason=$reason")

    private fun safely(block: () -> String): String = try {
        block()
    } catch (e: StepFailed) {
        e.message.orEmpty()
    }

    private fun me() = DriveJson.myId(api.me().orFail("about"))

    private fun access(id: String) = DriveJson.permissions(api.permissions(id).orFail("permissions"))

    private fun rows(id: String) = JoinRules.parseRows(DriveJson.values(api.readRows(id).orFail("read")))

    private fun state(id: String) = JoinRules.membership(access(id), rows(id))

    /** One row per sheet, account and type, so a retry writes the same operation id. */
    private fun write(id: String, type: RowType, account: String) {
        val row = MemberRow(type, account, Instant.now().toString(), "${type.wire}:$account")
        api.appendCells(id, row.cells()).orFail("write ${type.wire}")
    }

    /** What the invitee's app does on opening. Returns the sheet it settled on, if there was exactly one. */
    fun autoJoin(): Pair<String?, String> {
        var chosen: String? = null
        val line = safely {
            val shared = DriveRules.discover(DriveJson.files(api.list(DriveRules.SHARED_WITH_ME_QUERY).orFail("list")))
            val marked = shared.filter { file ->
                val sheetsJson = JSONObject(api.sheetTitles(file.id).orFail("tabs")).getJSONArray("sheets")
                DriveRules.hasMetaTab(List(sheetsJson.length()) { sheetsJson.getJSONObject(it).getJSONObject("properties").getString("title") })
            }
            when (val choice = JoinRules.choose(marked.map { it.id })) {
                Choice.None -> "no shared budget found"
                Choice.Several -> "found ${marked.size}: joined none"
                is Choice.One -> {
                    val id = choice.sheetId
                    chosen = id
                    val account = me()
                    if (JoinRules.shouldJoin(access(id), rows(id), account, alreadyShared = false)) {
                        write(id, RowType.Joined, account)
                        "joined now, state=${state(id)}"
                    } else {
                        "did not write, state=${state(id)}"
                    }
                }
            }
        }
        return chosen to line
    }

    fun show(id: String): String = safely { "state=${state(id)}" }

    fun leave(id: String): String = safely {
        write(id, RowType.Left, me())
        "wrote left, state=${state(id)}"
    }

    /** Owner removal in the MEM 03 order. `ended` is written only once the share list confirms access is gone. */
    fun removeMember(id: String): String = safely {
        val account = me()
        write(id, RowType.Removing, account)
        removeAndEnd(id, account)
    }

    /** What the owner's app does on opening: finish whatever the rows and share list say is unfinished. */
    fun ownerSync(id: String): String = safely {
        val before = state(id)
        when (JoinRules.ownerStep(before)) {
            OwnerStep.Nothing -> "nothing to do, state=$before"
            OwnerStep.RemoveAccess -> "was $before; " + removeAndEnd(id, me())
            OwnerStep.WriteEnded -> {
                write(id, RowType.Ended, me())
                "was $before; wrote ended, state=${state(id)}"
            }
        }
    }

    private fun removeAndEnd(id: String, account: String): String {
        access(id).filter { it.role != "owner" }.forEach { api.removePermission(id, it.id).orFail("remove") }
        if (access(id).any { it.role != "owner" }) return "removal pending: access is still there"
        write(id, RowType.Ended, account)
        return "access removed, state=${state(id)}"
    }
}
