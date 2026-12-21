// 模拟器端验证缓存重建后的真实图文编码、独立搜索布局及隐私页的用户入口。
package com.bitocean.dropzone

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bitocean.dropzone.ai.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiProductPlatformTest {
    private fun descendants(view: View): List<View> = listOf(view) +
        if(view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun noPlaceholderForUnillustratedStories() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val rows=android.widget.LinearLayout(activity)
                for(kind in listOf("event","journal")) {
                    activity.memoryRow(Memory(-21,kind,"周末","散步","","2026-12-21",
                        "","","ready",false,false,"",""),parent=rows)
                }
                assertTrue(descendants(rows).none { it is android.widget.ImageView })
                assertEquals(2,descendants(rows).filterIsInstance<TextView>().count { it.text=="周末" })
            }
        }
    }

    @Test fun journalWithoutPhotoStartsWithTitleAndBody() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val journal=Memory(-123,"journal","周末随笔","今天读完了一本书。","","2026-12-21",
                    "","","ready",false,false,"","")
                activity.detail(journal.id)
                activity.detailRenderer!!.invoke(DetailUiState(journal.id,
                    ItemDetails(journal,null,emptyList(),emptyList(),emptyList(),null,emptyList())))
                val views=descendants(activity.content)
                assertTrue(views.none { it is android.widget.ImageView })
                val text=views.filterIsInstance<TextView>().map { it.text.toString() }
                assertEquals(journal.title,text.first())
                assertTrue(text.indexOf(journal.body) in 1..2)
            }
        }
    }

    @Test fun agentComposerAndExactSearchAreSeparate() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.search()
                assertEquals("搜索",activity.screen)
                assertTrue(descendants(activity.content).filterIsInstance<EditText>().single().hint.contains("搜索照片"))
                assertNull(activity.agentRenderer)
                activity.agentChat()
                assertEquals(activity.getString(R.string.agent_title), activity.screen)
                val composer = descendants(activity.root).filterIsInstance<EditText>().single()
                assertFalse(composer.parent is ScrollView)
                assertSame(activity.root, (composer.parent as View).parent)
                activity.agentModel.draft("测试草稿")
                activity.agentRenderer?.invoke(activity.agentModel.state.value.copy(message="测试进度"))
                assertSame(composer, descendants(activity.root).filterIsInstance<EditText>().single())
                activity.traditionalSearch()
                assertEquals(activity.getString(R.string.agent_exact),activity.screen)
                assertNull(activity.agentRenderer)
                assertEquals("搜索",activity.screen)
                assertTrue(descendants(activity.content).filterIsInstance<EditText>().single().hint.contains("搜索照片"))
            }
        }
    }

    @Test fun privacyPageHasNoDeveloperCredentials() {
        ActivityScenario.launch(LocalModelsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val views = descendants(activity.window.decorView)
                assertTrue(views.filterIsInstance<EditText>().isEmpty())
                assertTrue(views.filterIsInstance<TextView>().any { it.text.toString().contains("隐私协议") })
            }
        }
    }

    @Test fun realTextAndImageEmbeddingRecreatesDeletedCache() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val feature = (context.applicationContext as DropZoneApplication).container.ai
        val artifacts = ModelArtifacts(File(context.filesDir,"local_models"))
        Assume.assumeTrue("需预先部署真实模型",artifacts.present(ModelKind.Embedding))
        Assume.assumeTrue("真实编码需要足够编译缓存空间",
            context.cacheDir.usableSpace >= ModelCatalog.embedding.size*2 + 512L*1024*1024)
        val wasEnabled = feature.enabled
        feature.setEnabled(false); feature.runtime.unload()
        val directory = File(context.cacheDir,"product-runtime-regression")
        directory.mkdirs()
        val runtime = ModelRuntimeManager(artifacts,directory)
        // 只删除此测试创建的空目录，模拟初始化后系统清缓存；不删除业务或模型文件。
        assertTrue(directory.delete())
        try {
            assertEquals(768,runtime.embed(text="task: search result | query: 日本旅行").size)
            val bitmap=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
            val image=try { ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,85,it);it.toByteArray() } }
                finally { bitmap.recycle() }
            assertEquals(768,runtime.embed(image=image).size)
            assertTrue(directory.isDirectory)
            assertNotEquals("error",runtime.state.value.phase)
        } finally { runtime.unload(); feature.setEnabled(wasEnabled) }
    }
}
