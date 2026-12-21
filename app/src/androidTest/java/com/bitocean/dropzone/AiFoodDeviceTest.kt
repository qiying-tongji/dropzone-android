// 在真实主界面/真实资料库验证首轮与复用、切页和后台；只输出脱敏计数，不输出个人正文。
package com.bitocean.dropzone

import android.view.WindowManager
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.bitocean.dropzone.ai.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test

class AiFoodDeviceTest {
    @Test fun foodQuestionThroughExistingUiAndRealLibrary() = runBlocking {
        val args=InstrumentationRegistry.getArguments()
        Assume.assumeTrue("仅用户明确授权的真机执行",args.getString("aiFood")=="true")
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        fun report(text:String)=instrumentation.sendStatus(2,android.os.Bundle().apply { putString("stream",text+"\n") })
        val app=ApplicationProvider.getApplicationContext<DropZoneApplication>()
        val feature=app.container.ai
        check(feature.runtime.present(ModelKind.Embedding) && feature.runtime.present(ModelKind.Generation))
        val enabled=feature.enabled
        feature.foreground {
            try {
                if(!enabled)feature.setEnabled(true)
                report("AI_FOOD_COVERAGE before=${feature.index.coverage()}")
                var activity:MainActivity?=null
                withTimeout(30_000) {
                    while(activity==null) {
                        instrumentation.runOnMainSync { activity=ActivityLifecycleMonitorRegistry.getInstance()
                            .getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().firstOrNull() }
                        if(activity==null)delay(300)
                    }
                }
                val screen=checkNotNull(activity)
                try {
                    withTimeout(30_000) { while(app.container.conversationTask.state.value.restoring)delay(100) }
                    val rounds=if(args.getString("aiRepeat")=="true")2 else 1
                    repeat(rounds) { round ->
                        val start=System.nanoTime()
                        val beforeCalls=AiDiagnostics.snapshot().map { it.call }.toSet()
                        instrumentation.runOnMainSync {
                            screen.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            screen.agentChat();screen.agentModel.draft("我吃过的美食");screen.agentModel.send()
                        }
                        report("AI_FOOD_SETUP round=${round+1} query_submitted")
                        val seen=mutableSetOf<AgentProgress>()
                        var final:AgentConversationState?=null
                        var switched=false
                        withTimeout(180_000) {
                            while(final==null) {
                                val state=app.container.conversationTask.state.value
                                state.progress.filter { seen.add(it) }.forEach { report("AI_FOOD_PROGRESS round=${round+1} step=${it.step} count=${it.count}") }
                                if(!state.running)final=state
                                if(round==0 && !switched && state.running && seen.any { it.step==AgentStep.Found } && args.getString("aiBackground")=="true") {
                                    switched=true
                                    instrumentation.runOnMainSync { screen.traditionalSearch() }
                                    assertTrue(app.container.conversationTask.state.value.running)
                                    instrumentation.uiAutomation.executeShellCommand("input keyevent 3").close()
                                    delay(5000)
                                    val background=app.container.conversationTask.state.value
                                    report("AI_FOOD_BACKGROUND running=${background.running}")
                                    assertTrue(background.running || background.lines.lastOrNull()?.user==false)
                                    if(args.getString("aiBackgroundUntilDone")!="true") {
                                        instrumentation.uiAutomation.executeShellCommand("am start --activity-single-top -n com.bitocean.dropzone/.MainActivity --ez open_assistant true").use {
                                            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                                        }
                                    }
                                }
                                if(final==null)delay(300)
                            }
                        }
                        val state=checkNotNull(final)
                        if(switched && args.getString("aiBackgroundUntilDone")=="true") {
                            report("AI_FOOD_BACKGROUND completedWhileHidden=true")
                            instrumentation.uiAutomation.executeShellCommand("am start --activity-single-top -n com.bitocean.dropzone/.MainActivity --ez open_assistant true").use {
                                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                            }
                        }
                        val checkpoint=app.container.agentSessions.get(checkNotNull(state.id)).checkpoint
                        val last=state.lines.lastOrNull { !it.user }
                        val visionCalls=AiDiagnostics.snapshot().count { it.stage=="vision.generate" && it.outcome=="开始" && it.call !in beforeCalls }
                        report("AI_FOOD_RESULT round=${round+1} status=${checkpoint.status} stop=${checkpoint.stop} counters=${checkpoint.counters} failure=${checkpoint.failure} answerChars=${last?.text?.length} sources=${last?.sources?.size} candidates=${last?.candidates?.size} visionCalls=$visionCalls elapsedMs=${(System.nanoTime()-start)/1_000_000}")
                        assertTrue(seen.any { it.step==AgentStep.Searching })
                        assertTrue("不能把失败当作验收通过",checkpoint.status in setOf(AgentStatus.Completed,AgentStatus.WaitingUser))
                        assertTrue(app.container.conversations.valid(last?.dependencies.orEmpty()))
                        assertTrue((last?.candidates?.size ?: 0)<=3)
                        if(round>0)assertEquals("相同资料再次查询不应重复调用VLM",0,visionCalls)
                    }
                    report("AI_FOOD_COVERAGE after=${feature.index.coverage()}")
                    val descriptions=feature.index.descriptions()
                    val photo=feature.memories.snapshot().items.firstOrNull { it.kind=="photo" && it.id in descriptions }
                    if(photo!=null) {
                        instrumentation.runOnMainSync { screen.detail(photo.id,back={screen.agentChat()}) }
                        withTimeout(20_000) { while(screen.detailModel.state.value.loading)delay(100) }
                        assertTrue(screen.detailModel.state.value.details?.aiDescription?.isNotBlank()==true)
                        report("AI_FOOD_DETAIL descriptionVisible=true")
                        instrumentation.runOnMainSync { screen.agentChat() }
                    }
                } finally { instrumentation.runOnMainSync { screen.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
            } finally { if(!enabled)feature.setEnabled(false) }
        }
    }
}
