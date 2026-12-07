package com.expensetracker.spikes.s01

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

data class Reply(val status: Int, val body: String) {
    val ok get() = status in 200..299
    val reason get() = if (ok) null else DriveJson.errorReason(body) ?: "no reason given"
}

/** The few Drive and Sheets calls the spike needs, over plain HTTPS so nothing is hidden by a client library. */
class DriveApi(private val token: String) {
    private val drive = "https://www.googleapis.com/drive/v3/files"
    private val sheets = "https://sheets.googleapis.com/v4/spreadsheets"

    fun createMarkedSheet(title: String): Reply {
        val body = JSONObject()
            .put("properties", JSONObject().put("title", title))
            .put(
                "sheets",
                JSONArray()
                    .put(JSONObject().put("properties", JSONObject().put("title", DriveRules.META_TAB)))
                    .put(JSONObject().put("properties", JSONObject().put("title", "events"))),
            )
        return call("POST", sheets, body)
    }

    fun list(query: String): Reply =
        call("GET", "$drive?pageSize=50&fields=${enc("files(id,name,mimeType,ownedByMe)")}&q=${enc(query)}")

    fun details(id: String): Reply = call("GET", "$drive/$id?fields=${enc("id,name,mimeType,ownedByMe")}")

    fun sheetTitles(id: String): Reply = call("GET", "$sheets/$id?fields=${enc("sheets.properties.title")}")

    fun readRows(id: String): Reply = call("GET", "$sheets/$id/values/events")

    fun appendRow(id: String, text: String): Reply = appendCells(id, listOf(text))

    fun appendCells(id: String, cells: List<String>): Reply = call(
        "POST",
        "$sheets/$id/values/events:append?valueInputOption=RAW",
        JSONObject().put("values", JSONArray().put(JSONArray(cells))),
    )

    /** The signed-in account's id as it appears in a share list. */
    fun me(): Reply = call("GET", "https://www.googleapis.com/drive/v3/about?fields=${enc("user(permissionId)")}")

    /** Google sends its usual sharing email (MEM 01); the app sends nothing itself. */
    fun share(id: String, email: String): Reply = call(
        "POST",
        "$drive/$id/permissions?sendNotificationEmail=true",
        JSONObject().put("type", "user").put("role", "writer").put("emailAddress", email),
    )

    fun blockResharing(id: String): Reply = call("PATCH", "$drive/$id", JSONObject().put("writersCanShare", false))

    fun permissions(id: String): Reply = call("GET", "$drive/$id/permissions?fields=${enc("permissions(id,role,type)")}")

    fun removePermission(id: String, permissionId: String): Reply = call("DELETE", "$drive/$id/permissions/$permissionId")

    fun revokeGrant(): Reply = call("POST", "https://oauth2.googleapis.com/revoke?token=${enc(token)}", authorized = false)

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun call(method: String, url: String, body: JSONObject? = null, authorized: Boolean = true): Reply {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            // HttpURLConnection has no PATCH; Google APIs accept the override header on a POST.
            connection.requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            if (authorized) connection.setRequestProperty("Authorization", "Bearer $token")
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            } else if (method == "POST") {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            Reply(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } catch (e: IOException) {
            Reply(0, """{"error":{"status":"${e.javaClass.simpleName}"}}""")
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000
    }
}
