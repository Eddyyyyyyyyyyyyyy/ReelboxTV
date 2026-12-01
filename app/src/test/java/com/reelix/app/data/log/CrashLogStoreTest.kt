package com.reelix.app.data.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashLogStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `崩溃报告包含版本、线程、异常和 cause 堆栈`() {
        val store = CrashLogStore(tempFolder.newFolder("crashes"))
        val cause = IllegalStateException("root cause boom")
        val error = RuntimeException("outer failure", cause)

        val file = store.record(
            threadName = "main",
            throwable = error,
            versionName = "0.3.72",
            versionCode = 96,
            deviceInfo = "Xiaomi TV (Android 11 / SDK 30)",
            nowMs = 1_700_000_000_000L,
        )

        val text = file.readText()
        assertTrue(text.contains("0.3.72 (96)"))
        assertTrue(text.contains("Xiaomi TV"))
        assertTrue(text.contains("main"))
        assertTrue(text.contains("outer failure"))
        assertTrue(text.contains("root cause boom"))
    }

    @Test
    fun `超过保留上限时只保留最新的 5 份并按时间倒序返回`() {
        val store = CrashLogStore(tempFolder.newFolder("crashes"), maxFiles = 5)

        for (i in 1..7) {
            store.record(
                threadName = "worker-$i",
                throwable = RuntimeException("crash-$i"),
                versionName = "0.3.72",
                versionCode = 96,
                deviceInfo = "TV",
                nowMs = 1_700_000_000_000L + i * 1_000L,
            )
        }

        val entries = store.listEntries()
        assertEquals(5, entries.size)
        assertTrue(entries[0].content.contains("crash-7"))
        assertTrue(entries[4].content.contains("crash-3"))
    }

    @Test
    fun `清空后崩溃列表为空`() {
        val store = CrashLogStore(tempFolder.newFolder("crashes"))
        store.record(
            threadName = "main",
            throwable = RuntimeException("boom"),
            versionName = "0.3.72",
            versionCode = 96,
            deviceInfo = "TV",
            nowMs = 1_700_000_000_000L,
        )
        assertEquals(1, store.listEntries().size)

        store.clearAll()
        assertEquals(0, store.listEntries().size)
    }
}
