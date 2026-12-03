package cc.bw3h.twinink.util

import java.util.UUID
import kotlin.random.Random

object RoomCodes {
    /** Alphabet without 0/O/1/I/L to keep codes easy to read aloud. */
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val VALID = Regex("^[$ALPHABET]{4,8}$")

    fun generate(length: Int = 6, random: Random = Random.Default): String =
        buildString(length) {
            repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }

    fun normalize(raw: String): String = raw.trim().uppercase()

    fun isValid(code: String): Boolean = VALID.matches(normalize(code))
}

fun newId(): String = UUID.randomUUID().toString()
