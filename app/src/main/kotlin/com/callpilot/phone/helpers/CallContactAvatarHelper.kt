package com.callpilot.phone.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import org.fossify.commons.helpers.isQPlus
import com.callpilot.phone.R
import com.callpilot.phone.models.CallContact

class CallContactAvatarHelper(private val context: Context) {
    @SuppressLint("NewApi")
    fun getCallContactAvatar(callContact: CallContact?): Bitmap? {
        if (callContact?.photoUri.isNullOrEmpty()) return null
        val photoUri = Uri.parse(callContact.photoUri)
        val tmbSize = context.resources.getDimensionPixelSize(R.dimen.list_avatar_size).coerceAtLeast(1)
        val contentResolver = context.contentResolver

        val rawBitmap: Bitmap = try {
            if (isQPlus()) {
                try {
                    contentResolver.loadThumbnail(photoUri, Size(tmbSize, tmbSize), null)
                } catch (_: Exception) {
                    decodeSampledStream(contentResolver, photoUri, tmbSize)
                }
            } else {
                decodeSampledStream(contentResolver, photoUri, tmbSize)
            }
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            getCircularBitmap(rawBitmap)
        } finally {
            rawBitmap.recycle()
        }
    }

    private fun decodeSampledStream(
        contentResolver: android.content.ContentResolver,
        uri: Uri,
        targetSize: Int,
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetSize) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    fun getCircularBitmap(bitmap: Bitmap): Bitmap {
        val diameter = minOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        val output = Bitmap.createBitmap(diameter, diameter, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val left = (bitmap.width - diameter) / 2
        val top = (bitmap.height - diameter) / 2
        val srcRect = Rect(left, top, left + diameter, top + diameter)
        val dstRect = Rect(0, 0, diameter, diameter)
        val radius = diameter / 2f

        canvas.drawARGB(0, 0, 0, 0)
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint)
        return output
    }
}
