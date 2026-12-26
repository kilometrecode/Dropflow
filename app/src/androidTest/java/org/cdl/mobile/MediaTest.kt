package org.cdl.mobile

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File

/** Run only in the isolated -PmediaTest application, using synthetic streams. */
class MediaTest : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            check(targetContext.packageName.endsWith(".mediatest"))
            verifyRecovery()
            if (!Python.isStarted()) Python.start(AndroidPlatform(targetContext))
            val work = targetContext.cacheDir
            for (name in listOf("video.ts", "audio.aac")) {
                context.assets.open(name).use { src ->
                    File(work, name).outputStream().use { src.copyTo(it) }
                }
            }
            val python = Python.getInstance()
            val env = python.getBuiltins().callAttr("dict")
            env.callAttr("__setitem__", "native_dir", targetContext.applicationInfo.nativeLibraryDir)
            env.callAttr("__setitem__", "work", work.path)
            val test = context.assets.open("verify.py").bufferedReader().use { it.readText() }
            python.getBuiltins().callAttr("exec", test, env)
            result.putString("verified", env.callAttr("__getitem__", "verified").toString())
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("error", error.stackTraceToString().take(4000))
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}
