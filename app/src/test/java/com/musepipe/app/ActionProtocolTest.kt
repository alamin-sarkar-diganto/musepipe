
package com.musepipe.app
import org.junit.Assert.*
import org.junit.Test
class ActionProtocolTest{
@Test fun tap(){assertEquals(PipeAction.Tap("Settings"),ActionProtocol.parse("{\"action\":\"tap\",\"text\":\"Settings\"}"))}
@Test fun swipe(){assertEquals(PipeAction.Swipe(500f,800f,500f,300f),ActionProtocol.parse("x {\"action\":\"swipe\",\"x1\":500,\"y1\":800,\"x2\":500,\"y2\":300} y"))}
@Test fun ignore(){assertNull(ActionProtocol.parse("IGNORE"))}}
