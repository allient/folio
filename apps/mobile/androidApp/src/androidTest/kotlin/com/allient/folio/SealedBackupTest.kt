package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The container around a protected backup. Few rounds are used here: the count is part of the file, not of the format. */
@RunWith(AndroidJUnit4::class)
class SealedBackupTest {
    private val key = SealedBackup.key("correct horse", rounds = 100)
    private val piece = 64 * 1024 + 16
    private val header = 61

    private fun seal(plain: ByteArray, key: SealedBackup.Key = this.key) = ByteArrayOutputStream().also { out -> SealedBackup.seal(out, key).use { it.write(plain) } }.toByteArray()
    private fun open(sealed: ByteArray, password: String = "correct horse") =
        SealedBackup.open(ByteArrayInputStream(sealed)) { salt, rounds -> SealedBackup.key(password, salt, rounds) }.use { it.readBytes() }
    private fun refuses(sealed: ByteArray, what: String) { try { open(sealed); fail("Opened: $what") } catch (_: UserInputException) {} }

    @Test fun whatIsSealedOpensAgainAtEverySize() {
        listOf(0, 1, 1000, 65_535, 65_536, 65_537, 3 * 65_536, 200_001).forEach { size ->
            val plain = Random(size).nextBytes(size)
            assertArrayEquals("$size bytes", plain, open(seal(plain)))
        }
    }

    @Test fun smallWritesAndReadsGiveTheSame() {
        val plain = Random(7).nextBytes(150_000)
        val sealed = ByteArrayOutputStream().also { out -> SealedBackup.seal(out, key).use { sink -> plain.toList().chunked(777).forEach { sink.write(it.toByteArray()) } } }.toByteArray()
        val back = ByteArrayOutputStream(); val buffer = ByteArray(313)
        SealedBackup.open(ByteArrayInputStream(sealed)) { _, _ -> key }.use { while (true) { val n = it.read(buffer); if (n < 0) break; back.write(buffer, 0, n) } }
        assertArrayEquals(plain, back.toByteArray())
    }

    @Test fun anotherPasswordIsToldFromDamage() {
        val sealed = seal(ByteArray(10))
        try { open(sealed, "wrong horse"); fail() } catch (_: SealedBackup.WrongPassword) {}
        try { SealedBackup.open(ByteArrayInputStream(sealed)) { _, _ -> null }; fail() } catch (_: SealedBackup.WrongPassword) {}
        val broken = sealed.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }
        try { open(broken); fail() } catch (error: UserInputException) { assertFalse(error is SealedBackup.WrongPassword) }
    }

    @Test fun nothingInTheFileCanBeChanged() {
        val sealed = seal(Random(1).nextBytes(500))
        for (at in sealed.indices) refuses(sealed.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }.takeIf { SealedBackup.isSealed(it) } ?: continue, "byte $at changed")
    }

    @Test fun piecesCannotBeLeftOutMovedOrAdded() {
        val sealed = seal(Random(2).nextBytes(65_536 * 3 + 100))
        fun part(index: Int) = sealed.copyOfRange(header + index * piece, minOf(sealed.size, header + (index + 1) * piece))
        val head = sealed.copyOf(header)
        refuses(head + part(0) + part(1) + part(2), "the last piece left out")
        refuses(head + part(0) + part(2) + part(3), "a piece left out")
        refuses(head + part(1) + part(0) + part(2) + part(3), "two pieces swapped")
        refuses(sealed + part(3), "a piece added")
        refuses(sealed.copyOf(sealed.size - 1), "cut by one byte"); refuses(head, "only the header"); refuses(sealed.copyOf(30), "half a header")
        assertArrayEquals(sealed, head + part(0) + part(1) + part(2) + part(3))
    }

    @Test fun everyFileIsDifferentEvenForTheSameContent() {
        val a = seal(ByteArray(100)); val b = seal(ByteArray(100))
        assertFalse(a.copyOfRange(header, a.size).contentEquals(b.copyOfRange(header, b.size)))
    }

    @Test fun aFileThatIsNotSealedComesThroughUntouched() {
        listOf(ByteArray(0), byteArrayOf(1, 2, 3), "PK and more than eight bytes".toByteArray()).forEach { assertArrayEquals(it, open(it)) }
    }

    @Test fun ourOwnKeyMakingMatchesTheStandardAndThePlatform() {
        // The published PBKDF2-HMAC-SHA256 test value for "password", "salt", 4096 rounds.
        assertEquals("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            SealedBackup.pbkdf2("password".toByteArray(), "salt".toByteArray(), 4096).joinToString("") { "%02x".format(it) })
        val salt = ByteArray(16) { it.toByte() }
        assertArrayEquals(SealedBackup.key("contraseña 密码", salt, 1000).master, SealedBackup.pbkdf2("contraseña 密码".toByteArray(), salt, 1000))
    }

    @Test fun theLockComesBackAfterAMinuteAway() {
        AppLock.unlock()
        AppLock.returned(enabled = true, leftAt = 1_000, now = 1_000 + AppLock.GRACE_MS); assertFalse(AppLock.locked)
        AppLock.returned(enabled = false, leftAt = 1_000, now = 10_000_000); assertFalse(AppLock.locked)
        AppLock.returned(enabled = true, leftAt = 1_000, now = 1_001 + AppLock.GRACE_MS); assertTrue(AppLock.locked)
        AppLock.unlock(); assertFalse(AppLock.locked)
    }
}
