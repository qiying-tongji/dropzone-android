// 合成硬件读数、虚拟时钟及微型文件验证保护逻辑，不加载真实设备模型。
package com.bitocean.dropzone.ai

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceAiPolicyTest {
    @get:Rule val temporary = TemporaryFolder()
    private val memory = DeviceMemory(8192, 2944, 300, false)

    @Test fun staticTierChecksArchitectureAndSystemLowRamFlag() {
        assertEquals(AiTier.Fields,DeviceAiPolicy.tier(8192,false,false))
        assertEquals(AiTier.Fields,DeviceAiPolicy.tier(8192,true,true))
        assertEquals(AiTier.Fields,DeviceAiPolicy.tier(3071,true,false))
        assertEquals(AiTier.Semantic,DeviceAiPolicy.tier(3072,true,false))
        assertEquals(AiTier.Semantic,DeviceAiPolicy.tier(6143,true,false))
        assertEquals(AiTier.Assistant,DeviceAiPolicy.tier(6144,true,false))
        assertTrue(AiTier.Semantic.supports(ModelKind.Embedding))
        assertFalse(AiTier.Semantic.supports(ModelKind.Generation))
    }

    @Test fun systemPressureOverridesFreeMemoryEvenForResidentModels() {
        for (kind in ModelKind.values()) {
            assertFalse(DeviceAiPolicy.allows(memory.copy(low=true),kind,true))
            assertFalse(DeviceAiPolicy.allows(memory.copy(thresholdMiB=2900),kind,true))
        }
    }

    @Test fun generationMayPauseWhileSmallEngineFits() {
        val reduced = memory.copy(availableMiB=1280)
        assertTrue(DeviceAiPolicy.allows(memory,ModelKind.Generation,false))
        assertFalse(DeviceAiPolicy.allows(reduced,ModelKind.Generation,false))
        assertTrue(DeviceAiPolicy.allows(reduced,ModelKind.Embedding,false))
        assertFalse(DeviceAiPolicy.allows(reduced.copy(availableMiB=1279),ModelKind.Embedding,false))
        assertTrue(DeviceAiPolicy.allows(reduced,ModelKind.Generation,true))
    }

    @Test fun idleTimerCanBeResetAndDoesNotInterruptAnActiveOperation() = runTest {
        val lock = Mutex()
        val timer = IdleModelRelease(this,lock)
        var closes = 0
        timer.arm(ModelKind.Generation) { closes++ }
        advanceTimeBy(59_000)
        timer.arm(ModelKind.Embedding) { closes++ }
        advanceTimeBy(119_999)
        assertEquals(0,closes)
        lock.lock()
        advanceTimeBy(5)
        assertEquals(0,closes)
        timer.cancel()
        lock.unlock()
        runCurrent()
        assertEquals(0,closes)
        timer.arm(ModelKind.Generation) { closes++ }
        advanceTimeBy(60_001)
        assertEquals(1,closes)
    }

    @Test fun runtimeDenialIsDiagnosedBeforeNativeLoadAndDoesNotDeleteWeights() {
        val dir = temporary.newFolder("weights")
        val file = File(dir,"sample").apply { writeText("abc") }
        val artifacts = ModelArtifacts(dir) { kind ->
            ModelArtifact(kind, file.name, 3L,"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad","test")
        }
        val runtime = ModelRuntimeManager(artifacts,temporary.root, memory={ memory.copy(low=true) })
        val error = assertThrows(AiStageException::class.java) { runBlocking { runtime.embed(text="示例") } }
        assertEquals(DeviceAiPolicy.TEMPORARY,error.failure.code)
        assertEquals("paused",runtime.state.value.phase)
        assertEquals("abc",file.readText())
        runBlocking { runtime.unload() }
        assertEquals("idle",runtime.state.value.phase)
    }
}
