package com.pictotop.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pictotop.data.EmptyAlbumDiagnostics

enum class MediaPermissionState {
    GRANTED_FULL,
    GRANTED_PARTIAL,
    DENIED
}

internal const val SUPPORTED_IMAGE_FORMATS_TEXT = "JPG / PNG / GIF / WebP / HEIC"

internal data class EmptyAlbumHelpContent(
    val leadNotice: String?,
    val checklist: List<String>
)

internal fun buildEmptyAlbumSubtitle(
    permissionState: MediaPermissionState,
    diagnostics: EmptyAlbumDiagnostics
): String? {
    return when (permissionState) {
        MediaPermissionState.DENIED -> null
        MediaPermissionState.GRANTED_PARTIAL ->
            "目前僅授予「部分相片」權限，此目錄照片可能尚未授權顯示"
        MediaPermissionState.GRANTED_FULL -> {
            if (diagnostics.nonImageFileCount > 0) {
                val nonImg = diagnostics.nonImageFileCount
                val videos = diagnostics.videoFileCount
                when {
                    videos == nonImg -> "內含 ${videos} 個影片檔，不支援影片格式"
                    videos > 0 -> "內含 ${nonImg} 個非圖片檔案（含 ${videos} 個影片）"
                    else -> "內含 ${nonImg} 個非圖片檔案，不支援此格式"
                }
            } else {
                null
            }
        }
    }
}

internal fun buildEmptyAlbumHelpContent(
    permissionState: MediaPermissionState,
    diagnostics: EmptyAlbumDiagnostics
): EmptyAlbumHelpContent {
    val notices = mutableListOf<String>()
    if (diagnostics.nonImageFileCount > 0) {
        val nonImg = diagnostics.nonImageFileCount
        val videos = diagnostics.videoFileCount
        val fileDesc = when {
            videos == nonImg -> "${videos} 個影片檔"
            videos > 0 -> "${nonImg} 個非圖片檔案（含 ${videos} 個影片）"
            else -> "${nonImg} 個非圖片檔案"
        }
        notices.add("此資料夾內有 $fileDesc。")
    }
    if (permissionState == MediaPermissionState.GRANTED_PARTIAL) {
        notices.add("目前僅授予部分相片權限，建議開啟完整權限。")
    }

    val checklist = listOf(
        "僅支援圖片（$SUPPORTED_IMAGE_FORMATS_TEXT），不含影片",
        "照片需位於手機內部空間（暫不支援 SD 卡）",
        "已開啟相片讀取權限",
        "剛新增照片可點右上角重新整理"
    )

    return EmptyAlbumHelpContent(
        leadNotice = notices.takeIf { it.isNotEmpty() }?.joinToString("\n"),
        checklist = checklist
    )
}

@Composable
fun EmptyAlbumView(
    albumPath: String,
    permissionState: MediaPermissionState,
    diagnostics: EmptyAlbumDiagnostics = EmptyAlbumDiagnostics(),
    onRequestPermission: () -> Unit,
    onOpenFileManager: () -> Unit
) {
    var showHelpDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(90.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        if (permissionState == MediaPermissionState.DENIED) {
            Text(
                text = "尚未授予相簿讀取權限",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "若此相簿已有照片（如重裝前留下的圖片），需要媒體讀取權限才能載入顯示。\n若不授權，您仍可加入新圖片。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )

            Spacer(modifier = Modifier.height(28.dp))

            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("授予相片讀取權限", fontWeight = FontWeight.Medium)
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onOpenFileManager,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("從外部加入新梗圖", fontWeight = FontWeight.Medium)
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "支援格式：$SUPPORTED_IMAGE_FORMATS_TEXT（不含影片）",
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else {
            val subtitle = buildEmptyAlbumSubtitle(permissionState, diagnostics)

            Text(
                text = "$albumPath 尚無圖片",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            if (subtitle != null) {
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
            }

            if (permissionState == MediaPermissionState.GRANTED_PARTIAL) {
                Spacer(modifier = Modifier.height(20.dp))

                OutlinedButton(
                    onClick = onRequestPermission,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("授予完整相片權限", fontWeight = FontWeight.Medium)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            TextButton(onClick = { showHelpDialog = true }) {
                Text(
                    text = "看不到照片？查看說明",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    if (showHelpDialog) {
        val helpContent = buildEmptyAlbumHelpContent(permissionState, diagnostics)
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            title = {
                Text(
                    text = "看不到照片？",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column {
                    if (helpContent.leadNotice != null) {
                        Text(
                            text = helpContent.leadNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 20.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    Text(
                        text = "請檢查以下項目：",
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 20.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        helpContent.checklist.forEach { item ->
                            BulletListItem(item)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHelpDialog = false }) {
                    Text("知道了", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
