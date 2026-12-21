// 真实三话题/追问与静置滚动回归；日志仅记录状态和布尔断言，不输出私人回答。
package com.bitocean.dropzone
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.bitocean.dropzone.ai.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
class AiConversationDeviceTest {
 @Test fun topicsAndStableMessages()=runBlocking {
  Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("aiConversation")=="true")
  val inst=InstrumentationRegistry.getInstrumentation()
  fun report(value:String)=inst.sendStatus(2,android.os.Bundle().apply { putString("stream",value+"\n") })
  val app=ApplicationProvider.getApplicationContext<DropZoneApplication>();val feature=app.container.ai
  val enabled=feature.enabled
  feature.foreground {
   try {
    if(!enabled)feature.setEnabled(true)
    var activity:MainActivity?=null
    withTimeout(30_000) { while(activity==null) { inst.runOnMainSync { activity=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().firstOrNull() };delay(100) } }
    val screen=checkNotNull(activity)
    withTimeout(30_000) { while(app.container.conversationTask.state.value.restoring)delay(100) }
    var previousId:String?=null
    val questions=listOf("我吃过的美食","我上周有和朋友的合影吗","我有拍过小动物的照片吗","这些照片里有没有猫？")
    for((index,question) in questions.withIndex()) {
     val before=app.container.conversationTask.state.value.lines
     inst.runOnMainSync { screen.agentChat();screen.agentModel.draft(question);screen.agentModel.send() }
     withTimeout(180_000) { while(app.container.conversationTask.state.value.running)delay(300) }
     val state=app.container.conversationTask.state.value
     val id=checkNotNull(state.id);val session=app.container.agentSessions.get(id)
     if(index<3) { assertEquals(question,session.goal);assertNotEquals(previousId,id) }
     else { assertEquals(previousId,id);assertTrue(session.goal.contains("小动物"));assertTrue(session.goal.contains("有没有猫")) }
     val answer=state.lines.last()
     val oldTopicReply=index==2 && (answer.text.contains("我吃过的美食") || answer.text.contains("我上周有和朋友的合影"))
     report("CONVERSATION round=$index status=${session.checkpoint.status} stop=${session.checkpoint.stop} goalCorrect=true oldTopicReply=$oldTopicReply sources=${answer.sources.size}")
     assertFalse(oldTopicReply)
     assertTrue(session.checkpoint.status in setOf(AgentStatus.Completed,AgentStatus.WaitingUser))
     assertTrue(state.lines.any { !it.user })
     assertTrue(before.takeLast(10).all { old -> state.lines.any { it.key==old.key } })
     previousId=id
    }
    delay(700)
    var scroll:ScrollView?=null;var first:View?=null;var y=0;var size=0
    inst.runOnMainSync {
     val messages=screen.root.findViewWithTag<LinearLayout>("agent_messages")
     scroll=screen.content.parent as ScrollView;size=messages.childCount;first=messages.getChildAt(0)
     scroll!!.scrollTo(0,180);y=scroll!!.scrollY
     repeat(8) { screen.agentModel.revalidate();feature.changed() }
     screen.agentRenderer?.invoke(screen.agentModel.state.value.copy(checking=true))
    }
    delay(2000)
    inst.runOnMainSync {
     val messages=screen.root.findViewWithTag<LinearLayout>("agent_messages")
     assertEquals(size,messages.childCount);assertSame(first,messages.getChildAt(0))
     assertTrue(kotlin.math.abs(y-scroll!!.scrollY)<=2)
    }
    report("CONVERSATION_UI stableCards=true scrollStable=true answersRetained=true")
   } finally { if(!enabled)feature.setEnabled(false) }
  }
 }
}