
package com.musepipe.app
sealed interface PipeAction{data class Tap(val text:String):PipeAction;data class TapAt(val x:Float,val y:Float):PipeAction
data class Swipe(val x1:Float,val y1:Float,val x2:Float,val y2:Float):PipeAction
data class Type(val text:String):PipeAction;data class Open(val pkg:String):PipeAction
data object ReadScreen:PipeAction;data object Back:PipeAction;data object Home:PipeAction;data object Done:PipeAction}
object ActionProtocol{
fun prompt(command:String,screen:String):String="[MusePipe] Command: $command\nScreen:\n$screen\nReply ONLY one JSON action: {\"action\":\"tap\",\"text\":\"Settings\"} or tap_at x y (0-1000), swipe x1 y1 x2 y2, type text, open package, read, back, home, done. No other text."
fun parse(raw:String):PipeAction?{val s=raw.substringAfter("{","").substringBeforeLast("}","");if(s.isBlank())return null
fun str(k:String)=Regex("\"$k\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(s)?.groupValues?.get(1)?.replace("\\\"","\"")?.replace("\\\\","\\")
fun num(k:String)=Regex("\"$k\"\\s*:\\s*(-?[0-9.]+)").find(s)?.groupValues?.get(1)?.toFloatOrNull()
return when(str("action")){"tap"->str("text")?.let{PipeAction.Tap(it)}
"tap_at"->PipeAction.TapAt(num("x")?:return null,num("y")?:return null)
"swipe"->PipeAction.Swipe(num("x1")?:return null,num("y1")?:return null,num("x2")?:return null,num("y2")?:return null)
"type"->str("text")?.let{PipeAction.Type(it)};"open"->str("package")?.let{PipeAction.Open(it)}
"read"->PipeAction.ReadScreen;"back"->PipeAction.Back;"home"->PipeAction.Home;"done"->PipeAction.Done;else->null}}}
