package com.sricottlyu.packingimages.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.sricottlyu.packingimages.data.PdfSystemActions

/**
 * 面向不支持系统 Photo Picker 的旧版/无 GMS 国产系统的免权限相册多选兜底契约。
 */
private class LegacyGalleryMultipleImagesContract : ActivityResultContract<Unit, List<Uri>>() {
    override fun createIntent(context: Context, input: Unit): Intent {
        return Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != Activity.RESULT_OK || intent == null) return emptyList()
        val result = mutableListOf<Uri>()
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { result.add(it) }
            }
        } else {
            intent.data?.let { result.add(it) }
        }
        return result
    }
}

/**
 * 记住并返回一个“一键唤起相册多选”的回调：
 * - 优先使用系统 Photo Picker 并开启 `setOrderedSelection(true)` 保留点选顺序；
 * - 若设备无系统 Photo Picker，则自动降级走 `ACTION_GET_CONTENT` 免权限调起原生相册。
 */
@Composable
fun rememberOrderedPhotoPickerLauncher(
    onPhotosPicked: (List<String>) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val currentCallback = rememberUpdatedState(onPhotosPicked)

    val modernLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            PdfSystemActions.tryPersistPhotoReadPermissions(context, uris)
            currentCallback.value(uris.map { it.toString() })
        }
    }

    val legacyLauncher = rememberLauncherForActivityResult(
        contract = LegacyGalleryMultipleImagesContract()
    ) { uris ->
        if (uris.isNotEmpty()) {
            PdfSystemActions.tryPersistPhotoReadPermissions(context, uris)
            currentCallback.value(uris.map { it.toString() })
        }
    }

    return {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
            modernLauncher.launch(
                PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    .setOrderedSelection(true)
                    .build()
            )
        } else {
            legacyLauncher.launch(Unit)
        }
    }
}
