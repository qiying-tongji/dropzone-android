// 在同一 DropZone 中逐项诊断真模型；显式指定，合成数据，无业务库清理或独立探针 App。
package com.bitocean.dropzone

import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.bitocean.dropzone.ai.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assume
import org.json.JSONObject

class AiStageDiagnosticsTest {
    @Test fun stagedSyntheticProbe() = runBlocking {
        fun report(message: String) {
            InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply { putString("stream", message + "\n") })
        }
        val args=InstrumentationRegistry.getArguments()
        Assume.assumeTrue("显式选择本机诊断才执行",args.getString("aiProbe")=="true")
        val app=ApplicationProvider.getApplicationContext<DropZoneApplication>()
        // 部分厂商会冻结后台测试进程；在现有应用前台验证，避免把冻结误判为模型卡死。
        app.startActivity(android.content.Intent(app, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        val feature=app.container.ai
        val enabled=feature.enabled
        val artifacts=ModelArtifacts(File(app.filesDir,"local_models"))
        // 与实际业务共用模型及缓存；测试窗口临时暂停后台任务，最后恢复原开关。
        feature.setEnabled(false);feature.runtime.unload()
        val runtime=ModelRuntimeManager(artifacts,File(app.cacheDir,"local_models"),syntheticOutputObserver={ output ->
            // 此运行管理器只接收本测试生成的合成输入，原文只打印测试控制台，不写正式诊断。
            report("AI_PROBE_SYNTHETIC_OUTPUT "+output.text.take(5000))
            report("AI_PROBE_SYNTHETIC_TOOLS "+output.calls)
        })
        fun syntheticImage(): ByteArray {
            val bitmap=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888)
            return try {
                val canvas=Canvas(bitmap);canvas.drawColor(android.graphics.Color.WHITE)
                canvas.drawText("东京三天，京都两天",20f,120f,Paint().apply { color=android.graphics.Color.BLACK;textSize=48f })
                ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,85,it);it.toByteArray() }
            } finally { bitmap.recycle() }
        }
        var failures=0
        suspend fun stage(name:String,run:suspend ()->Unit) {
            val start=System.nanoTime()
            report("AI_PROBE_BEGIN $name")
            try { run();report("AI_PROBE_PASS $name ms="+(System.nanoTime()-start)/1_000_000) }
            catch(error:Exception) {
                failures++
                val failure=AiDiagnostics.failure(name,error)
                report("AI_PROBE_FAIL $name stage=${failure.stage} category=${failure.category} type=${failure.type} code=${failure.code}")
            }
        }
        val selected=args.getString("probeStage","all")
        suspend fun selected(name:String,run:suspend ()->Unit) { if(selected=="all" || selected==name)stage(name,run) }
        try {
            selected("embedding") { check(runtime.embed(text="task: search result | query: 日本旅行").size==768) }
            selected("image_embedding") { check(runtime.embed(image=syntheticImage()).size==768) }
            selected("text") { check(runtime.generate("请只回答一句中文问候。",outputTokens=32).text.isNotBlank()) }
            selected("json") {
                val output=runtime.generate("只输出JSON：{\"answer\":\"你好\",\"sources\":[\"synthetic-1\"]}。",outputTokens=128)
                report("AI_PROBE_SHAPE json "+AiDiagnostics.shape(output))
                val parsed=ModelJson.answer(output.text,mapOf("synthetic-1" to EvidenceRef("synthetic-1","v1")))
                check(parsed.text.isNotBlank() && parsed.sources==listOf(EvidenceRef("synthetic-1","v1")))
            }
            val context=AgentContext("请先搜索日本旅行资料",emptyList(),emptyList(),emptyList())
            val model=LiteRtAgentModel(runtime)
            selected("tool") { check(model.decide(context) is AgentDecision.Search) }
            selected("answer") {
                val evidence=AgentEvidence(EvidenceRef("synthetic-1","v1"),"东京三天，京都两天，共五天。","合成便签")
                val answer=model.compose(context.copy(evidence=listOf(evidence)))
                check(answer.text.isNotBlank() && answer.sources==listOf(evidence.ref))
            }
            selected("vision") {
                val image=syntheticImage()
                check(LiteRtVisionGateway(runtime).inspect(image,"读取图上的地点和天数。").description.isNotBlank())
            }
            selected("agent_loop") {
                // 真实决策模型搭配内存中的合成资料，验证检索后再次决策；不接触用户资料库。
                val evidence=AgentEvidence(EvidenceRef("synthetic-1","v1"),"东京三天，京都两天，共五天。","合成便签")
                val sessions=InMemoryAgentSessions()
                val scope=AgentScope(setOf(evidence.ref.id),"synthetic-v1")
                sessions.create("synthetic-probe","根据日本旅行资料给出五日行程",scope)
                var reads=0
                val source=object:AgentMemorySource {
                    override suspend fun search(query:AgentQuery,scope:AgentScope)=listOf(evidence)
                    override suspend fun read(ref:EvidenceRef,scope:AgentScope):AgentEvidence? {
                        reads++
                        return evidence.takeIf { it.ref==ref }
                    }
                    override suspend fun isCurrent(ref:EvidenceRef,scope:AgentScope)=ref==evidence.ref
                }
                val result=MemoryAgent(model,source,sessions).run("synthetic-probe")
                report("AI_PROBE_AGENT status=${result.status} stop=${result.stop} counters=${result.counters} failure=${result.failure}")
                check(result.status==AgentStatus.Completed) { "合成 Agent 未完成" }
                check(reads==1 && result.counters.compose==1 && result.answer?.sources==listOf(evidence.ref))
            }
        } finally {
            runtime.unload();feature.setEnabled(enabled)
            AiDiagnostics.snapshot().takeLast(100).forEach { report("AI_PROBE_EVENT $it") }
        }
        check(failures==0) { "$failures 个诊断阶段失败；请检查 AI_PROBE_FAIL，不得把测试结束视为模型通过" }
    }
}
