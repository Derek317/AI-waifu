package dev.aichan.companion

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.LogSeverity
import com.k2fsa.sherpa.onnx.VersionInfo
import dev.aichan.companion.core.secret.KeyStore
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What a JVM test cannot show. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun bothNativeLibrariesLoadInOneProcess() {
        assertTrue(VersionInfo.version.isNotEmpty())
        Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
    }

    @Test
    fun secretsAreEncryptedAndReadableOnlyUnderTheirOwnName() {
        val store = KeyStore(context)
        val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
        try {
            store.put("test", "not-a-real-key")
            assertEquals("not-a-real-key", KeyStore(context).get("test"))
            val stored = prefs.getString("test", null)!!
            assertFalse(stored.contains("not-a-real-key"))

            prefs.edit().putString("test-moved", stored).putString("test-broken", "AAAA").commit()
            assertNull(store.get("test-moved"))
            assertNull(store.get("test-broken"))
            store.remove("test")
            assertNull(store.get("test"))
        } finally {
            listOf("test", "test-moved", "test-broken").forEach(store::remove)
        }
    }

    @Test
    fun lastLineAndCharacterAreRestored() {
        val before = CompanionBus.snapshot.value
        try {
            CompanionBus.update(characterId = "test", state = CompanionState.THINKING, lastLine = "你好")
            CompanionBus.init(context)
            val restored = CompanionBus.snapshot.value
            assertEquals("test", restored.characterId)
            assertEquals("你好", restored.lastLine)
            assertEquals(CompanionState.IDLE, restored.state)
        } finally {
            CompanionBus.update(before.characterId, before.state, before.lastLine)
        }
    }
}
