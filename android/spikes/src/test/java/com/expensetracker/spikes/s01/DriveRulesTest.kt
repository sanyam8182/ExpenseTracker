package com.expensetracker.spikes.s01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRulesTest {
    private val sheet = "application/vnd.google-apps.spreadsheet"

    private fun file(name: String, ownedByMe: Boolean = false, mime: String = sheet) =
        DriveFile(id = name, name = name, mimeType = mime, ownedByMe = ownedByMe)

    @Test
    fun `only marked sheets owned by someone else are discovered`() {
        val found = DriveRules.discover(
            listOf(
                file("ExpenseTracker Shared – Home"),
                file("ExpenseTracker Shared – mine", ownedByMe = true),
                file("Holiday budget"),
                file("Copy of ExpenseTracker Shared – Home"),
                file("ExpenseTracker Shared – doc", mime = "application/vnd.google-apps.document"),
            ),
        )
        assertEquals(listOf("ExpenseTracker Shared – Home"), found.map { it.name })
    }

    @Test
    fun `a hyphen is not the same mark as the dash`() {
        assertTrue(DriveRules.discover(listOf(file("ExpenseTracker Shared - Home"))).isEmpty())
    }

    @Test
    fun `the owner finds their own marked sheet after a reinstall`() {
        val found = DriveRules.rediscoverOwn(
            listOf(file("ExpenseTracker Shared – Home", ownedByMe = true), file("ExpenseTracker Shared – theirs")),
        )
        assertEquals(listOf("ExpenseTracker Shared – Home"), found.map { it.name })
    }

    @Test
    fun `a sheet needs the meta tab to be ours`() {
        assertTrue(DriveRules.hasMetaTab(listOf("_meta", "events")))
        assertFalse(DriveRules.hasMetaTab(listOf("Sheet1")))
    }

    @Test
    fun `parses a Drive file list`() {
        val json = """{"files":[{"id":"a1","name":"ExpenseTracker Shared – Home","mimeType":"$sheet","ownedByMe":false}]}"""
        assertEquals(listOf(DriveFile("a1", "ExpenseTracker Shared – Home", sheet, false)), DriveJson.files(json))
    }

    @Test
    fun `parses the details of one picked file`() {
        val json = """{"id":"a1","name":"ExpenseTracker Shared – Home","mimeType":"$sheet","ownedByMe":false}"""
        assertEquals(DriveFile("a1", "ExpenseTracker Shared – Home", sheet, false), DriveJson.file(json))
    }

    @Test
    fun `parses an empty or fileless reply as no files`() {
        assertEquals(emptyList<DriveFile>(), DriveJson.files("""{"files":[]}"""))
        assertEquals(emptyList<DriveFile>(), DriveJson.files("{}"))
    }

    @Test
    fun `parses permissions without keeping anyone's address`() {
        val json = """{"permissions":[{"id":"p1","role":"owner","type":"user","emailAddress":"a@example.com"},
            {"id":"p2","role":"writer","type":"user"}]}"""
        assertEquals(listOf(DrivePermission("p1", "owner", "user"), DrivePermission("p2", "writer", "user")), DriveJson.permissions(json))
    }

    @Test
    fun `reads the short reason from a Google error`() {
        val json = """{"error":{"code":403,"message":"Request had insufficient authentication scopes.",
            "errors":[{"reason":"insufficientPermissions"}],"status":"PERMISSION_DENIED"}}"""
        assertEquals("insufficientPermissions", DriveJson.errorReason(json))
    }

    @Test
    fun `falls back to the status when there is no errors list`() {
        assertEquals("NOT_FOUND", DriveJson.errorReason("""{"error":{"code":404,"status":"NOT_FOUND"}}"""))
        assertNull(DriveJson.errorReason("not json"))
    }

    @Test
    fun `reads sheet values as text and an empty tab as nothing`() {
        assertEquals(listOf(listOf("joined", "p1"), listOf("x")), DriveJson.values("""{"values":[["joined","p1"],["x"]]}"""))
        assertEquals(emptyList<List<String>>(), DriveJson.values("""{"range":"events!A1:Z1000"}"""))
    }

    @Test
    fun `reads my own account id without asking for an address`() {
        assertEquals("p1", DriveJson.myId("""{"user":{"permissionId":"p1"}}"""))
    }

    @Test
    fun `scope sets go from narrowest to widest`() {
        assertEquals(1, ScopeSet.File.scopes.size)
        assertTrue(ScopeSet.entries.zipWithNext().all { (a, b) -> a.scopes.size <= b.scopes.size })
    }
}
