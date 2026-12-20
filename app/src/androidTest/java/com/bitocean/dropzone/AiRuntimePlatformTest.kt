// 真模型测试必须由本机显式部署产物；只读合成资料，验证主 App 运行管理而非独立探针。
package com.bitocean.dropzone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bitocean.dropzone.ai.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiRuntimePlatformTest {
    @Test fun realModelsShareGenerationEngineSwapAndCancel()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val artifacts=ModelArtifacts(File(context.filesDir,"local_models"))
        Assume.assumeTrue("仅显式部署模型的本机模拟器执行；CI 不下载模型",
            artifacts.present(ModelKind.Embedding) && artifacts.present(ModelKind.Generation))
        Assume.assumeTrue("模型编译缓存所需空间不足，保留先前失败日志，不冒充真实模型验收通过",
            context.cacheDir.usableSpace >= ModelCatalog.generation.size + 512L*1024*1024)
        val feature=(context.applicationContext as DropZoneApplication).container.ai
        val wasEnabled=feature.enabled
        // 与后台共用缓存，暂停真实整理任务，避免测试复制数 GB 编译缓存并争用资源。
        feature.setEnabled(false); feature.runtime.unload()
        // 慢速 x86 模拟器使用更长的功能探针窗口，不冒充生产 90 秒预算已通过。
        val runtime=ModelRuntimeManager(artifacts,File(context.cacheDir,"local_models"),240_000)
        try {
            assertEquals(768,runtime.embed(text="task: search result | query: 日本旅行").size)
            val text=runtime.generate("请只回答一句简短的中文问候。",outputTokens=32)
            assertTrue(text.text.isNotBlank());assertTrue(text.calls.isEmpty())
            val bitmap=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888)
            val image=try {
                val canvas=Canvas(bitmap);canvas.drawColor(android.graphics.Color.WHITE)
                val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.BLACK;textSize=48f}
                canvas.drawText("东京三天，京都两天",20f,120f,paint)
                ByteArrayOutputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it);it.toByteArray()}
            } finally { bitmap.recycle() }
            val observation=LiteRtVisionGateway(runtime).inspect(image,"读出图上的地点和天数，不补充攻略。")
            assertTrue(observation.description.contains("东京") && observation.description.contains("京都"))
            val model=LiteRtAgentModel(runtime)
            val empty=AgentContext("请先搜索日本旅行资料",emptyList(),emptyList(),emptyList())
            assertTrue(model.decide(empty) is AgentDecision.Search)
            val evidence=AgentEvidence(EvidenceRef("synthetic-1","r1"),"朋友建议东京三天、京都两天，共五天。","fixture")
            val answer=model.compose(empty.copy(evidence=listOf(evidence)))
            assertTrue(answer.text.isNotBlank());assertEquals(listOf(evidence.ref),answer.sources)
            val task=async { runtime.generate("请详细写一篇至少一千字的旅行日记。",outputTokens=1024) }
            withTimeout(10_000){runtime.state.first{it.phase=="generating"}}
            delay(300)
            runtime.cancelGeneration()
            try { withTimeout(30_000){task.await()};fail("停止后不能发布迟到答案") }
            catch(timeout:TimeoutCancellationException){throw AssertionError("取消未及时结束",timeout)}
            catch(_:CancellationException){}
            assertEquals(768,runtime.embed(text="task: search result | query: 京都").size)
        } finally { runtime.unload(); feature.setEnabled(wasEnabled) }
    }
}
