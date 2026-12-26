package com.sa4c.sarex

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

class TerminalActivity : Activity(), TerminalSessionClient, TerminalViewClient {
    private lateinit var view: TerminalView
    private lateinit var session: TerminalSession

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        view = TerminalView(this, null)
        view.setTerminalViewClient(this)
        view.setTextSize((14 * resources.displayMetrics.scaledDensity).toInt())
        view.isFocusableInTouchMode = true
        view.fitsSystemWindows = true
        val env = arrayOf("TERM=xterm-256color", "HOME=${filesDir.path}", "TMPDIR=${cacheDir.path}",
            "PATH=/system/bin:/system/xbin", "ANDROID_ROOT=/system", "ANDROID_DATA=/data")
        session = TerminalSession("/system/bin/sh", filesDir.path, arrayOf("sh"), env, 3000, this)
        view.attachSession(session)
        setContentView(view)
        view.requestFocus()
    }

    override fun onDestroy() { session.finishIfRunning(); super.onDestroy() }

    private val clipboard get() = getSystemService(ClipboardManager::class.java)

    override fun onTextChanged(changedSession: TerminalSession) = view.onScreenUpdated()
    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onSessionFinished(finishedSession: TerminalSession) = finish()
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) =
        clipboard.setPrimaryClip(ClipData.newPlainText("terminal", text))
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.let { view.mEmulator?.paste(it.toString()) }
    }
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}
    override fun getTerminalCursorStyle(): Int? = null

    override fun onScale(scale: Float) = 1.0f
    override fun onSingleTapUp(e: MotionEvent) {
        view.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(view, 0)
    }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = false
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() {}

    override fun hasLogLevelDebug() = false
    override fun hasLogLevelVerbose() = false
    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}
