package com.google.android.material.color

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Replaces colour resources at run time. The library's public way in, ColorResourcesOverride, also
 * lays a Material 3 theme over the activity, which must not happen here. The step that only
 * replaces the colours is package-private, hence this file's package.
 */
object ColorLoader {
    @RequiresApi(Build.VERSION_CODES.R)
    fun replace(context: Context, colors: Map<Int, Int>): Boolean =
        ResourcesLoaderUtils.addResourcesLoaderToContext(context, colors)
}
