package com.lovebrain.app.service

import android.content.Intent
import com.lovebrain.app.core.testing.UiProbeApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class CopyCaptureServiceDiagnosticsLifecycleTest {

    private lateinit var controller: ServiceController<CopyCaptureService>
    private lateinit var service: CopyCaptureService

    @Before
    fun setUp() {
        controller = Robolectric.buildService(CopyCaptureService::class.java).create()
        service = controller.get()
    }

    @After
    fun tearDown() {
        controller.destroy()
    }

    @Test
    fun `diagnostic worker scope is recreated after unbind`() {
        appendDiag("FIRST")
        val first = requireNotNull(diagScope())
        assertTrue(first.isActive)

        service.onUnbind(Intent())
        assertFalse(first.isActive)

        appendDiag("SECOND")
        val second = requireNotNull(diagScope())
        assertTrue(second.isActive)
        assertNotSame(first, second)
    }

    private fun appendDiag(line: String) {
        CopyCaptureService::class.java.getDeclaredMethod("appendDiag", String::class.java).apply {
            isAccessible = true
        }.invoke(service, line)
    }

    private fun diagScope(): CoroutineScope? =
        CopyCaptureService::class.java.getDeclaredField("diagScope").run {
            isAccessible = true
            get(service) as? CoroutineScope
        }
}
