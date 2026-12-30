package com.musepipe.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

sealed interface UiState {
    data object Loading : UiState
    data object Empty : UiState
    data class Ready(val log: List<String>) : UiState
    data class Error(val msg: String) : UiState
    data object Offline : UiState
    data object PermissionDenied : UiState
}

class PipeViewModel : ViewModel() {
    private val _s = MutableStateFlow<UiState>(UiState.Empty)
    val state = _s.asStateFlow()
    private val log = mutableListOf<String>()
    fun add(m: String) { log.add(0, m); _s.value = UiState.Ready(log.toList()) }
    fun loading() { _s.value = UiState.Loading }
    fun offline() { _s.value = UiState.Offline }
    fun denied() { _s.value = UiState.PermissionDenied }
    fun retry() { _s.value = if (log.isEmpty()) UiState.Empty else UiState.Ready(log.toList()) }
    fun clear() { log.clear(); _s.value = UiState.Empty }
    fun logText(): String = log.reversed().joinToString("\n")
}

/** Persistent WebView: never destroyed on toggle, never onPause()d (Musenger lesson:
 *  hiding/pausing the WebView killed the Muse session and picker). */
object WebHolder {
    var web: WebView? = null
    var popup: WebView? = null
    var fileCallback: ValueCallback<Array<Uri>>? = null
    var onEvent: (String) -> Unit = {}
    var onPage: (String) -> Unit = {}

    fun obtain(ctx: Context, startUrl: String, wide: Boolean): WebView {
        web?.let { return it }
        val w = create(ctx, wide)
        web = w
        w.loadUrl(startUrl)
        return w
    }

    fun create(ctx: Context, wide: Boolean): WebView {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        val w = WebView(ctx.applicationContext)
        cookies.setAcceptThirdPartyCookies(w, true)
        with(w.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            builtInZoomControls = true
            displayZoomControls = false
            loadWithOverviewMode = wide
            useWideViewPort = wide
            textZoom = 100
            userAgentString =
                "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val url = req.url.toString()
                if (url.startsWith("https://") || url.startsWith("http" + "://")) return false
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, req.url)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                } catch (e: ActivityNotFoundException) {
                    onEvent("No app for link: $url"); true
                }
            }
            override fun onPageFinished(view: WebView, url: String) {
                CookieManager.getInstance().flush()
                view.evaluateJavascript(LoginSession.viewportScript(wide), null)
                onPage(url)
            }
            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame) onEvent("Page error: ${err.description}")
            }
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, err: SslError) {
                handler.cancel()
                onEvent("SSL error blocked")
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
            ): Boolean {
                val child = create(ctx, wide)
                popup = child
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = child
                resultMsg.sendToTarget()
                onEvent("Popup opened")
                return true
            }
            override fun onCloseWindow(window: WebView) {
                if (popup === window) popup = null
                onEvent("Popup closed")
            }
            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                onEvent("file-chooser")
                return true
            }
        }
        return w
    }

    fun flushSession() {
        CookieManager.getInstance().flush()
        WebStorage.getInstance()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            getSharedPreferences("crash", MODE_PRIVATE).edit()
                .putString("last", e.stackTraceToString()).apply()
        }
        setContent { MusePipeTheme { AppScreen() } }
    }
    override fun onPause() {
        super.onPause()
        WebHolder.flushSession() // persist cookies; do NOT pause the WebView itself
    }
}

fun isOnline(c: Context): Boolean {
    val cm = c.getSystemService(ConnectivityManager::class.java)
    val n = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(n) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

@Composable
fun AppScreen(vm: PipeViewModel = viewModel()) {
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val prefs = remember { ctx.getSharedPreferences("musepipe", Context.MODE_PRIVATE) }
    var command by remember { mutableStateOf("") }; var showWeb by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf(SessionState.Unknown) }
    var pageUrl by remember { mutableStateOf(prefs.getString("chat_url", "") ?: "") }
    var wide by remember { mutableStateOf(prefs.getBoolean("wide", false)) }
    var popupTick by remember { mutableStateOf(0) }
    var paused by remember { mutableStateOf(false) }; var pending by remember { mutableStateOf<PipeAction?>(null) }
    val guard = remember { LoopGuard() }

    val fileLauncher = rememberFileLauncher()
    WebHolder.onEvent = { msg ->
        if (msg == "file-chooser") {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }
            fileLauncher.launch(intent)
        } else vm.add(msg)
        popupTick++
    }
    WebHolder.onPage = { url -> pageUrl = url }

    val web = remember(showWeb) {
        if (showWeb) WebHolder.obtain(ctx, LoginSession.startUrl(pageUrl), wide) else WebHolder.web
    }

    BridgePoll(showWeb, vm, guard, paused, onSession = { session = it },
        onPending = { pending = it })
    BackHandler(enabled = showWeb) {
        val popup = WebHolder.popup
        val w = WebHolder.web
        when {
            popup != null -> { WebHolder.popup = null; popupTick++ }
            w != null && w.canGoBack() -> w.goBack()
            else -> showWeb = false
        }
    }

    Scaffold { pad ->
        if (showWeb && web != null) {
            LoginOverlay(
                web = web, popup = WebHolder.popup, popupTick = popupTick,
                session = session, pageUrl = pageUrl, wide = wide,
                onClose = { WebHolder.flushSession(); showWeb = false },
                onChats = {
                    web.evaluateJavascript(LoginSession.CHATS_SCRIPT) { r ->
                        vm.add("Chats: $r (if not-found, use Home then open the chat manually)")
                    }
                },
                onSelect = {
                    val url = web.url ?: pageUrl
                    if (LoginSession.isThreadUrl(url)) {
                        prefs.edit().putString("chat_url", url).apply()
                        pageUrl = url
                        WebHolder.flushSession()
                        vm.add("Chat saved: $url")
                        showWeb = false
                    } else vm.add("Open a chat first, then tap Select this chat. Current: $url")
                },
                onToggleWide = {
                    wide = !wide
                    prefs.edit().putBoolean("wide", wide).apply()
                    web.settings.useWideViewPort = wide
                    web.settings.loadWithOverviewMode = wide
                    web.evaluateJavascript(LoginSession.viewportScript(wide), null)
                    web.reload()
                },
                onDiagnostics = {
                    val hasCookie = CookieManager.getInstance()
                        .getCookie("https://muse.ai/") != null
                    val text = "url=${web.url}\ntitle=${web.title}\nsession=$session\n" +
                        "cookiePresent=$hasCookie\nsavedChat=$pageUrl\nwide=$wide"
                    val clip = ctx.getSystemService(ClipboardManager::class.java)
                    clip.setPrimaryClip(ClipData(
                        ClipDescription("musepipe-diag", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                        ClipData.Item(text)))
                    vm.add("Diagnostics copied:\n$text")
                }
            )
        } else {
            Column(
                Modifier.padding(pad).padding(Spacing.Lg).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                HeaderCard(session = session, savedChat = pageUrl)
                CommandCard(
                    command = command, onCommand = { command = it },
                    loading = state is UiState.Loading, paused = paused,
                    onPaused = { paused = it; vm.add(if (it) "Paused" else "Resumed") },
                    onLogin = { showWeb = true },
                    onAccessibility = {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRead = {
                        val s = PipeAccessibilityService.instance
                        if (s == null) vm.denied() else vm.add(s.readScreen().take(800))
                    },
                    onQuick = { command = it },
                    onHomeBack = { home ->
                        val svc = PipeAccessibilityService.instance
                        if (svc == null) vm.denied()
                        else vm.add((if (home) "Home" else "Back") + " -> " +
                            svc.execute(if (home) PipeAction.Home else PipeAction.Back))
                    },
                    onSend = {
                        if (!isOnline(ctx)) { vm.offline() } else {
                        val svc = PipeAccessibilityService.instance
                        if (svc == null) { vm.denied() } else {
                        guard.reset(); vm.loading()
                        val prompt = ActionProtocol.prompt(command, svc.readScreen())
                        val clip = ctx.getSystemService(ClipboardManager::class.java)
                        clip.setPrimaryClip(ClipData(
                            ClipDescription("musepipe", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                            ClipData.Item(prompt)))
                        showWeb = true
                        val w = WebHolder.obtain(ctx, LoginSession.startUrl(pageUrl), wide)
                        w.postDelayed({
                            val js = "(function(){var t=document.querySelector(" +
                                "'textarea,[contenteditable=true]');if(!t)return 'no-composer';" +
                                "t.focus();document.execCommand('insertText',false," +
                                JSONObject.quote(prompt) + ");return 'filled';})()"
                            w.evaluateJavascript(js) { r ->
                                vm.add("Prompt ready: $r. Press send in Muse; reply auto-executes.")
                            }
                        }, 1200)
                    } }
                    }
                )
                LogCard(
                    state = state,
                    onCopy = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java)
                        clip.setPrimaryClip(ClipData(
                            ClipDescription("musepipe-log", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                            ClipData.Item(vm.logText())))
                        vm.add("Log copied")
                    },
                    onClear = { vm.clear() },
                    onRetry = { vm.retry() }
                )
            }
        }
    }

    ConfirmPending(pending, vm) { pending = null }

}

@Composable
fun ConfirmPending(pending: PipeAction?, vm: PipeViewModel, onDone: () -> Unit) {
    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { onDone() },
            title = { Text(stringResource(R.string.confirm_title)) },
            text = { Text(action.toString()) },
            confirmButton = {
                Button(onClick = {
                    val svc = PipeAccessibilityService.instance
                    if (svc != null) vm.add("$action -> " + svc.execute(action))
                    onDone()
                }) { Text(stringResource(R.string.confirm_run)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { onDone(); vm.add("Cancelled: $action") }) {
                    Text(stringResource(R.string.confirm_cancel))
                }
            }
        )
    }
}

@Composable
fun rememberFileLauncher() = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()
) { result ->
    val uris = if (result.resultCode == Activity.RESULT_OK) {
        result.data?.data?.let { arrayOf(it) }
    } else null
    WebHolder.fileCallback?.onReceiveValue(uris)
    WebHolder.fileCallback = null
}

@Composable
fun BridgePoll(
    showWeb: Boolean, vm: PipeViewModel, guard: LoopGuard, paused: Boolean,
    onSession: (SessionState) -> Unit, onPending: (PipeAction) -> Unit
) {
    var lastAction by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    // Session probe + reply poll while the bridge is open.
    LaunchedEffect(showWeb) {
        while (showWeb) {
            delay(700)
            val w = WebHolder.web ?: continue
            w.evaluateJavascript(LoginSession.PROBE_SCRIPT) { r ->
                runCatching {
                    val o = JSONObject(r.trim().removeSurrounding("\"").replace("\\\"", "\""))
                    onSession(LoginSession.classify(
                        o.optBoolean("composer"), o.optBoolean("login"), o.optBoolean("ready")
                    )
                }
            }
            w.evaluateJavascript(
                "(function(){var els=[...document.querySelectorAll('p,div,span')];" +
                    "for(var i=els.length-1;i>=0;i--){var t=els[i].innerText||'';" +
                    "if(t.length<2000&&t.indexOf('\"action\"')>=0&&t.indexOf('[MusePipe]')<0)return t;}return '';})()"
            ) { r ->
                val raw = r?.trim('"')?.replace("\\\"", "\"")?.replace("\\n", "\n").orEmpty()
                val plan = ActionProtocol.parsePlan(raw)
                if (plan.isNotEmpty() && raw != lastAction) {
                    lastAction = raw
                    val svc = PipeAccessibilityService.instance
                    scope.launch {
                        if (paused) vm.add("Paused: plan not executed")
                        else if (svc != null) {
                            for (action in plan) {
                                if (!guard.allow(action)) { vm.add("Loop guard stopped plan"); break }
                                if (SafetyGuard.needsConfirm(action)) {
                                    onPending(action); vm.add("Confirm needed: $action"); break
                                }
                                if (action is PipeAction.Wait) delay(action.ms)
                                val res = svc.execute(action)
                                vm.add("$action -> $res")
                                if (action == PipeAction.Done || res.startsWith("Blocked")) break
                                delay(450)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HeaderCard(session: SessionState, savedChat: String) {
    Card(
        shape = RoundedCornerShape(Spacing.Radius),
        colors = CardDefaults.cardColors(containerColor = Tokens.Surface)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.Lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Text(stringResource(R.string.title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.subtitle), color = Tokens.Muted)
            val status = when (session) {
                SessionState.LoggedIn -> stringResource(R.string.session_in)
                SessionState.LoginNeeded -> stringResource(R.string.session_needed)
                SessionState.Loading -> stringResource(R.string.status_loading)
                SessionState.Unknown -> stringResource(R.string.session_unknown)
            }
            val statusColor by animateColorAsState(if (session == SessionState.LoggedIn) Tokens.Accent else Tokens.Muted, label = "session")
            Text(status, color = statusColor, style = MaterialTheme.typography.labelLarge)
            if (savedChat.isNotEmpty()) {
                Text(savedChat, color = Tokens.Muted, style = MaterialTheme.typography.bodyMedium)
            }
            Text(stringResource(R.string.warning), color = Tokens.Muted,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommandCard(
    command: String, onCommand: (String) -> Unit, loading: Boolean,
    paused: Boolean, onPaused: (Boolean) -> Unit,
    onLogin: () -> Unit, onAccessibility: () -> Unit, onRead: () -> Unit,
    onQuick: (String) -> Unit, onHomeBack: (Boolean) -> Unit, onSend: () -> Unit
) {
    val pauseCd = stringResource(R.string.pause_control)
    Card(
        shape = RoundedCornerShape(Spacing.Radius),
        colors = CardDefaults.cardColors(containerColor = Tokens.Surface)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.Lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.Md)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                Button(
                    onClick = onLogin, enabled = !loading,
                    modifier = Modifier.weight(1f).height(Spacing.Touch)
                        .semantics { role = Role.Button }
                ) { Text(stringResource(R.string.login)) }
                OutlinedButton(
                    onClick = onAccessibility,
                    modifier = Modifier.weight(1f).height(Spacing.Touch)
                ) { Text(stringResource(R.string.accessibility)) }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.pause_control), modifier = Modifier.weight(1f))
                Switch(checked = paused, onCheckedChange = onPaused,
                    modifier = Modifier.semantics { contentDescription = pauseCd })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                AssistChip(onClick = { onQuick("Open Settings and show Display settings") },
                    label = { Text(stringResource(R.string.quick_settings)) },
                    modifier = Modifier.height(Spacing.Touch))
                AssistChip(onClick = { onQuick("Read the current screen and tell me what you see") },
                    label = { Text(stringResource(R.string.quick_read)) },
                    modifier = Modifier.height(Spacing.Touch))
                AssistChip(onClick = { onHomeBack(true) },
                    label = { Text(stringResource(R.string.quick_home)) },
                    modifier = Modifier.height(Spacing.Touch))
                AssistChip(onClick = { onHomeBack(false) },
                    label = { Text(stringResource(R.string.quick_back)) },
                    modifier = Modifier.height(Spacing.Touch))
                AssistChip(onClick = onRead,
                    label = { Text(stringResource(R.string.read_screen)) },
                    modifier = Modifier.height(Spacing.Touch))
            }
            OutlinedTextField(
                command, onCommand,
                label = { Text(stringResource(R.string.command_hint)) },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = onSend, enabled = !loading,
                modifier = Modifier.fillMaxWidth().height(Spacing.Touch)
                    .semantics { role = Role.Button }
            ) { Text(stringResource(R.string.send)) }
        }
    }
}

@Composable
fun LogCard(state: UiState, onCopy: () -> Unit, onClear: () -> Unit, onRetry: () -> Unit) {
    Card(
        shape = RoundedCornerShape(Spacing.Radius),
        colors = CardDefaults.cardColors(containerColor = Tokens.Surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.Lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                Text(stringResource(R.string.log_title),
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onCopy, modifier = Modifier.height(Spacing.Touch)) {
                    Text(stringResource(R.string.copy_log))
                }
                OutlinedButton(onClick = onClear, modifier = Modifier.height(Spacing.Touch)) {
                    Text(stringResource(R.string.clear_log))
                }
            }
            when (val s = state) {
                UiState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.width(Spacing.Sm))
                    Text(stringResource(R.string.status_loading))
                }
                UiState.Empty -> Text(stringResource(R.string.empty), color = Tokens.Muted)
                UiState.Offline -> Text(stringResource(R.string.offline), color = Tokens.Error)
                UiState.PermissionDenied ->
                    Text(stringResource(R.string.permission), color = Tokens.Error)
                is UiState.Error -> Column {
                    Text(stringResource(R.string.status_error))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                is UiState.Ready -> LazyColumn(
                    modifier = Modifier.height(Spacing.Touch * 5),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    itemsIndexed(s.log, key = { i, e -> i.toString() + e.hashCode() }) { _, entry ->
                        Text(entry, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginOverlay(
    web: WebView, popup: WebView?, popupTick: Int,
    session: SessionState, pageUrl: String, wide: Boolean,
    onClose: () -> Unit, onChats: () -> Unit, onSelect: () -> Unit,
    onToggleWide: () -> Unit, onDiagnostics: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = Tokens.Bg) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth().padding(Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                val status = when (session) {
                    SessionState.LoggedIn -> stringResource(R.string.session_in)
                    SessionState.LoginNeeded -> stringResource(R.string.session_needed)
                    SessionState.Loading -> stringResource(R.string.status_loading)
                    SessionState.Unknown -> stringResource(R.string.session_unknown)
                }
                Text(status, color = Tokens.Accent, style = MaterialTheme.typography.labelLarge)
                if (pageUrl.isNotEmpty()) {
                    Text(pageUrl, color = Tokens.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                    OutlinedButton(onClick = onClose, modifier = Modifier.height(Spacing.Touch)) {
                        Text(stringResource(R.string.web_close))
                    }
                    OutlinedButton(
                        onClick = { if (web.canGoBack()) web.goBack() },
                        modifier = Modifier.height(Spacing.Touch)
                    ) { Text(stringResource(R.string.web_back)) }
                    OutlinedButton(onClick = { web.reload() },
                        modifier = Modifier.height(Spacing.Touch)) {
                        Text(stringResource(R.string.web_reload))
                    }
                    OutlinedButton(
                        onClick = { web.loadUrl("https://muse.ai/") },
                        modifier = Modifier.height(Spacing.Touch)
                    ) { Text(stringResource(R.string.web_home)) }
                    OutlinedButton(onClick = onChats, modifier = Modifier.height(Spacing.Touch)) {
                        Text(stringResource(R.string.web_chats))
                    }
                    Button(onClick = onSelect, modifier = Modifier.height(Spacing.Touch)
                        .semantics { role = Role.Button }) {
                        Text(stringResource(R.string.web_select))
                    }
                    OutlinedButton(onClick = onToggleWide,
                        modifier = Modifier.height(Spacing.Touch)) {
                        Text(stringResource(if (wide) R.string.web_mobile else R.string.web_wide))
                    }
                    OutlinedButton(onClick = onDiagnostics,
                        modifier = Modifier.height(Spacing.Touch)) {
                        Text(stringResource(R.string.web_diag))
                    }
                }
                Text(stringResource(R.string.login_hint), color = Tokens.Muted,
                    style = MaterialTheme.typography.bodyMedium)
            }
            val shown = popup ?: web
            key(shown) { AndroidView(
                factory = { shown },
                update = { /* persistent WebView; popupTick=$popupTick forces rebind */ },
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun PreviewApp() { MusePipeTheme { HeaderCard(SessionState.Unknown, "") } }
