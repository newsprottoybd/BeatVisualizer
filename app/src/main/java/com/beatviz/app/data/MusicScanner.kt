package com.beatviz.app.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** ডিভাইসের একটি মিউজিক ফাইল (MediaStore থেকে)। */
data class MusicItem(val uri: Uri, val title: String, val artist: String, val durationMs: Long, val fileName: String)

/** ডিভাইসের সব অডিও ফাইলের তালিকা — MediaStore থেকে সরাসরি, কোনো ফাইল পড়া/প্রসেসিং ছাড়াই (তাৎক্ষণিক)। */
object MusicScanner {
    fun scan(ctx: Context): List<MusicItem> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val out = ArrayList<MusicItem>()
        // সব ধরনের অডিও (MP3, M4A, WAV, FLAC, OGG…); শূন্য দৈর্ঘ্যের ফাইল বাদ
        ctx.contentResolver.query(
            collection, proj, "${MediaStore.Audio.Media.DURATION} > 0", null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            while (c.moveToNext()) {
                val artist = c.getString(iArtist)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: ""
                val name = c.getString(iName) ?: ""
                out += MusicItem(
                    ContentUris.withAppendedId(collection, c.getLong(iId)),
                    c.getString(iTitle)?.takeIf { it.isNotBlank() } ?: name,
                    artist, c.getLong(iDur), name,
                )
            }
        }
        return out
    }
}
