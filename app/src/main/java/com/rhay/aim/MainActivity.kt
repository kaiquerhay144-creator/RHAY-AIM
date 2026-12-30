package com.rhay.aim

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.view.Gravity

class MainActivity : Activity() {
    private val captureRequest = 410
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
            setBackgroundColor(Color.rgb(12, 14, 20))
        }
        val title = TextView(this).apply {
            text = "RHAY AIM"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Assistente visual de treino • 8 Ball Pool"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 28)
        }
        val start = Button(this).apply {
            text = "ATIVAR GUIA FLUTUANTE"
            setOnClickListener { requestOverlayAndCapture() }
        }
        val stop = Button(this).apply {
            text = "PARAR GUIA"
            setOnClickListener { stopService(Intent(this@MainActivity, AimOverlayService::class.java)) }
        }
        val note = TextView(this).apply {
            text = "Esta primeira versão exibe uma linha-guia ajustável sobre a tela. Ela não lê memória do jogo, não realiza tacadas e ainda não reconhece automaticamente as bolas."
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(0, 28, 0, 0)
        }
        root.addView(title); root.addView(subtitle); root.addView(start); root.addView(stop); root.addView(note)
        setContentView(root)
    }

    private fun requestOverlayAndCapture() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
    }

    @Deprecated("Legacy result API retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, AimOverlayService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("data", data)
            }
            startForegroundService(service)
        }
    }
}
