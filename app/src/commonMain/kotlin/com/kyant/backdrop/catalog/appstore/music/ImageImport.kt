package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.runtime.Composable

/**
 * 选一张本地图片作为头像：复制到应用私有目录后回传绝对路径（M5/T7）。
 * 与 [rememberFontImport] 同一套 expect/actual 结构。
 */
@Composable
expect fun rememberImageImport(onImported: (path: String) -> Unit): () -> Unit
