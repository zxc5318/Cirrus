package com.cloudy.android.storage

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.cloudy.android.model.Album
import com.cloudy.android.model.Artist
import com.cloudy.android.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class LocalMusicRepository(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun scan(): List<Track> = withContext(Dispatchers.IO) {
        val songs = mutableListOf<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.MIME_TYPE
        )
        try {
            // Do not filter IS_MUSIC: some downloads and OPUS files are not tagged as music.
            resolver.query(collection, columns, null, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
                val indices = columns.map(cursor::getColumnIndexOrThrow)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(indices[7]).orEmpty()
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    val mime = cursor.getString(indices[8]).orEmpty().lowercase(Locale.ROOT)
                    val format = when {
                        ext in FORMATS -> ext
                        else -> MIME_FORMATS[mime] ?: continue
                    }
                    val id = cursor.getLong(indices[0])
                    val albumId = cursor.getLong(indices[5])
                    val artwork = ContentUris.withAppendedId(ALBUM_ART, albumId).toString()
                    val artist = cursor.getString(indices[2]).orEmpty().takeUnless { it == "<unknown>" }.orEmpty()
                    songs += Track(
                        // MediaStore IDs live in a separate namespace from NetEase IDs.
                        id = -id - 1L,
                        title = cursor.getString(indices[1]).orEmpty().ifBlank { name.substringBeforeLast('.') },
                        artists = listOf(Artist(cursor.getLong(indices[3]), artist.ifBlank { "未知歌手" })),
                        album = Album(albumId, cursor.getString(indices[4]).orEmpty(), artwork, artist),
                        durationMs = cursor.getLong(indices[6]).coerceAtLeast(0),
                        coverUrl = artwork,
                        isLocal = true,
                        localUri = ContentUris.withAppendedId(collection, id).toString(),
                        qualityTag = format.uppercase(Locale.ROOT)
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permissions can be denied or revoked while a scan is in progress.
            songs.clear()
        } catch (_: IllegalArgumentException) {
            // A missing or unavailable MediaStore provider is an empty library.
        }
        songs.toList()
    }

    suspend fun scanLocalMusic(): List<Track> = scan()

    private companion object {
        val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")
        val FORMATS = setOf("mp3", "flac", "m4a", "wav", "ogg", "aac", "opus")
        val MIME_FORMATS = mapOf(
            "audio/mpeg" to "mp3", "audio/flac" to "flac", "audio/x-flac" to "flac",
            "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/wav" to "wav",
            "audio/x-wav" to "wav", "audio/ogg" to "ogg", "application/ogg" to "ogg",
            "audio/aac" to "aac", "audio/aac-adts" to "aac", "audio/opus" to "opus"
        )
    }
}
