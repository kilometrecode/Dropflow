package org.cdl.mobile

import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.WindowInsets
import android.widget.*
import java.net.URI

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val refresh = object : Runnable {
        override fun run() {
            if (status.text.toString() != Engine.status) status.text = Engine.status
            status.postDelayed(this, 750)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh.run()
    }

    override fun onPause() {
        status.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.decorView.windowInsetsController?.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        }
        val unit = (resources.displayMetrics.density * 8).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(unit*3, unit*4, unit*3, unit*4)
        }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(0xff193731.toInt())
            setPadding(0, unit, 0, unit)
            column.addView(this)
        }
        label(getString(R.string.app_name), 30f).setTypeface(null, Typeface.BOLD)
        label(Engine.description, 16f)
        val input = EditText(this).apply {
            id = android.R.id.edit
            hint = "https://…"
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_VARIATION_URI
            minLines = 5
            maxLines = 10
            if (intent.action == Intent.ACTION_SEND) setText(intent.getStringExtra(Intent.EXTRA_TEXT))
            column.addView(this)
        }
        fun button(title: String, action: () -> Unit) {
            column.addView(Button(this).apply {
                text = title
                isAllCaps = false
                setOnClickListener {
                    try {
                        action()
                    } catch (e: Exception) {
                        Toast.makeText(context, e.message ?: "Action failed", Toast.LENGTH_LONG).show()
                    }
                }
            })
        }
        button("Download") {
            val urls = input.text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            require(urls.isNotEmpty() && urls.size <= 100 && input.length() <= 32000 &&
                urls.all { line ->
                    val uri = runCatching { URI(line) }.getOrNull()
                    uri?.scheme == "https" && uri.host != null && uri.userInfo == null
                }) { "Enter 1–100 HTTPS links, one per line." }
            Engine.start(this, ArrayList(urls))
            if (status.text.toString() != Engine.status) status.text = Engine.status
        }
        button("Open Downloads") { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
        Engine.advanced?.invoke(this, column)
        status = label("", 15f).apply { setTextIsSelectable(true) }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xfff4f8f7.toInt())
            addView(column)
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val bounds = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    view.setPadding(bounds.left, bounds.top, bounds.right, bounds.bottom)
                    insets
                }
            }
        })
    }
}
