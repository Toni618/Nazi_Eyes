package io.toni618.nazieyes

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class ChatMessage(
    val id: String,
    val sender: String,
    val room: String,
    val body: String,
    val time: Long,
    val outgoing: Boolean
)

internal data class NewsItem(val title: String, val summary: String, val url: String, val published: String)

private class LocalCipher {
    private val alias = "eye_mesh_local_db_v1"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(alias)) return ks.getKey(alias, null) as SecretKey
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    fun decrypt(value: String): String {
        val all = Base64.decode(value, Base64.NO_WRAP)
        require(all.size > 12) { "Invalid encrypted message" }
        val iv = all.copyOfRange(0, 12)
        val encrypted = all.copyOfRange(12, all.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }
}

internal class MessageStore(context: Context) : SQLiteOpenHelper(context, "eye_mesh.db", null, 1) {
    private val cipher = LocalCipher()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE messages (id TEXT PRIMARY KEY, sender TEXT NOT NULL, room TEXT NOT NULL, body TEXT NOT NULL, created_at INTEGER NOT NULL, outgoing INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX messages_room_time ON messages(room, created_at)")
        db.execSQL("CREATE TABLE news (url TEXT PRIMARY KEY, title TEXT NOT NULL, summary TEXT NOT NULL, published TEXT NOT NULL, cached_at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized fun saveMessage(message: ChatMessage) {
        val values = ContentValues().apply {
            put("id", message.id)
            put("sender", message.sender)
            put("room", message.room)
            put("body", cipher.encrypt(message.body))
            put("created_at", message.time)
            put("outgoing", if (message.outgoing) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("messages", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    @Synchronized fun hasMessage(id: String): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM messages WHERE id=? LIMIT 1", arrayOf(id)).use { return it.moveToFirst() }
    }

    @Synchronized fun messages(room: String, limit: Int = 150): List<ChatMessage> {
        val result = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT id,sender,room,body,created_at,outgoing FROM messages WHERE room=? ORDER BY created_at DESC LIMIT ?",
            arrayOf(room, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val body = runCatching { cipher.decrypt(cursor.getString(3)) }.getOrElse { "[پیام رمزگذاری‌شده؛ کلید محلی در دسترس نیست]" }
                result.add(ChatMessage(cursor.getString(0), cursor.getString(1), cursor.getString(2), body, cursor.getLong(4), cursor.getInt(5) == 1))
            }
        }
        return result.asReversed()
    }

    @Synchronized fun saveNews(items: List<NewsItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { item ->
                val values = ContentValues().apply {
                    put("url", item.url)
                    put("title", item.title)
                    put("summary", item.summary)
                    put("published", item.published)
                    put("cached_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict("news", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.execSQL("DELETE FROM news WHERE url NOT IN (SELECT url FROM news ORDER BY cached_at DESC LIMIT 60)")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized fun news(): List<NewsItem> {
        val result = mutableListOf<NewsItem>()
        readableDatabase.rawQuery("SELECT title,summary,url,published FROM news ORDER BY cached_at DESC LIMIT 60", null).use { cursor ->
            while (cursor.moveToNext()) result.add(NewsItem(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3)))
        }
        return result
    }
}
