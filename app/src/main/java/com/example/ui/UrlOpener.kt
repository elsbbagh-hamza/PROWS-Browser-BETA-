package com.example.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.security.InputSanitizer

object UrlOpener {
    fun openSafely(context: Context, rawUrl: String) {
        val safeUrl = InputSanitizer.sanitizeWebUrl(rawUrl)
        if (safeUrl == null) {
            Toast.makeText(context, "Blocked unsafe or invalid link.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No browser app found to open this link.", Toast.LENGTH_SHORT).show()
        }
    }
}
