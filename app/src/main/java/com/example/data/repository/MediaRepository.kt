package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.core.media.DeviceGalleryBridge
import com.example.data.local.MediaItemDao
import com.example.data.local.MediaItemEntity
import com.example.domain.model.MediaItemModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

interface MediaRepository {
    val allItems: Flow<List<MediaItemModel>>
    val latestItem: Flow<MediaItemModel?>
    suspend fun insertCapturedItem(entity: MediaItemEntity): Long
    suspend fun toggleFavorite(item: MediaItemModel)
    suspend fun deleteItem(item: MediaItemModel)
    suspend fun syncFromDeviceGallery(): Int = 0
}

class DefaultMediaRepository(
    private val context: Context,
    private val dao: MediaItemDao
) : MediaRepository {

    override val allItems: Flow<List<MediaItemModel>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override val latestItem: Flow<MediaItemModel?> =
        dao.observeLatest().map { it?.toDomain() }

    override suspend fun insertCapturedItem(entity: MediaItemEntity): Long =
        withContext(Dispatchers.IO) { dao.insert(entity) }

    override suspend fun toggleFavorite(item: MediaItemModel) =
        withContext(Dispatchers.IO) { dao.setFavorite(item.id, !item.isFavorite) }

    override suspend fun deleteItem(item: MediaItemModel) =
        withContext(Dispatchers.IO) {
            if (item.isOwnedByApp) {
                runCatching {
                    context.contentResolver.delete(Uri.parse(item.uriString), null, null)
                }
                item.motionClipUriString?.let { clipUri ->
                    runCatching {
                        context.contentResolver.delete(Uri.parse(clipUri), null, null)
                    }
                }
            }
            dao.deleteById(item.id)
        }

    override suspend fun syncFromDeviceGallery(): Int = withContext(Dispatchers.IO) {
        val existingUris = dao.observeAll().first().map { it.uriString }.toSet()
        DeviceGalleryBridge.syncAppOwnedMediaFromMediaStore(context, dao, existingUris)
    }
}
