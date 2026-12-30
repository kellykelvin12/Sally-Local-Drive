package com.example.localbackups
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest

class PlaybackTest {
    @Test fun identity()=runBlocking {
        val data="local movie".toByteArray()
        val digest=MessageDigest.getInstance("SHA-256").digest(data).hex()
        val key=digest+"."+digest
        assertTrue(sameBytes(data.inputStream(),data.size.toLong(),key))
        assertFalse(sameBytes("other movie".byteInputStream(),data.size.toLong(),key))
        assertFalse(sameBytes(data.inputStream(),55,key))
        assertTrue(sameBytes(data.inputStream(),data.size.toLong(),digest.take(24)+"-old.mp4"))
    }
}
