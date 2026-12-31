
package com.musepipe.app
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.net.Uri
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
class PipeAccessibilityService:AccessibilityService(){
companion object{var instance:PipeAccessibilityService?=null}
override fun onServiceConnected(){instance=this}
override fun onDestroy(){if(instance===this)instance=null;super.onDestroy()}
override fun onInterrupt(){}
override fun onAccessibilityEvent(event:AccessibilityEvent?){}
fun currentPackage():String=rootInActiveWindow?.packageName?.toString().orEmpty()
fun isBlocked():Boolean=SafetyGuard.isBlockedPackage(currentPackage())
fun readScreen():String{if(isBlocked())return "[blocked sensitive app]"
val out=StringBuilder();fun walk(n:AccessibilityNodeInfo?,d:Int){if(n==null||d>12||out.length>6000)return
val t=n.text?.toString()?.trim().orEmpty();val cd=n.contentDescription?.toString()?.trim().orEmpty()
if(t.isNotEmpty()||cd.isNotEmpty()){val r=Rect();n.getBoundsInScreen(r);out.append(t.ifEmpty{cd}).append(" @").append(r.centerX()).append(",").append(r.centerY()).append("\n")}
for(i in 0 until n.childCount)walk(n.getChild(i),d+1)};walk(rootInActiveWindow,0);return out.toString()}
fun execute(a:PipeAction):String{if(isBlocked())return "Blocked: sensitive app"
return try{when(a){is PipeAction.Tap->tapText(a.text);is PipeAction.TapAt->gesture(a.x,a.y,a.x,a.y,80)
is PipeAction.Swipe->gesture(a.x1,a.y1,a.x2,a.y2,350);is PipeAction.Type->typeText(a.text)
is PipeAction.Open->openApp(a.pkg);PipeAction.ReadScreen->readScreen()
PipeAction.Back->performGlobalAction(GLOBAL_ACTION_BACK).toString()
PipeAction.Home->performGlobalAction(GLOBAL_ACTION_HOME).toString();PipeAction.Done->"done"
is PipeAction.LongPress->longPressText(a.text);PipeAction.ScrollDown->gesture(500f,750f,500f,300f,350)
PipeAction.ScrollUp->gesture(500f,300f,500f,750f,350);is PipeAction.Wait->"wait ${a.ms}"
PipeAction.Recents->performGlobalAction(GLOBAL_ACTION_RECENTS).toString()
PipeAction.Notifications->performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS).toString()
is PipeAction.Find->findText(a.text);is PipeAction.WaitFor->waitFor(a.text,a.ms)
PipeAction.ClearText->clearText();PipeAction.PressEnter->pressEnter()
is PipeAction.OpenUrl->openUrl(a.url);is PipeAction.TapDesc->tapDesc(a.text)}}catch(e:RuntimeException){"Error: ${e.message}"}}
private fun find(text:String):AccessibilityNodeInfo?{fun walk(n:AccessibilityNodeInfo?):AccessibilityNodeInfo?{if(n==null)return null
if(n.text?.toString()?.contains(text,true)==true||n.contentDescription?.toString()?.contains(text,true)==true)return n
for(i in 0 until n.childCount){val r=walk(n.getChild(i));if(r!=null)return r};return null};return walk(rootInActiveWindow)}
private fun tapText(text:String):String{val n=find(text)?:return "Not found: $text";var cur:AccessibilityNodeInfo?=n
while(cur!=null){if(cur.isClickable&&cur.performAction(AccessibilityNodeInfo.ACTION_CLICK))return "Tapped $text";cur=cur.parent}
val r=Rect();n.getBoundsInScreen(r);val dm=resources.displayMetrics
return gesture(r.centerX()*1000f/dm.widthPixels,r.centerY()*1000f/dm.heightPixels,r.centerX()*1000f/dm.widthPixels,r.centerY()*1000f/dm.heightPixels,80)}
private fun longPressText(text:String):String{val n=find(text)?:return "Not found: $text";var cur:AccessibilityNodeInfo?=n
while(cur!=null){if(cur.isLongClickable&&cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))return "Long-pressed $text";cur=cur.parent}
val r=Rect();n.getBoundsInScreen(r);val dm=resources.displayMetrics
return gesture(r.centerX()*1000f/dm.widthPixels,r.centerY()*1000f/dm.heightPixels,r.centerX()*1000f/dm.widthPixels,r.centerY()*1000f/dm.heightPixels,650)}
private fun gesture(x1:Float,y1:Float,x2:Float,y2:Float,dur:Long):String{val dm=resources.displayMetrics
val p=Path();p.moveTo(x1/1000f*dm.widthPixels,y1/1000f*dm.heightPixels);p.lineTo(x2/1000f*dm.widthPixels,y2/1000f*dm.heightPixels)
val g=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p,0,dur)).build()
return if(dispatchGesture(g,null,null))"Gesture sent" else "Gesture failed"}
private fun allNodes():List<AccessibilityNodeInfo>{val out=mutableListOf<AccessibilityNodeInfo>()
fun walk(n:AccessibilityNodeInfo?,d:Int){if(n==null||d>14)return;out.add(n);for(i in 0 until n.childCount)walk(n.getChild(i),d+1)}
walk(rootInActiveWindow,0);return out}
private fun editableCandidates(): List<AccessibilityNodeInfo> = allNodes().filter{n->
n.isEditable||n.className?.toString()?.contains("EditText",true)==true||
(n.isFocusable&&(n.contentDescription?.toString()?.contains("message",true)==true||n.hintText?.toString()?.contains("message",true)==true))}
private fun findEditable():AccessibilityNodeInfo?{val c=editableCandidates()
return c.firstOrNull{it.isFocused}?:c.firstOrNull{it.isEditable}?:c.firstOrNull()}
private fun activateField(n:AccessibilityNodeInfo):AccessibilityNodeInfo{
var cur:AccessibilityNodeInfo?=n
while(cur!=null){cur.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
if(cur.isClickable)cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);cur=cur.parent}
Thread.sleep(450)
// Re-find after keyboard/focus change: node may be stale or a new editable appears.
return findEditable()?:n}
private fun setNodeText(n:AccessibilityNodeInfo,text:String):Boolean{val b=Bundle()
b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b)}
private fun typeText(text:String):String{
var n=findEditable()?:return "No editable field found on screen"
n=activateField(n)
val existing=n.text?.toString().orEmpty()
val hint=n.hintText?.toString().orEmpty()
val base=if(existing.isBlank()||existing.equals(hint,true)||existing.equals("Message",true))"" else existing
val target=if(base.isEmpty()||base.endsWith(" "))base+text else "$base $text"
if(!setNodeText(n,target)){n=activateField(n);if(!setNodeText(n,target))return "Type failed: set-text rejected after focus+click"}
Thread.sleep(250);val now=findEditable()?.text?.toString().orEmpty()
return if(now.contains(text))"Typed: $text" else "Type failed: text not verified in field (field='$now')"}
private fun clearText():String{var n=findEditable()?:return "No editable field found on screen"
n=activateField(n);if(!setNodeText(n,""))return "Clear failed: set-text rejected"
Thread.sleep(200);val now=findEditable()?.text?.toString().orEmpty()
return if(now.isBlank()||now.equals("Message",true))"Cleared" else "Clear failed: field still '$now'"}
private fun pressEnter():String{val n=findEditable()?.let{activateField(it)}
if(n!=null&&android.os.Build.VERSION.SDK_INT>=30){
val ok=runCatching{n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)}.getOrDefault(false)
if(ok)return "Enter sent (IME)"}
// Fallback: newline via set-text (many chat apps treat as newline, not send - honest)
if(n!=null){val cur=n.text?.toString().orEmpty();if(setNodeText(n,cur+"\n"))return "Enter failed: IME unavailable, newline inserted instead"}
return "Enter failed: no editable field"}
private fun findText(text:String):String{val n=find(text)?:return "Not found: $text"
val r=Rect();n.getBoundsInScreen(r);return "Found: $text @${r.centerX()},${r.centerY()}"}
private fun waitFor(text:String,ms:Long):String{val end=System.currentTimeMillis()+ms
while(System.currentTimeMillis()<end){if(find(text)!=null)return "Found: $text";Thread.sleep(400)}
return if(find(text)!=null)"Found: $text" else "Timeout: '$text' not found in ${ms}ms"}
private fun tapDesc(text:String):String{val n=allNodes().firstOrNull{it.contentDescription?.toString()?.contains(text,true)==true}
?:return "Not found: desc $text";var cur:AccessibilityNodeInfo?=n
while(cur!=null){if(cur.isClickable&&cur.performAction(AccessibilityNodeInfo.ACTION_CLICK))return "Tapped desc $text";cur=cur.parent}
val r=Rect();n.getBoundsInScreen(r);val dm=resources.displayMetrics
return gesture(r.centerX()*1000f/dm.widthPixels,r.centerY()*1000f/dm.heightPixels,r.centerX()*1000f/dm.widthPixels,r.centerY()*1000f/dm.heightPixels,80)}
private fun openUrl(url:String):String{if(!url.startsWith("https://"))return "Error: only https urls"
val i=Intent(Intent.ACTION_VIEW,Uri.parse(url));i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
return runCatching{startActivity(i);"Opened url"}.getOrElse{"Error: ${it.message}"}}
private fun findFocused(): AccessibilityNodeInfo? = findEditable()?.takeIf{it.isFocused}
fun launchableApps():List<Pair<String,String>>{
val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
return packageManager.queryIntentActivities(intent,0)
.map{it.loadLabel(packageManager).toString() to it.activityInfo.packageName}
.distinctBy{it.second}.sortedBy{it.first.lowercase()}}
private fun openApp(name:String):String{
var pkg=name;var i=packageManager.getLaunchIntentForPackage(pkg)
if(i==null){val apps=launchableApps()
val match=apps.firstOrNull{it.first.equals(name,true)}?:apps.firstOrNull{it.first.contains(name,true)}
?:apps.firstOrNull{name.contains(it.first,true)}
if(match!=null){pkg=match.second;i=packageManager.getLaunchIntentForPackage(pkg)}}
if(i==null)return "App not found: $name (try apps command for exact package)"
i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);return "Opened $pkg"}}
