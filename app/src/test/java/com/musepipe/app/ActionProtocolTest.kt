
package com.musepipe.app
import org.junit.Assert.*
import org.junit.Test
class ActionProtocolTest{
@Test fun tap(){assertEquals(PipeAction.Tap("Settings"),ActionProtocol.parse("{\"action\":\"tap\",\"text\":\"Settings\"}"))}
@Test fun swipe(){assertEquals(PipeAction.Swipe(500f,800f,500f,300f),ActionProtocol.parse("x {\"action\":\"swipe\",\"x1\":500,\"y1\":800,\"x2\":500,\"y2\":300} y"))}
@Test fun plan(){val p=ActionProtocol.parsePlan("[{\"action\":\"open\",\"package\":\"com.android.settings\"},{\"action\":\"tap\",\"text\":\"Display\"},{\"action\":\"done\"}]")
assertEquals(listOf(PipeAction.Open("com.android.settings"),PipeAction.Tap("Display"),PipeAction.Done),p)}
@Test fun planCap(){val raw=(1..15).joinToString(",","[","]"){"{\"action\":\"back\"}"}
assertEquals(ActionProtocol.MAX_PLAN_STEPS,ActionProtocol.parsePlan(raw).size)}
@Test fun planEmpty(){assertTrue(ActionProtocol.parsePlan("no json here").isEmpty())}
@Test fun newActions(){assertEquals(PipeAction.LongPress("Chat"),ActionProtocol.parse("{\"action\":\"long_press\",\"text\":\"Chat\"}"))
assertEquals(PipeAction.ScrollDown,ActionProtocol.parse("{\"action\":\"scroll_down\"}"))
assertEquals(PipeAction.Wait(5000L),ActionProtocol.parse("{\"action\":\"wait\",\"ms\":99999}"))
assertEquals(PipeAction.Recents,ActionProtocol.parse("{\"action\":\"recents\"}"))}
@Test fun v054(){assertEquals(PipeAction.Find("Chats"),ActionProtocol.parse("{\"action\":\"find\",\"text\":\"Chats\"}"))
assertEquals(PipeAction.WaitFor("Chats",30000L),ActionProtocol.parse("{\"action\":\"wait_for\",\"text\":\"Chats\",\"ms\":99999}"))
assertEquals(PipeAction.ClearText,ActionProtocol.parse("{\"action\":\"clear_text\"}"))
assertEquals(PipeAction.PressEnter,ActionProtocol.parse("{\"action\":\"press_enter\"}"))
assertEquals(PipeAction.OpenUrl("https://example.com"),ActionProtocol.parse("{\"action\":\"open_url\",\"url\":\"https://example.com\"}"))
assertEquals(PipeAction.TapDesc("Send"),ActionProtocol.parse("{\"action\":\"tap_desc\",\"text\":\"Send\"}"))}
@Test fun ignore(){assertNull(ActionProtocol.parse("IGNORE"))}}
