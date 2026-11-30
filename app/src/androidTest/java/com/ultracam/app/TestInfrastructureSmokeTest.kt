package com.ultracam.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 共享测试基础设施冒烟测试（API 34 模拟器）。
 *
 * 验证 AndroidJUnit4 runner、AndroidX test core 与 coroutines-test 在 app 的
 * androidTest 源集中可用，且被测应用包名正确。
 */
@RunWith(AndroidJUnit4::class)
class TestInfrastructureSmokeTest {

    @Test
    fun applicationContextIsAvailableAndPackageMatches() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        assertNotNull(context)
        assertEquals("com.ultracam.app", context.packageName)
    }
}
