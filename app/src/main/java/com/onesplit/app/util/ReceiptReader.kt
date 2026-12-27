package com.onesplit.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.onesplit.app.domain.OcrWord
import com.onesplit.app.domain.ReceiptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads text with the model bundled in the app. The photo never leaves the phone. */
object ReceiptReader {
    /** The printed lines, top to bottom. Throws [IOException] if the picture cannot be opened. */
    suspend fun read(context: Context, uri: Uri): List<String> {
        val bitmap = withContext(Dispatchers.IO) { load(context, uri) }
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = suspendCancellableCoroutine { continuation ->
                client.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { continuation.resume(it) }
                    .addOnFailureListener { continuation.resumeWithException(it) }
            }
            return ReceiptParser.rows(text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.boundingBox?.let { OcrWord(line.text, it.left, it.top, it.right, it.bottom) }
            })
        } finally {
            client.close()
        }
    }

    /** At most about 2500 px on the long side: plenty for print, and safe on a 50 MP photo. */
    private fun load(context: Context, uri: Uri): Bitmap {
        fun open() = context.contentResolver.openInputStream(uri) ?: throw IOException("cannot open $uri")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2500) sample *= 2
        val bitmap = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IOException("not an image: $uri")
        val degrees = open().use { ExifInterface(it).rotationDegrees }
        if (degrees == 0) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    }
}
