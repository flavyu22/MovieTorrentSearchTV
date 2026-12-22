package io.github.flavyu22.movietorrentsearchtv.model

import com.google.gson.annotations.SerializedName

/** The backup file. Every field can be missing: the file may have been edited by hand. */
data class LibraryBackup(
    @SerializedName("format") val format: String?,
    @SerializedName("version") val version: Int?,
    @SerializedName("created_at") val createdAt: Long?,
    @SerializedName("my_list") val myList: List<Movie?>?,
    @SerializedName("history") val history: List<Movie?>?,
    @SerializedName("progress") val progress: List<BackupProgress?>?,
    @SerializedName("searches") val searches: List<String?>?,
)

data class BackupProgress(
    @SerializedName("content_id") val contentId: Long?,
    @SerializedName("item") val itemKey: String?,
    @SerializedName("info_hash") val infoHash: String?,
    @SerializedName("file_id") val fileId: Int?,
    @SerializedName("file_name") val fileName: String?,
    @SerializedName("position_ms") val positionMs: Long?,
    @SerializedName("duration_ms") val durationMs: Long?,
    @SerializedName("finished") val finished: Boolean?,
    @SerializedName("updated_at") val updatedAt: Long?,
)
