package com.example.core.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max

object ImageCodec {

    fun uriToBitmap(context: Context, uri: Uri, maxDim: Int = 640): Bitmap? {
        return runCatching {
            val resolver = context.contentResolver
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val scale = max(1, max(boundsOpts.outWidth, boundsOpts.outHeight) / maxDim)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = scale }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull()
    }

    fun bitmapToCompressedJpeg(bitmap: Bitmap, maxBytes: Int = 85_000): ByteArray {
        val scaled = scaleDown(bitmap, 640)
        var quality = 82
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > maxBytes && quality >= 30)
        return bytes
    }

    fun bitmapToDataUri(bitmap: Bitmap, maxBytes: Int = 85_000): String {
        val bytes = bitmapToCompressedJpeg(bitmap, maxBytes)
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64"
    }

    fun dataUriToBitmap(dataUri: String): Bitmap? {
        if (dataUri.isBlank()) return null
        return runCatching {
            val b64 = dataUri.substringAfter("base64,", dataUri)
            val bytes = Base64.decode(b64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    fun bytesToBitmap(bytes: ByteArray): Bitmap? {
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    private fun scaleDown(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxEdge && h <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / max(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }
}
