package com.nuvora.app

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Full-screen call alert over the lock screen. Chats stay hidden until the phone is unlocked. */
class IncomingCallActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        val title = TextView(this).apply {
            text = "Incoming NUVORA call"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 96)
        }
        val answer = Button(this).apply {
            text = "Unlock and answer"
            setOnClickListener { answer() }
        }
        val ignore = Button(this).apply {
            text = "Ignore"
            setOnClickListener { stopRinging(); finish() }
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.rgb(7, 11, 36))
                setPadding(64, 64, 64, 64)
                addView(title)
                addView(answer)
                addView(ignore)
            },
        )
        window.decorView.postDelayed({ finish() }, 45000)
    }

    private fun stopRinging() {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(2)
    }

    private fun open() {
        stopRinging()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun answer() {
        val guard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= 26 && guard.isKeyguardLocked) {
            guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { open() }
            })
        } else {
            open()
        }
    }
}
