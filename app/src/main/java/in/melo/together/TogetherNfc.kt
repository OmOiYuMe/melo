/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.together

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.nfc.cardemulation.HostApduService
import android.nfc.tech.Ndef
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tap to Listen: a room's link, passed phone to phone over NFC.
 *
 * Android has had no phone-to-phone NFC push since Android Beam went. So the host's phone becomes a
 * tag instead: while its Share sheet is open it answers as an NFC Forum Type 4 tag holding the
 * room's invite link ([TogetherTagService]). Any phone that touches it reads an ordinary link: with
 * Melo installed it opens the room (the invite intent filter), without it the server's invite page
 * opens in the browser. Outside that sheet the service answers nothing, so Melo never stands in for
 * a tag nobody asked for.
 */
object TogetherNfc {

    private val mutableSharing = MutableStateFlow<String?>(null)
    /** The link this phone hands to a tap right now, or null when it hands nothing. */
    val sharing: StateFlow<String?> = mutableSharing.asStateFlow()

    fun available(context: Context): Boolean = NfcAdapter.getDefaultAdapter(context) != null
    fun enabled(context: Context): Boolean = NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
    fun canEmulate(context: Context): Boolean =
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)

    /** Hands [url] to every tap while [activity] is in front; Melo answers taps before any other tag app. */
    fun startSharing(activity: Activity, url: String) {
        mutableSharing.value = url
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        runCatching {
            CardEmulation.getInstance(adapter).setPreferredService(activity, ComponentName(activity, TogetherTagService::class.java))
        }
    }

    fun stopSharing(activity: Activity) {
        mutableSharing.value = null
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        runCatching { CardEmulation.getInstance(adapter).unsetPreferredService(activity) }
    }

    /** The NDEF message for [url]: one URI record, which every phone knows how to open. */
    fun message(url: String): NdefMessage = NdefMessage(NdefRecord.createUri(url))

    /** Reads tags while [activity] is in front, handing each to [onTag] (off the main thread). */
    fun listen(activity: Activity, onTag: (Tag) -> Unit) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        runCatching { adapter.enableReaderMode(activity, { tag -> onTag(tag) }, flags, Bundle()) }
    }

    fun stopListening(activity: Activity) {
        runCatching { NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity) }
    }

    /** The room invite on a tag that was read, if it holds one. */
    fun readInvite(tag: Tag): RoomInvite? {
        val ndef = Ndef.get(tag) ?: return null
        return runCatching {
            ndef.connect()
            try {
                val message = ndef.ndefMessage ?: ndef.cachedNdefMessage ?: return@runCatching null
                message.records.firstNotNullOfOrNull { record -> record.toUri()?.toString()?.let(TogetherInvite::parse) }
            } finally {
                runCatching { ndef.close() }
            }
        }.getOrNull()
    }
}

/** Answers an NFC reader as a Type 4 tag holding the shared room link, while one is shared. */
class TogetherTagService : HostApduService() {
    private val tag = NdefTagEmulator()

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray =
        tag.process(commandApdu, TogetherNfc.sharing.value?.let { TogetherNfc.message(it).toByteArray() })

    override fun onDeactivated(reason: Int) = tag.reset()
}

/**
 * An NFC Forum Type 4 tag (mapping version 2.0) in software: the NDEF application, its capability
 * container and one read-only NDEF file. Readers walk it the same way every time: select the
 * application, select and read the capability container, select the NDEF file, read its length,
 * then read the message in chunks.
 */
class NdefTagEmulator {
    private enum class File { NONE, CC, NDEF }

    private var selectedApp = false
    private var file = File.NONE

    fun reset() {
        selectedApp = false
        file = File.NONE
    }

    /** The response to one command APDU, given the NDEF message currently shared (null: nothing is). */
    fun process(apdu: ByteArray, ndef: ByteArray?): ByteArray {
        if (apdu.size < 4) return SW_WRONG_LENGTH
        val ins = apdu[1].toInt() and 0xFF
        val p1 = apdu[2].toInt() and 0xFF
        val p2 = apdu[3].toInt() and 0xFF
        return when (ins) {
            INS_SELECT -> select(apdu, p1, ndef)
            INS_READ_BINARY -> read(apdu, (p1 shl 8) or p2, ndef)
            else -> SW_INS_NOT_SUPPORTED
        }
    }

    private fun select(apdu: ByteArray, p1: Int, ndef: ByteArray?): ByteArray {
        val length = apdu.getOrNull(4)?.toInt()?.and(0xFF) ?: return SW_WRONG_LENGTH
        if (apdu.size < 5 + length) return SW_WRONG_LENGTH
        val data = apdu.copyOfRange(5, 5 + length)
        return when (p1) {
            SELECT_BY_NAME -> if (data.contentEquals(NDEF_AID) && ndef != null) {
                selectedApp = true; file = File.NONE; SW_OK
            } else {
                reset(); SW_NOT_FOUND
            }
            SELECT_BY_ID -> when {
                !selectedApp -> SW_NOT_FOUND
                data.contentEquals(CC_FILE_ID) -> { file = File.CC; SW_OK }
                data.contentEquals(NDEF_FILE_ID) -> { file = File.NDEF; SW_OK }
                else -> SW_NOT_FOUND
            }
            else -> SW_NOT_FOUND
        }
    }

    private fun read(apdu: ByteArray, offset: Int, ndef: ByteArray?): ByteArray {
        val content = when (file) {
            File.CC -> CAPABILITY_CONTAINER
            File.NDEF -> {
                val message = ndef ?: return SW_NOT_FOUND
                byteArrayOf((message.size shr 8).toByte(), message.size.toByte()) + message
            }
            File.NONE -> return SW_NOT_FOUND
        }
        val wanted = apdu.getOrNull(4)?.toInt()?.and(0xFF)?.let { if (it == 0) 256 else it } ?: 256
        if (offset > content.size) return SW_WRONG_OFFSET
        val end = minOf(content.size, offset + wanted)
        return content.copyOfRange(offset, end) + SW_OK
    }

    companion object {
        private const val INS_SELECT = 0xA4
        private const val INS_READ_BINARY = 0xB0
        private const val SELECT_BY_NAME = 0x04
        private const val SELECT_BY_ID = 0x00
        val NDEF_AID = byteArrayOf(0xD2.toByte(), 0x76, 0x00, 0x00, 0x85.toByte(), 0x01, 0x01)
        private val CC_FILE_ID = byteArrayOf(0xE1.toByte(), 0x03)
        private val NDEF_FILE_ID = byteArrayOf(0xE1.toByte(), 0x04)
        /** The largest NDEF file this tag claims; a room link is a few dozen bytes. */
        const val MAX_NDEF_SIZE = 0x0400
        private val CAPABILITY_CONTAINER = byteArrayOf(
            0x00, 0x0F, // CC length
            0x20, // mapping version 2.0
            0x00, 0xFF.toByte(), // largest R-APDU data
            0x00, 0xFF.toByte(), // largest C-APDU data
            0x04, 0x06, // NDEF file control TLV
            0xE1.toByte(), 0x04, // its file id
            (MAX_NDEF_SIZE shr 8).toByte(), MAX_NDEF_SIZE.toByte(),
            0x00, // read freely
            0xFF.toByte(), // never written
        )
        val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
        val SW_NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        val SW_WRONG_LENGTH = byteArrayOf(0x67, 0x00)
        val SW_WRONG_OFFSET = byteArrayOf(0x6B, 0x00)
        val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D, 0x00)
    }
}
