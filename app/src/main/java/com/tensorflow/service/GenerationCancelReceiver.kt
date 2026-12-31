package com.tensorflow.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tensorflow.engine.GenEngine

/** Handles the Cancel action on the generation foreground notification. */
class GenerationCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GenEngine.cancel()
    }
}
