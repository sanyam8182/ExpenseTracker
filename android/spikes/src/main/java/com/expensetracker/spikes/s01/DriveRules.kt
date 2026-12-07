package com.expensetracker.spikes.s01

import org.json.JSONException
import org.json.JSONObject

data class DriveFile(val id: String, val name: String, val mimeType: String, val ownedByMe: Boolean)

/** No email address on purpose: the spike never needs to keep or print one. */
data class DrivePermission(val id: String, val role: String, val type: String)

/** The scope sets compared by SPIKE-01, narrowest first, so a wider grant never contaminates a narrower test. */
enum class ScopeSet(val label: String, val scopes: List<String>) {
    File("drive.file", listOf(Scopes.DRIVE_FILE)),
    FileAndMetadata("drive.file + metadata", listOf(Scopes.DRIVE_FILE, Scopes.METADATA)),
    SheetsAndMetadata("spreadsheets + metadata", listOf(Scopes.SHEETS, Scopes.METADATA)),
    All("spreadsheets + drive.file + metadata", listOf(Scopes.SHEETS, Scopes.DRIVE_FILE, Scopes.METADATA)),
}

object Scopes {
    const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    const val METADATA = "https://www.googleapis.com/auth/drive.metadata.readonly"
    const val SHEETS = "https://www.googleapis.com/auth/spreadsheets"
}

object DriveRules {
    const val PREFIX = "ExpenseTracker Shared –"
    const val META_TAB = "_meta"
    const val SHEET_MIME = "application/vnd.google-apps.spreadsheet"

    private const val NAME_QUERY = "mimeType='$SHEET_MIME' and name contains 'ExpenseTracker' and trashed=false"

    /** Drive search only narrows the list; the exact rule is applied again on the phone. */
    const val SHARED_WITH_ME_QUERY = "$NAME_QUERY and sharedWithMe=true"
    const val OWNED_QUERY = "$NAME_QUERY and 'me' in owners"

    private fun isMarked(file: DriveFile) = file.mimeType == SHEET_MIME && file.name.startsWith(PREFIX)

    /** What an invitee's app may join: marked Sheets that someone else owns. */
    fun discover(files: List<DriveFile>): List<DriveFile> = files.filter { isMarked(it) && !it.ownedByMe }

    /** What an owner's app finds again after a reinstall (AC 74). */
    fun rediscoverOwn(files: List<DriveFile>): List<DriveFile> = files.filter { isMarked(it) && it.ownedByMe }

    fun hasMetaTab(sheetTitles: List<String>): Boolean = META_TAB in sheetTitles
}

object DriveJson {
    fun files(json: String): List<DriveFile> {
        val array = JSONObject(json).optJSONArray("files") ?: return emptyList()
        return List(array.length()) { i -> toFile(array.getJSONObject(i)) }
    }

    fun file(json: String): DriveFile = toFile(JSONObject(json))

    private fun toFile(f: JSONObject) =
        DriveFile(f.getString("id"), f.getString("name"), f.optString("mimeType"), f.optBoolean("ownedByMe"))

    fun permissions(json: String): List<DrivePermission> {
        val array = JSONObject(json).optJSONArray("permissions") ?: return emptyList()
        return List(array.length()) { i ->
            val p = array.getJSONObject(i)
            DrivePermission(p.getString("id"), p.optString("role"), p.optString("type"))
        }
    }

    fun values(json: String): List<List<String>> {
        val rows = JSONObject(json).optJSONArray("values") ?: return emptyList()
        return List(rows.length()) { i -> rows.getJSONArray(i).let { row -> List(row.length()) { row.getString(it) } } }
    }

    fun myId(json: String): String = JSONObject(json).getJSONObject("user").getString("permissionId")

    /** Google's short machine reason, which is safe to log; the long message can contain addresses or ids. */
    fun errorReason(body: String): String? = try {
        val error = JSONObject(body).getJSONObject("error")
        error.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")?.takeIf { it.isNotEmpty() }
            ?: error.optString("status").takeIf { it.isNotEmpty() }
    } catch (_: JSONException) {
        null
    }
}
