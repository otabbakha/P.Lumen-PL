package app.plumen

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.util.Log

object SelfTest {
    private fun t(name: String, f: () -> Any?) { Log.i("SELFTEST", name + ": " + runCatching { "ok " + f() }.getOrElse { "FAIL " + Log.getStackTraceString(it).take(700) }) }
    fun run(c: android.content.Context) = Thread {
        Thread.sleep(3000)
        t("mqtt") { runCatching { app.plumen.remote.openMqtt("ssl://127.0.0.1:1", app.plumen.remote.mqttOptions("x"), object : org.eclipse.paho.client.mqttv3.MqttCallback {
            override fun connectionLost(cause: Throwable?) {}
            override fun messageArrived(topic: String?, message: org.eclipse.paho.client.mqttv3.MqttMessage?) {}
            override fun deliveryComplete(token: org.eclipse.paho.client.mqttv3.IMqttDeliveryToken?) {}
        }) }.exceptionOrNull().toString() + " (expected: cannot connect)" }
        t("action") { Class.forName("app.plumen.widget." + "CommandAction").getDeclaredConstructor().newInstance() }
        t("car") {
            val m = androidx.car.app.model.MessageTemplate.Builder("Hello").setTitle("T").setHeaderAction(androidx.car.app.model.Action.BACK).build()
            val b = androidx.car.app.serialization.Bundleable.create(androidx.car.app.model.TemplateWrapper.wrap(m))
            ((b.get() as androidx.car.app.model.TemplateWrapper).template as androidx.car.app.model.MessageTemplate).message.toString()
        }
        t("crash report") { runCatching { check(false) { "line" } }.exceptionOrNull()!!.stackTraceToString().take(300) }
        t("backup") {
            val b = (c.applicationContext as PLumenApp).backup
            val f = android.net.Uri.fromFile(java.io.File(c.cacheDir, "test.plumen"))
            kotlinx.coroutines.runBlocking { "${b.write(f)} / ${b.peek(f)} / ${b.restore(f, false)}" }
        }
        for (w in listOf("SmallWidgetReceiver", "LargeWidgetReceiver")) t(w) {
            val h = AppWidgetHost(c, 7); val id = h.allocateAppWidgetId()
            AppWidgetManager.getInstance(c).bindAppWidgetIdIfAllowed(id, ComponentName(c, "app.plumen.widget.$w"))
        }
    }.start()
}
