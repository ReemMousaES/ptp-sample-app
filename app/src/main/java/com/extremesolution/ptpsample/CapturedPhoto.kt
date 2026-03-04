package com.extremesolution.ptpsample

data class CapturedPhoto(
    val id: String,
    val filename: String?,
    val thumbnail: android.graphics.Bitmap?,
    val fullImage: android.graphics.Bitmap?,
    val timestamp: Long = System.currentTimeMillis()
)
