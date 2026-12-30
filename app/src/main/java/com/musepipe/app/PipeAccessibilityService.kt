
package com.musepipe.app
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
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
PipeAction.Notifications->performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS).toString()}}catch(e:RuntimeException){"Error: ${e.message}"}}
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
private fun typeText(text:String):String{val n=findFocused()?:return "No focused field"
val b=Bundle();b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
return if(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b))"Typed" else "Type failed"}
private fun findFocused():AccessibilityNodeInfo?{fun walk(n:AccessibilityNodeInfo?):AccessibilityNodeInfo?{if(n==null)return null
if(n.isFocused&&n.isEditable)return n;for(i in 0 until n.childCount){val r=walk(n.getChild(i));if(r!=null)return r};return null};return walk(rootInActiveWindow)}
private fun openApp(pkg:String):String{val i=packageManager.getLaunchIntentForPackage(pkg)?:return "App not found: $pkg"
i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);return "Opened $pkg"}}
