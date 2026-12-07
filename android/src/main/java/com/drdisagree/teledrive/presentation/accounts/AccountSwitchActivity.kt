package com.drdisagree.teledrive.presentation.accounts

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.drdisagree.teledrive.core.accounts.AccountProfiles
import com.drdisagree.teledrive.presentation.MainActivity

/** Separate short-lived process permits a clean restart of the single-session DI graph. */
class AccountSwitchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = intent.getStringExtra(EXTRA_PROFILE)
        val previousPid = intent.getIntExtra(EXTRA_PID, -1)
        if (target == null || !AccountProfiles.validId(target) || previousPid <= 0 ||
            previousPid == Process.myPid()) {
            finish()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(ProgressBar(context))
            addView(TextView(context).apply { text = "Opening your account…"; gravity = Gravity.CENTER; setPadding(16, 24, 16, 0) })
        }
        setContentView(layout)
        // Registry was committed by the main process after stopping its services.
        // Never relaunch a different profile while the old process can still serve it.
        if (AccountProfiles(this).read().active != target) { finish(); return }
        Thread {
            val manager = getSystemService(ActivityManager::class.java)
            fun oldRunning() = manager.runningAppProcesses.orEmpty().any {
                it.pid == previousPid && it.uid == Process.myUid() && it.processName == packageName
            }
            if (oldRunning()) Process.killProcess(previousPid)
            repeat(40) {
                if (!oldRunning()) {
                    runOnUiThread {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        finishAndRemoveTask()
                    }
                    return@Thread
                }
                Thread.sleep(100)
            }
            runOnUiThread {
                (layout.getChildAt(1) as TextView).text = "Close and reopen TeleDrive to finish switching accounts."
            }
        }.start()
    }

    companion object {
        const val EXTRA_PROFILE = "target_profile"
        const val EXTRA_PID = "previous_pid"
    }
}
