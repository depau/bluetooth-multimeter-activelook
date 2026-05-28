package eu.depau.btdmm.protocol

import java.lang.Integer

object DmmParser {
    private val XOR_KEY = byteArrayOf(
        0x41.toByte(), 0x21.toByte(), 0x73.toByte(), 0x55.toByte(), 0xa2.toByte(),
        0xc1.toByte(), 0x32.toByte(), 0x71.toByte(), 0x66.toByte(), 0xaa.toByte(),
        0x3b.toByte(), 0xd0.toByte(), 0xe2.toByte(), 0xa8.toByte(), 0x33.toByte(),
        0x14.toByte(), 0x20.toByte(), 0x21.toByte(), 0xaa.toByte(), 0xbb.toByte()
    )

    fun reverseBits(b: Byte): Byte {
        val x = b.toInt() and 0xFF
        return (Integer.reverse(x) ushr 24).toByte()
    }

    fun parse(data: ByteArray): DmmMeasurement {
        require(data.size == 11) { "DMM data must be exactly 11 bytes, got ${data.size}" }

        // 1. XOR with key and reverse bits
        val decoded = ByteArray(11)
        for (i in 0 until 11) {
            val xorByte = (data[i].toInt() xor XOR_KEY[i].toInt()) and 0xFF
            decoded[i] = reverseBits(xorByte.toByte())
        }

        // Helper to check bit value under MSB0 indexing
        fun testBit(bitIndex: Int): Boolean {
            val byteIdx = bitIndex / 8
            val bitOffset = bitIndex % 8
            val byteVal = decoded[byteIdx].toInt() and 0xFF
            return (byteVal and (1 shl (7 - bitOffset))) != 0
        }

        // Extract DMM ID: bits 16..17 (top 2 bits of byte 2)
        val dmmId = (decoded[2].toInt() and 0xFF) ushr 6

        // Extract 4 seven-segment displays starting at bit 28
        val segments = mutableListOf<SevenSegmentDisplay>()
        for (s in 0 until 4) {
            val startBit = 28 + s * 8
            var segmentVal = 0
            for (bit in 0 until 8) {
                if (testBit(startBit + bit)) {
                    segmentVal = segmentVal or (1 shl (7 - bit))
                }
            }
            segments.add(SevenSegmentDisplay(segmentVal))
        }

        // Translate segments to string
        val displayBuilder = StringBuilder()
        if (segments[0].getDotDash()) {
            displayBuilder.append('-')
        }
        for (i in 0 until 4) {
            if (i != 0 && segments[i].getDotDash()) {
                displayBuilder.append('.')
            }
            val charVal = segments[i].getText() ?: '?'
            displayBuilder.append(charVal)
        }
        val displayedValue = displayBuilder.toString()

        // Extract active icons
        val iconsList = mutableListOf<DisplayIcon>()
        val iconsMap = if (dmmId == 3) {
            DisplayIcon.DMM_3_ICONS
        } else {
            DisplayIcon.DMM_1_ICONS
        }

        for (i in 0 until 31) {
            val bitIndex = if (i < 4) 24 + i else 56 + i
            if (testBit(bitIndex)) {
                if (i < iconsMap.size) {
                    val icon = iconsMap[i]
                    if (icon != DisplayIcon.Unknown) {
                        iconsList.add(icon)
                    }
                }
            }
        }

        // Resolve unit of measurement
        var valueUnit: String? = when {
            iconsList.contains(DisplayIcon.MilliVolt) -> "mV"
            iconsList.contains(DisplayIcon.Volt) -> "V"
            iconsList.contains(DisplayIcon.MilliAmpere) -> "mA"
            iconsList.contains(DisplayIcon.MicroAmpere) -> "μA"
            iconsList.contains(DisplayIcon.Ampere) -> "A"
            iconsList.contains(DisplayIcon.KiloOhm) -> "kΩ"
            iconsList.contains(DisplayIcon.MegaOhm) -> "MΩ"
            iconsList.contains(DisplayIcon.Ohm) -> "Ω"
            iconsList.contains(DisplayIcon.NanoFarad) -> "nF"
            iconsList.contains(DisplayIcon.MicroFarad) -> "μF"
            iconsList.contains(DisplayIcon.MilliFarad) -> "mF"
            iconsList.contains(DisplayIcon.Farad) -> "F"
            iconsList.contains(DisplayIcon.DegC) -> "°C"
            iconsList.contains(DisplayIcon.DegF) -> "°F"
            iconsList.contains(DisplayIcon.Hertz) -> "Hz"
            iconsList.contains(DisplayIcon.Percent) -> "%"
            else -> null
        }

        if (valueUnit != null && iconsList.contains(DisplayIcon.Nano)) {
            valueUnit = "n$valueUnit"
        }

        return DmmMeasurement(
            dmmId = dmmId,
            displaySegments = segments,
            displayedValue = displayedValue,
            displayedIcons = iconsList,
            valueUnit = valueUnit
        )
    }
}
