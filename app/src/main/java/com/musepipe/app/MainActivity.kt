package com.musepipe.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONException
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
    @Volatile var paused = false
    private var job: Job? = null

    fun runApi(command: String, key: String, model: String, guard: LoopGuard,
               onPending: (PipeAction) -> Unit) {
        job?.cancel(); guard.reset(); loading()
        job = viewModelScope.launch {
            val history = mutableListOf<String>()
            try {
                repeat(ApiBrain.MAX_ROUNDS) {
                    if (paused) return@launch add("Paused: stopped")
                    val svc = PipeAccessibilityService.instance ?: return@launch denied()
                    if (svc.isBlocked()) return@launch add("Blocked: sensitive app, nothing sent")
                    val prompt = ApiBrain.prompt(command, svc.readScreen(), history)
                    val reply = withContext(Dispatchers.IO) { ApiBrain.ask(key, model, prompt) }
                    val plan = ActionProtocol.parsePlan(reply)
                    if (plan.isEmpty()) return@launch add("No action in reply")
                    for (action in plan) {
                        if (paused) return@launch add("Paused: stopped")
                        if (action == PipeAction.Done) return@launch add("Done")
                        if (!guard.allow(action)) return@launch add("Loop guard stopped plan")
                        if (SafetyGuard.needsConfirm(action)) {
                            onPending(action); return@launch add("Confirm needed: $action")
                        }
                        if (action is PipeAction.Wait) delay(action.ms)
                        val res = svc.execute(action)
                        add("$action -> $res"); history.add("$action -> ${res.take(80)}")
                        if (res.startsWith("Blocked")) return@launch
                        delay(700)
                    }
                }
                add("Stopped after ${ApiBrain.MAX_ROUNDS} rounds")
            } catch (e: IOException) { add("Error: ${e.message}")
            } catch (e: JSONException) { add("Error: bad API reply") }
        }
    }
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
        CliHost.init(this); PipeKeepAlive.init(this); PipeKeepAlive.ensure()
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
    var wide by remember { mutableStateOf(prefs.getBoolean("wide", false)) }; var popupTick by remember { mutableStateOf(0) }
    var paused by remember { mutableStateOf(CliHost.paused(ctx).also { vm.paused = it }) }; var pending by remember { mutableStateOf<PipeAction?>(null) }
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
        if (showWeb) WebHolder.obtain(ctx, LoginSession.startUrl(pageUrl), wide) else WebHolder.web }
    BridgePoll(showWeb, vm, guard, paused, onSession = { session = it }, onPending = { pending = it })
    BackHandler(enabled = showWeb) {
        val popup = WebHolder.popup; val w = WebHolder.web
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
            TabbedScreen(
                vm = vm, state = state, prefs = prefs, session = session, savedChat = pageUrl,
                command = command, onCommand = { command = it },
                paused = paused,
                onPaused = { paused = it; vm.paused = it; CliHost.setPaused(ctx, it); vm.add(if (it) "Paused" else "Resumed") },
                onLogin = { showWeb = true },
                onAccessibility = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onRead = {
                    val svc = PipeAccessibilityService.instance
                    if (svc == null) vm.denied() else vm.add(svc.readScreen().take(800))
                },
                onQuick = { command = it },
                onHomeBack = { home ->
                    val svc = PipeAccessibilityService.instance
                    if (svc == null) vm.denied()
                    else vm.add((if (home) "Home" else "Back") + " -> " +
                        svc.execute(if (home) PipeAction.Home else PipeAction.Back))
                },
                onSend = {
                    val key = prefs.getString("api_key", "").orEmpty()
                    if (!isOnline(ctx)) { vm.offline() } else if (key.isNotEmpty()) {
                        vm.runApi(command, key,
                            prefs.getString("api_model", ApiBrain.DEFAULT_MODEL) ?: ApiBrain.DEFAULT_MODEL,
                            guard) { pending = it }
                    } else {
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
                        }
                    }
                },
                onCopyLog = {
                    val clip = ctx.getSystemService(ClipboardManager::class.java)
                    clip.setPrimaryClip(ClipData(
                        ClipDescription("musepipe-log", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                        ClipData.Item(vm.logText())))
                    vm.add("Log copied")
                }
            )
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
    val isPaused by rememberUpdatedState(paused)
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
                        o.optBoolean("composer"), o.optBoolean("login"), o.optBoolean("ready")))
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
                        if (isPaused) vm.add("Paused: plan not executed")
                        else if (svc != null) {
                            for (action in plan) {
                                if (isPaused) break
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

@Composable
fun CliCard(vm: PipeViewModel) {
    val ctx = LocalContext.current
    var enabled by remember { mutableStateOf(CliHost.enabled(ctx)) }
    var killSwitch by remember { mutableStateOf(CliHost.paused(ctx)) }
    var codeTick by remember { mutableStateOf(0) }
    val code = remember(codeTick) { CliHost.pairingCode(ctx) }
    val cliStatus by CliHost.status.collectAsStateWithLifecycle()
    val cliEvent by CliHost.lastEvent.collectAsStateWithLifecycle()
    Card(
        shape = RoundedCornerShape(Spacing.Radius),
        colors = CardDefaults.cardColors(containerColor = Tokens.Surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.Lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Text(stringResource(R.string.cli_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.cli_hint), color = Tokens.Muted,
                style = MaterialTheme.typography.bodyMedium)
            Text(
                when (cliStatus) {
                    CliHost.Status.ONLINE -> stringResource(R.string.cli_online)
                    CliHost.Status.CONNECTING -> stringResource(R.string.cli_connecting)
                    CliHost.Status.ERROR -> stringResource(R.string.cli_error)
                    CliHost.Status.OFF -> stringResource(R.string.cli_off)
                },
                color = if (cliStatus == CliHost.Status.ONLINE) Tokens.Accent else Tokens.Muted,
                style = MaterialTheme.typography.labelLarge
            )
            if (cliEvent.isNotEmpty()) {
                Text(cliEvent, color = Tokens.Muted,
                    style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cli_enable), modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = {
                    enabled = it; CliHost.setEnabled(ctx, it)
                    vm.add(if (it) "CLI host enabled" else "CLI host disabled")
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cli_kill), modifier = Modifier.weight(1f))
                Switch(checked = killSwitch, onCheckedChange = {
                    killSwitch = it; CliHost.setPaused(ctx, it)
                    vm.add(if (it) "CLI kill switch on" else "CLI kill switch off")
                })
            }
            Text(code, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                OutlinedButton(
                    onClick = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java)
                        clip.setPrimaryClip(ClipData(
                            ClipDescription("musepipe-pairing", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                            ClipData.Item(code)))
                        vm.add("Pairing code copied. Keep it secret.")
                    },
                    modifier = Modifier.weight(1f).height(Spacing.Touch)
                ) { Text(stringResource(R.string.cli_copy)) }
                OutlinedButton(
                    onClick = {
                        CliHost.regenerate(ctx); codeTick++
                        vm.add("Pairing regenerated. Old code revoked.")
                    },
                    modifier = Modifier.weight(1f).height(Spacing.Touch)
                ) { Text(stringResource(R.string.cli_revoke)) }
            }
            if (!PipeKeepAlive.batteryExempt(ctx)) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                .setData(Uri.parse("package:" + ctx.packageName)))
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(Spacing.Touch)
                ) { Text(stringResource(R.string.cli_battery)) }
            }
        }
    }
}

@Composable
fun ApiCard(prefs: SharedPreferences) {
    var key by remember { mutableStateOf(prefs.getString("api_key", "").orEmpty()) }
    OutlinedTextField(
        key,
        { key = it; prefs.edit().putString("api_key", it.trim()).apply() },
        label = { Text(stringResource(R.string.api_key_hint)) },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

// ---- Clean grouped-list UI (v0.5.3 preview) + liquid-glass squish dock ----
// Glass + squish ONLY on dock (chrome); content solid clean per ios-liquid-glass skill.
enum class PipeTab(val label: String, val glyph: String) {
    Home("Home", "⌂"), Control("Control", "◎"), Bridge("Bridge", "⇄"), Activity("Activity", "☰")
}

@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), color = Tokens.Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = Spacing.Xs, top = Spacing.Sm))
}

@Composable
fun GroupCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(Spacing.D28), color = Tokens.White,
        shadowElevation = Spacing.D1, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Spacing.D20, vertical = Spacing.CardPad)) { content() }
    }
}

@Composable
fun GroupRow(title: String, subtitle: String? = null, trailing: String? = null,
             trailingColor: Color = Tokens.Muted, titleColor: Color = Tokens.Text,
             onClick: (() -> Unit)? = null, divider: Boolean = true,
             switch: @Composable (() -> Unit)? = null) {
    Column {
        Row(Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() }.semantics { role = Role.Button } else Modifier)
            .padding(vertical = Spacing.RowPad),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = titleColor, style = MaterialTheme.typography.titleLarge)
                if (subtitle != null) Text(subtitle, color = Tokens.Muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (trailing != null) Text(trailing, color = trailingColor, style = MaterialTheme.typography.bodyLarge)
            if (switch != null) switch()
        }
        if (divider) HorizontalDivider(color = Tokens.Divider)
    }
}

@Composable
fun GlassDock(tab: PipeTab, onTab: (PipeTab) -> Unit) {
    // Frosted liquid-glass chrome: translucent white, bright rim, soft shadow.
    // Squish: press scale 0.94 + selected pill spring morph (scaleX/scaleY).
    Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.D20, vertical = Spacing.RowPad)) {
        Row(
            Modifier.fillMaxWidth()
                .shadow(Spacing.Md, RoundedCornerShape(50), clip = false)
                .clip(RoundedCornerShape(50))
                .background(Tokens.Glass)
                .border(Spacing.D1, Tokens.GlassRim, RoundedCornerShape(50))
                .padding(Spacing.CardPad),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            PipeTab.entries.forEach { t ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val selected = t == tab
                val scale by animateFloatAsState(
                    targetValue = when { pressed -> 0.94f; selected -> 1f; else -> 0.98f },
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
                    label = "dockSquish")
                val pillW by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.82f,
                    animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
                    label = "dockPill")
                Column(
                    Modifier.weight(1f).height(Spacing.D56)
                        .graphicsLayer { scaleX = scale * pillW; scaleY = scale }
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) Tokens.Accent else Color.Transparent)
                        .clickable(interactionSource = interaction, indication = null) { onTab(t) }
                        .semantics { role = Role.Tab; contentDescription = t.label },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(t.glyph, style = MaterialTheme.typography.titleLarge, color = if (selected) Tokens.White else Tokens.Muted)
                    Text(t.label, style = MaterialTheme.typography.labelSmall,
                        color = if (selected) Tokens.White else Tokens.Muted, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun TabbedScreen(
    vm: PipeViewModel, state: UiState, prefs: SharedPreferences,
    session: SessionState, savedChat: String,
    command: String, onCommand: (String) -> Unit,
    paused: Boolean, onPaused: (Boolean) -> Unit,
    onLogin: () -> Unit, onAccessibility: () -> Unit, onRead: () -> Unit,
    onQuick: (String) -> Unit, onHomeBack: (Boolean) -> Unit, onSend: () -> Unit,
    onCopyLog: () -> Unit
) {
    var tab by remember { mutableStateOf(PipeTab.Home) }
    Box(Modifier.fillMaxSize().background(Tokens.Bg)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.D20).padding(top = Spacing.D28, bottom = Spacing.D120),
            verticalArrangement = Arrangement.spacedBy(Spacing.RowPad)
        ) {
            Text(stringResource(R.string.title), style = MaterialTheme.typography.headlineLarge, color = Tokens.Text)
            Text(when (tab) {
                PipeTab.Home -> "Phone control"
                PipeTab.Control -> "Control"
                PipeTab.Bridge -> "Bridge"
                PipeTab.Activity -> "Activity"
            }, color = Tokens.Muted, style = MaterialTheme.typography.bodyLarge)
            when (tab) {
                PipeTab.Home -> HomeTab(vm, onAccessibility)
                PipeTab.Control -> ControlTab(paused, onPaused, onRead, onQuick, onHomeBack)
                PipeTab.Bridge -> BridgeTab(prefs, session, savedChat, command, onCommand,
                    state is UiState.Loading, onLogin, onSend)
                PipeTab.Activity -> ActivityTab(state, onCopyLog, { vm.clear() }, { vm.retry() })
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { GlassDock(tab) { tab = it } }
    }
}

@Composable
fun HomeTab(vm: PipeViewModel, onAccessibility: () -> Unit) {
    val ctx = LocalContext.current
    var enabled by remember { mutableStateOf(CliHost.enabled(ctx)) }
    var codeTick by remember { mutableStateOf(0) }
    var showCode by remember { mutableStateOf(false) }
    val code = remember(codeTick) { CliHost.pairingCode(ctx) }
    val cliStatus by CliHost.status.collectAsStateWithLifecycle()
    val cliEvent by CliHost.lastEvent.collectAsStateWithLifecycle()
    val a11yOn = PipeAccessibilityService.instance != null
    Button(onClick = {
        // One tap: pipe on first, then open Muse (voice call inside Muse; no public Muse voice API to embed).
        if (!CliHost.enabled(ctx)) { enabled = true; CliHost.setEnabled(ctx, true) }
        if (PipeAccessibilityService.instance == null) {
            vm.add("Accessibility off: enable MusePipe, then tap Call Rem again")
            onAccessibility()
        } else {
            val muse = ctx.packageManager.getLaunchIntentForPackage("com.facebook.aura")
            if (muse != null) ctx.startActivity(muse)
            else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://muse.ai/"))) }
            vm.add("Pipe on. Muse opened: tap call for Rem")
        }
    }, modifier = Modifier.fillMaxWidth().height(Spacing.D60), shape = RoundedCornerShape(50)) {
        Text(stringResource(R.string.call_rem), style = MaterialTheme.typography.titleLarge)
    }
    SectionLabel("Status")
    GroupCard {
        GroupRow("Accessibility", if (a11yOn) "Phone control allowed" else "Tap to enable",
            trailing = if (a11yOn) "On" else "Off",
            trailingColor = if (a11yOn) Tokens.Accent else Tokens.Error,
            onClick = onAccessibility)
        GroupRow("CLI host", "Rem can connect",
            trailing = when (cliStatus) {
                CliHost.Status.ONLINE -> "Online"
                CliHost.Status.CONNECTING -> "Connecting"
                CliHost.Status.ERROR -> "Reconnecting"
                CliHost.Status.OFF -> "Off"
            },
            trailingColor = if (cliStatus == CliHost.Status.ONLINE) Tokens.Accent else Tokens.Muted,
            divider = false)
    }
    if (cliEvent.isNotEmpty()) Text(cliEvent, color = Tokens.Muted, style = MaterialTheme.typography.bodyMedium)
    SectionLabel("CLI connector")
    GroupCard {
        GroupRow("Enable CLI host", "Encrypted commands only", switch = {
            Switch(checked = enabled, onCheckedChange = {
                enabled = it; CliHost.setEnabled(ctx, it)
                vm.add(if (it) "CLI host enabled" else "CLI host disabled")
            })
        })
        GroupRow("Pairing code", if (showCode) code else "Hidden for safety",
            trailing = if (showCode) null else "Hidden")
        GroupRow("Copy code", titleColor = Tokens.Accent, onClick = {
            val clip = ctx.getSystemService(ClipboardManager::class.java)
            clip.setPrimaryClip(ClipData(
                ClipDescription("musepipe-pairing", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),
                ClipData.Item(code)))
            vm.add("Pairing code copied. Keep it secret.")
        })
        GroupRow(if (showCode) "Hide code" else "Show code", divider = false,
            onClick = { showCode = !showCode })
    }
    Text(stringResource(R.string.revoke_note), color = Tokens.Muted, style = MaterialTheme.typography.bodyMedium)
    Button(onClick = {
        CliHost.regenerate(ctx); codeTick++; showCode = false
        vm.add("Pairing regenerated. Old code revoked.")
    }, modifier = Modifier.fillMaxWidth().height(Spacing.D60),
        shape = RoundedCornerShape(50)) {
        Text(stringResource(R.string.cli_revoke), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun ControlTab(paused: Boolean, onPaused: (Boolean) -> Unit, onRead: () -> Unit,
               onQuick: (String) -> Unit, onHomeBack: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    SectionLabel("Phone control")
    GroupCard {
        GroupRow("Pause control", "Off = control allowed", switch = {
            Switch(checked = paused, onCheckedChange = onPaused)
        })
        GroupRow("Background running", "Keep host alive",
            trailing = if (PipeKeepAlive.batteryExempt(ctx)) "Allowed" else "Allow",
            trailingColor = Tokens.Accent, divider = false, onClick = {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(Uri.parse("package:" + ctx.packageName)))
                }
            })
    }
    SectionLabel("Quick actions")
    GroupCard {
        GroupRow("Read screen", titleColor = Tokens.Accent, onClick = onRead)
        GroupRow("Go home", onClick = { onHomeBack(true) })
        GroupRow("Go back", onClick = { onHomeBack(false) })
        GroupRow("Open Settings", divider = false,
            onClick = { onQuick("Open Settings and show Display settings") })
    }
    Text(stringResource(R.string.sensitive_blocked), color = Tokens.Muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun BridgeTab(prefs: SharedPreferences, session: SessionState, savedChat: String,
              command: String, onCommand: (String) -> Unit, loading: Boolean,
              onLogin: () -> Unit, onSend: () -> Unit) {
    SectionLabel("Bridge · optional")
    GroupCard {
        GroupRow("Open Muse", when (session) {
            SessionState.LoggedIn -> "Muse session active"
            SessionState.LoginNeeded -> "Muse login needed"
            SessionState.Loading -> "Working…"
            SessionState.Unknown -> "Muse login bridge"
        }, trailing = "›", onClick = onLogin)
        GroupRow("Gemini API key", "Empty = Muse bridge", trailing = "Hidden", divider = false)
    }
    ApiCard(prefs)
    if (savedChat.isNotEmpty()) Text(savedChat, color = Tokens.Muted, style = MaterialTheme.typography.labelSmall)
    SectionLabel("Command")
    OutlinedTextField(command, onCommand,
        label = { Text(stringResource(R.string.command_label)) },
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(Spacing.D20))
    Button(onClick = onSend, enabled = !loading,
        modifier = Modifier.fillMaxWidth().height(Spacing.D60), shape = RoundedCornerShape(50)) {
        Text(if (loading) stringResource(R.string.working) else stringResource(R.string.send),
            style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun ActivityTab(state: UiState, onCopy: () -> Unit, onClear: () -> Unit, onRetry: () -> Unit) {
    SectionLabel("Activity")
    GroupCard {
        when (val s = state) {
            UiState.Loading -> GroupRow("Working…", divider = false)
            UiState.Empty -> GroupRow("No commands yet.", "Send a command or pair the CLI.",
                divider = false)
            UiState.Offline -> GroupRow("Offline", "Check connection.", divider = false)
            UiState.PermissionDenied -> GroupRow("Accessibility is off",
                "Enable it to control the phone.", divider = false)
            is UiState.Error -> GroupRow("Something failed", "Tap to retry.",
                divider = false, onClick = onRetry)
            is UiState.Ready -> Column(Modifier.padding(vertical = Spacing.D12),
                verticalArrangement = Arrangement.spacedBy(Spacing.D12)) {
                s.log.take(50).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Tokens.Text) }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.D12)) {
        OutlinedButton(onClick = onCopy, modifier = Modifier.weight(1f).height(Spacing.D56),
            shape = RoundedCornerShape(50)) { Text(stringResource(R.string.copy_log)) }
        OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f).height(Spacing.D56),
            shape = RoundedCornerShape(50)) { Text(stringResource(R.string.clear_log)) }
    }
}
