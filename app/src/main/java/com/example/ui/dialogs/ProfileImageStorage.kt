package com.example.ui.dialogs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

internal fun saveUriToInternalStorage(context: Context, uri: Uri): File? {
    return try {
        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }

        val maxDim = 1000
        var scale = 1
        if (options.outWidth > maxDim || options.outHeight > maxDim) {
            scale = maxOf(options.outWidth / maxDim, options.outHeight / maxDim)
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = scale }
        var bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        if (orientation != 0) {
            val matrix = Matrix().apply { postRotate(orientation.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            bitmap = rotated
        }

        val file = File(context.filesDir, "profile_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bitmap.recycle()
        file
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

internal fun saveProcessedProfileImage(
    context: Context,
    sourcePath: String,
    zoom: Float,
    rotation: Float,
    panXFraction: Float,
    panYFraction: Float
): File? {
    return try {
        val orig = BitmapFactory.decodeFile(sourcePath) ?: return null

        val rotatedOrig = if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(orig, 0, 0, orig.width, orig.height, matrix, true)
            if (rotated != orig) orig.recycle()
            rotated
        } else {
            orig
        }

        val wR = rotatedOrig.width
        val hR = rotatedOrig.height
        val cropSize = (minOf(wR, hR) / zoom).toInt()
        val maxPanXImage = (wR - cropSize) / 2
        val maxPanYImage = (hR - cropSize) / 2

        val x = ((wR - cropSize) / 2 - panXFraction * maxPanXImage).toInt()
        val y = ((hR - cropSize) / 2 - panYFraction * maxPanYImage).toInt()
        val safeX = x.coerceIn(0, wR - cropSize)
        val safeY = y.coerceIn(0, hR - cropSize)

        val cropped = Bitmap.createBitmap(rotatedOrig, safeX, safeY, cropSize, cropSize)
        val destFile = File(context.filesDir, "profile_${System.currentTimeMillis()}.jpg")
        FileOutputStream(destFile).use { out ->
            cropped.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }

        if (cropped != rotatedOrig) cropped.recycle()
        rotatedOrig.recycle()
        destFile
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}
