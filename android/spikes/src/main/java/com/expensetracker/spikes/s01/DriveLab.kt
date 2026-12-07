package com.expensetracker.spikes.s01

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expensetracker.spikes.s04.SpikeLog
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One button per experiment of SPIKE-01 and SPIKE-02. Logs status codes and reasons, never addresses or tokens. */
class DriveLab : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Lab(this) } }
    }
}

private const val LOG = "spike01_log.txt"

@Composable
private fun Lab(activity: ComponentActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scopeSet by remember { mutableStateOf(ScopeSet.File) }
    var token by remember { mutableStateOf<String?>(null) }
    var sheetId by remember { mutableStateOf<String?>(null) }
    var email by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }

    fun log(operation: String, outcome: String) {
        SpikeLog.add(context, operation, scopeSet.label, outcome, fileName = LOG)
        refresh++
    }

    var picking by remember { mutableStateOf(false) }

    fun accept(result: AuthorizationResult) {
        token = result.accessToken
        val granted = result.grantedScopes.map { it.substringAfterLast('/') }.sorted()
        if (picking) {
            picking = false
            val picked = result.tokenResponseParams?.getString("picked_file_ids")?.split(",")?.filter { it.isNotBlank() }.orEmpty()
            sheetId = picked.firstOrNull()
            log("picker", "granted=$granted picked=${picked.size}")
        } else {
            log("authorize", if (result.accessToken != null) "ok granted=$granted" else "no token")
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { activityResult ->
        try {
            accept(Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(activityResult.data))
        } catch (e: ApiException) {
            log("authorize", "refused or failed, status=${e.statusCode}")
        }
    }

    fun send(request: AuthorizationRequest) {
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { result ->
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    accept(result)
                }
            }
            .addOnFailureListener { e -> log("authorize", "failed ${(e as? ApiException)?.statusCode ?: e.javaClass.simpleName}") }
    }

    fun authorize() {
        picking = false
        send(AuthorizationRequest.builder().setRequestedScopes(scopeSet.scopes.map { Scope(it) }).build())
    }

    /** The one-time file picker: drive.file only, and the token must not carry any broader grant made earlier. */
    fun pick() {
        picking = true
        scopeSet = ScopeSet.File
        send(
            AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(Scopes.DRIVE_FILE)))
                .setOptOutIncludingGrantedScopes(true)
                .setPrompt(AuthorizationRequest.Prompt.CONSENT)
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER, "true")
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES, DriveRules.SHEET_MIME)
                .build(),
        )
    }

    /** Runs a call off the main thread and logs it. [summary] turns a successful body into a safe short line. */
    fun run(operation: String, call: (DriveApi) -> Reply, summary: (String) -> String = { "" }) {
        val current = token ?: return log(operation, "authorize first")
        scope.launch {
            val reply = withContext(Dispatchers.IO) { call(DriveApi(current)) }
            val detail = if (reply.ok) summary(reply.body) else "reason=${reply.reason}"
            log(operation, "HTTP ${reply.status} $detail")
        }
    }

    fun flow(operation: String, steps: (JoinFlow) -> String) {
        val current = token ?: return log(operation, "authorize first")
        scope.launch { log(operation, withContext(Dispatchers.IO) { steps(JoinFlow(DriveApi(current))) }) }
    }

    fun withSheet(operation: String, action: (String) -> Unit) {
        val id = sheetId ?: return log(operation, "no sheet selected: create or list one first")
        action(id)
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("SPIKE-01 / 02 lab", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ScopeSet.entries.forEach { set ->
                FilterChip(selected = set == scopeSet, onClick = { scopeSet = set; token = null }, label = { Text(set.label) })
            }
        }
        Buttons {
            Button(onClick = { authorize() }) { Text("Authorize") }
            OutlinedButton(onClick = {
                val current = token ?: return@OutlinedButton log("revoke", "nothing to revoke")
                run("revoke", { it.revokeGrant() })
                Identity.getAuthorizationClient(activity).clearToken(ClearTokenRequest.builder().setToken(current).build())
                token = null
            }) { Text("Revoke grant") }
        }
        Text("Selected sheet: ${sheetId?.let { "yes" } ?: "none"}", fontSize = 12.sp)

        Text("Owner", style = MaterialTheme.typography.titleMedium)
        Buttons {
            Button(onClick = {
                val title = "${DriveRules.PREFIX} spike ${LocalTime.now().format(DateTimeFormatter.ofPattern("HHmmss"))}"
                run("create", { it.createMarkedSheet(title) }) { body ->
                    sheetId = JSONObject(body).getString("spreadsheetId")
                    "created marked sheet"
                }
            }) { Text("Create") }
            Button(onClick = {
                run("find-own", { it.list(DriveRules.OWNED_QUERY) }) { body ->
                    val found = DriveRules.rediscoverOwn(DriveJson.files(body))
                    sheetId = found.firstOrNull()?.id
                    "marked sheets I own: ${found.size}"
                }
            }) { Text("Find mine") }
        }
        OutlinedTextField(email, { email = it }, label = { Text("Invitee's Google address") }, singleLine = true)
        Buttons {
            Button(onClick = { withSheet("share") { id -> run("share", { it.share(id, email.trim()) }) { "shared as writer" } } }) { Text("Share") }
            Button(onClick = { withSheet("block-reshare") { id -> run("block-reshare", { it.blockResharing(id) }) } }) { Text("Block resharing") }
        }
        Buttons {
            Button(onClick = {
                withSheet("permissions") { id ->
                    run("permissions", { it.permissions(id) }) { body -> DriveJson.permissions(body).joinToString { "${it.role}/${it.type}" } }
                }
            }) { Text("List access") }
            Button(onClick = {
                withSheet("remove") { id ->
                    run("remove", { api ->
                        val list = api.permissions(id)
                        val other = if (list.ok) DriveJson.permissions(list.body).firstOrNull { it.role != "owner" } else null
                        if (other == null) list else api.removePermission(id, other.id)
                    }) { "done (or nobody else had access)" }
                }
            }) { Text("Remove other") }
        }

        Text("Invitee", style = MaterialTheme.typography.titleMedium)
        Buttons {
            Button(onClick = {
                run("find-shared", { it.list(DriveRules.SHARED_WITH_ME_QUERY) }) { body ->
                    val files = DriveJson.files(body)
                    val found = DriveRules.discover(files)
                    sheetId = found.firstOrNull()?.id
                    "returned=${files.size} marked-and-not-mine=${found.size}"
                }
            }) { Text("Find shared") }
            Button(onClick = { pick() }) { Text("Pick a file") }
            Button(onClick = {
                withSheet("check-picked") { id ->
                    run("check-picked", { it.details(id) }) { body ->
                        "marked-and-not-mine=${DriveRules.discover(listOf(DriveJson.file(body))).isNotEmpty()}"
                    }
                }
            }) { Text("Check picked") }
        }

        Text("Both", style = MaterialTheme.typography.titleMedium)
        Buttons {
            Button(onClick = {
                withSheet("tabs") { id ->
                    run("tabs", { it.sheetTitles(id) }) { body ->
                        val sheets = JSONObject(body).getJSONArray("sheets")
                        val titles = List(sheets.length()) { sheets.getJSONObject(it).getJSONObject("properties").getString("title") }
                        "has _meta=${DriveRules.hasMetaTab(titles)}"
                    }
                }
            }) { Text("Check tabs") }
            Button(onClick = {
                withSheet("read") { id ->
                    run("read", { it.readRows(id) }) { body -> "rows=${JSONObject(body).optJSONArray("values")?.length() ?: 0}" }
                }
            }) { Text("Read") }
            Button(onClick = {
                withSheet("write") { id -> run("write", { it.appendRow(id, "synthetic row ${System.currentTimeMillis()}") }) { "row appended" } }
            }) { Text("Write") }
        }

        Text("SPIKE-02 (use all three scopes)", style = MaterialTheme.typography.titleMedium)
        Buttons {
            Button(onClick = {
                flow("auto-join") { join ->
                    val (id, line) = join.autoJoin()
                    sheetId = id ?: sheetId
                    line
                }
            }) { Text("Auto join") }
            Button(onClick = { withSheet("leave") { id -> flow("leave") { it.leave(id) } } }) { Text("Leave") }
        }
        Buttons {
            Button(onClick = { withSheet("state") { id -> flow("state") { it.show(id) } } }) { Text("State") }
            Button(onClick = { withSheet("owner-sync") { id -> flow("owner-sync") { it.ownerSync(id) } } }) { Text("Owner sync") }
            Button(onClick = { withSheet("remove-member") { id -> flow("remove-member") { it.removeMember(id) } } }) { Text("Remove member") }
        }

        Buttons {
            Text("Log (newest first)", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { SpikeLog.clear(context, LOG); refresh++ }) { Text("Clear") }
        }
        val state = refresh // read so the log redraws after each call
        SpikeLog.last(context, fileName = LOG).forEach {
            if (state >= 0) Text(it.substringAfter('\t'), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        }
    }
}

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}
