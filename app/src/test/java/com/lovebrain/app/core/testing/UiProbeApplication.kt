package com.lovebrain.app.core.testing

import android.app.Application

/** Robolectric 空 Application，避免同一 JVM 多测试类重复触发 LoveBrainApp.startKoin */
class UiProbeApplication : Application()
