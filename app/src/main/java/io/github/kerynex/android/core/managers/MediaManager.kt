package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.MediaApi
import io.github.kerynex.android.core.MediaFileData
import io.github.kerynex.android.local.LocalDataStore
import com.shared.v1.MediaPurpose
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaManager @Inject constructor(
    private val mediaApi: MediaApi,
    private val localDataStore: LocalDataStore
) {
    fun getCachedMediaUrl(fileId: String): String? =
        localDataStore.getMediaFile(fileId)?.publicUrl?.takeIf { it.isNotBlank() && !it.contains("?") }

    suspend fun getMediaUrl(fileId: String): String = getDownloadUrl(fileId)

    suspend fun getDownloadUrl(fileId: String): String = mediaApi.getDownloadUrl(fileId)

    suspend fun downloadFile(fileId: String, size: Long, openOutput: () -> OutputStream) =
        mediaApi.downloadFile(fileId, size, openOutput)

    suspend fun uploadFile(
        data: ByteArray,
        fileName: String,
        contentType: String,
        purpose: MediaPurpose
    ): MediaFileData =
        uploadStream({ data.inputStream() }, fileName, contentType, data.size.toLong(), purpose)

    suspend fun uploadStream(
        openInput: () -> InputStream,
        fileName: String,
        contentType: String,
        size: Long,
        purpose: MediaPurpose
    ): MediaFileData =
        mediaApi.directUpload(openInput, fileName, contentType, size, purpose)
            .also { localDataStore.upsertMediaFile(it) }
}
