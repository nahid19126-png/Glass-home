package com.example.data

import android.content.Context
import com.example.model.AppItem
import com.example.model.ResolvedMiniApp

object MiniAppResolver {

    const val MINI_APP_PACKAGE_PREFIX = "com.glasshome.miniapp."

    fun resolve(@Suppress("UNUSED_PARAMETER") context: Context, item: AppItem): ResolvedMiniApp? {
        item.miniAppType?.let { directType ->
            return ResolvedMiniApp(
                type = directType,
                title = item.label,
                initialUrl = item.initialUrl ?: directType.defaultUrl
            )
        }
        return null
    }
}
