package com.musepipe.app
import android.content.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.provider.Settings
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface UiState{data object Loading:UiState;data object Empty:UiState
data class Ready(val log:List<String>):UiState;data class Error(val msg:String):UiState
data object Offline:UiState;data object PermissionDenied:UiState}
class PipeViewModel:ViewModel(){private val _s=MutableStateFlow<UiState>(UiState.Empty)
val state:StateFlow<UiState>=_s.asStateFlow();private val log=mutableListOf<String>()
fun add(m:String){log.add(0,m);_s.value=UiState.Ready(log.toList())}
fun loading(){_s.value=UiState.Loading};fun error(m:String){_s.value=UiState.Error(m)}
fun offline(){_s.value=UiState.Offline};fun denied(){_s.value=UiState.PermissionDenied}
fun retry(){_s.value=if(log.isEmpty())UiState.Empty else UiState.Ready(log.toList())}
fun clear(){log.clear();_s.value=UiState.Empty}
fun logText():String=log.reversed().joinToString("\n")}
class MainActivity:ComponentActivity(){override fun onCreate(b:Bundle?){super.onCreate(b)
Thread.setDefaultUncaughtExceptionHandler{_,e->getSharedPreferences("crash",MODE_PRIVATE).edit().putString("last",e.stackTraceToString()).apply()}
setContent{MusePipeTheme{AppScreen()}}}}
fun isOnline(c:Context):Boolean{val cm=c.getSystemService(ConnectivityManager::class.java)
val n=cm.activeNetwork?:return false;val caps=cm.getNetworkCapabilities(n)?:return false
return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)}
@Composable fun AppScreen(vm:PipeViewModel=viewModel()){
val ctx=LocalContext.current;val state by vm.state.collectAsStateWithLifecycle()
var command by remember{mutableStateOf("")};var showWeb by remember{mutableStateOf(false)}
var webRef by remember{mutableStateOf<WebView?>(null)}
var lastAction by remember{mutableStateOf("")}
var paused by remember{mutableStateOf(false)}
var pending by remember{mutableStateOf<PipeAction?>(null)}
val guard=remember{LoopGuard()}
val pauseCd=stringResource(R.string.pause_control);val scope=rememberCoroutineScope()
Scaffold{pad->Column(Modifier.padding(pad).padding(Spacing.Lg).fillMaxSize(),verticalArrangement=Arrangement.spacedBy(Spacing.Md)){
Text(stringResource(R.string.title),style=MaterialTheme.typography.headlineMedium)
Text(stringResource(R.string.subtitle),color=Tokens.Muted)
Text(stringResource(R.string.warning),color=Tokens.Muted,style=MaterialTheme.typography.bodyMedium)
AnimatedVisibility(showWeb){AndroidView(factory={c->WebView(c).apply{webRef=this
settings.javaScriptEnabled=true;settings.domStorageEnabled=true
webViewClient=WebViewClient();loadUrl("https://muse.ai/")}},modifier=Modifier.fillMaxWidth().height(Spacing.Touch*8))}
Row(horizontalArrangement=Arrangement.spacedBy(Spacing.Sm)){
Button(onClick={showWeb=!showWeb},modifier=Modifier.height(Spacing.Touch).semantics{role=Role.Button}){
Text(stringResource(R.string.login))}}
Row(horizontalArrangement=Arrangement.spacedBy(Spacing.Sm),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
Text(stringResource(R.string.pause_control),modifier=Modifier.weight(1f))
Switch(checked=paused,onCheckedChange={paused=it;vm.add(if(it)"Paused" else "Resumed")},
modifier=Modifier.semantics{contentDescription=pauseCd})}
Row(horizontalArrangement=Arrangement.spacedBy(Spacing.Sm)){
OutlinedButton(onClick={ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))},modifier=Modifier.height(Spacing.Touch)){Text(stringResource(R.string.accessibility))}
OutlinedButton(onClick={val s=PipeAccessibilityService.instance;if(s==null)vm.denied() else vm.add(s.readScreen().take(800))},modifier=Modifier.height(Spacing.Touch)){Text(stringResource(R.string.read_screen))}}
Row(horizontalArrangement=Arrangement.spacedBy(Spacing.Sm)){
AssistChip(onClick={command="Open Settings and show Display settings"},
label={Text(stringResource(R.string.quick_settings))},modifier=Modifier.height(Spacing.Touch))
AssistChip(onClick={command="Read the current screen and tell me what you see"},
label={Text(stringResource(R.string.quick_read))},modifier=Modifier.height(Spacing.Touch))}
Row(horizontalArrangement=Arrangement.spacedBy(Spacing.Sm)){
AssistChip(onClick={val svc=PipeAccessibilityService.instance
if(svc==null)vm.denied() else vm.add("Home -> "+svc.execute(PipeAction.Home))},
label={Text(stringResource(R.string.quick_home))},modifier=Modifier.height(Spacing.Touch))
AssistChip(onClick={val svc=PipeAccessibilityService.instance
if(svc==null)vm.denied() else vm.add("Back -> "+svc.execute(PipeAction.Back))},
label={Text(stringResource(R.string.quick_back))},modifier=Modifier.height(Spacing.Touch))}
OutlinedTextField(command,{command=it},label={Text(stringResource(R.string.command_hint))},modifier=Modifier.fillMaxWidth())
Button(onClick={if(!isOnline(ctx)){vm.offline();return@Button}
val svc=PipeAccessibilityService.instance;if(svc==null){vm.denied();return@Button}
guard.reset();vm.loading();val prompt=ActionProtocol.prompt(command,svc.readScreen())
val clip=ctx.getSystemService(ClipboardManager::class.java);clip.setPrimaryClip(ClipData(ClipDescription("musepipe",arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),ClipData.Item(prompt)))
showWeb=true;val js="(function(){var t=document.querySelector('textarea,[contenteditable=true]');if(!t)return 'no-composer';t.focus();document.execCommand('insertText',false,${org.json.JSONObject.quote(prompt)});return 'filled';})()"
webRef?.evaluateJavascript(js){r->vm.add("Prompt ready: $r. Press send in Muse, reply JSON auto-executes when detected.")}
},enabled=state !is UiState.Loading,modifier=Modifier.fillMaxWidth().height(Spacing.Touch).semantics{role=Role.Button}){
Text(stringResource(R.string.send))}
// Poll Muse reply JSON in WebView (fast pipeline: 700ms)
LaunchedEffect(showWeb){while(showWeb){kotlinx.coroutines.delay(700)
webRef?.evaluateJavascript("(function(){var els=[...document.querySelectorAll('p,div,span')];for(var i=els.length-1;i>=0;i--){var t=els[i].innerText||'';if(t.length<2000&&t.indexOf('\"action\"')>=0&&t.indexOf('[MusePipe]')<0)return t;}return '';})()"){r->
val raw=r?.trim('"')?.replace("\\\"","\"")?.replace("\\n","\n").orEmpty()
val plan=ActionProtocol.parsePlan(raw)
if(plan.isNotEmpty()&&raw!=lastAction){lastAction=raw;val svc=PipeAccessibilityService.instance
scope.launch{
if(paused){vm.add("Paused: plan not executed")}
else if(svc!=null){for(action in plan){
if(!guard.allow(action)){vm.add("Loop guard stopped plan");break}
if(SafetyGuard.needsConfirm(action)){pending=action;vm.add("Confirm needed: $action");break}
if(action is PipeAction.Wait)kotlinx.coroutines.delay(action.ms)
val res=svc.execute(action);vm.add("$action -> $res")
if(action==PipeAction.Done||res.startsWith("Blocked"))break
kotlinx.coroutines.delay(450)}}}}}}}
Row(horizontalArrangement=Arrangement.spacedBy(Spacing.Sm)){
OutlinedButton(onClick={val clip=ctx.getSystemService(ClipboardManager::class.java)
clip.setPrimaryClip(ClipData(ClipDescription("musepipe-log",arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)),ClipData.Item(vm.logText())))
vm.add("Log copied")},modifier=Modifier.height(Spacing.Touch)){Text(stringResource(R.string.copy_log))}
OutlinedButton(onClick={vm.clear()},modifier=Modifier.height(Spacing.Touch)){Text(stringResource(R.string.clear_log))}}
pending?.let{action->AlertDialog(onDismissRequest={pending=null},
title={Text(stringResource(R.string.confirm_title))},
text={Text(action.toString())},
confirmButton={Button(onClick={val svc=PipeAccessibilityService.instance
if(svc!=null)vm.add("$action -> "+svc.execute(action));pending=null}){Text(stringResource(R.string.confirm_run))}},
dismissButton={OutlinedButton(onClick={pending=null;vm.add("Cancelled: $action")}){Text(stringResource(R.string.confirm_cancel))}})}
when(val s=state){UiState.Loading->Row{ CircularProgressIndicator();Spacer(Modifier.width(Spacing.Sm));Text(stringResource(R.string.status_loading))}
UiState.Empty->Text(stringResource(R.string.empty),color=Tokens.Muted)
UiState.Offline->Text(stringResource(R.string.offline),color=Tokens.Error)
UiState.PermissionDenied->Text(stringResource(R.string.permission),color=Tokens.Error)
is UiState.Error->Column{Text(stringResource(R.string.status_error));Button(onClick={vm.retry()}){Text(stringResource(R.string.retry))}}
is UiState.Ready->LazyColumn{items(s.log,key={it.hashCode().toString()+s.log.indexOf(it)}){entry->Text(text=entry,style=MaterialTheme.typography.bodyMedium)}}}
}}}
@Preview(showBackground=true)@Composable fun PreviewApp(){MusePipeTheme{Text(stringResource(R.string.title))}}
