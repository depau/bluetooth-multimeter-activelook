package eu.depau.btdmm.protocol

enum class DisplayIcon(val label: String) {
    AC("AC"),
    Ampere("A"),
    Auto("AUTO"),
    Bluetooth("BT"),
    Buzz("BUZZ"),
    DC("DC"),
    DegC("°C"),
    DegF("°F"),
    Delta("Δ"),
    Diode("DIODE"),
    Farad("F"),
    Flash("FLASH"),
    Hertz("Hz"),
    Hold("HOLD"),
    KiloOhm("kΩ"),
    LowBattery("BATT"),
    Max("MAX"),
    MegaOhm("MΩ"),
    MicroAmpere("μA"),
    MicroFarad("μF"),
    MilliAmpere("mA"),
    MilliFarad("mF"),
    MilliVolt("mV"),
    Min("MIN"),
    Nano("n"),
    NanoFarad("nF"),
    Ohm("Ω"),
    Percent("%"),
    Volt("V"),
    Unknown("?");

    companion object {
        val DMM_3_ICONS = arrayOf(
            LowBattery, Delta, Bluetooth, Buzz, Hold, DegF, DegC, Diode,
            Max, Min, Percent, AC, Farad, MicroFarad, MilliFarad, NanoFarad,
            Hertz, Ohm, KiloOhm, MegaOhm, Volt, MilliVolt, DC, Ampere,
            Auto, Unknown, MicroAmpere, MilliAmpere, Unknown, Unknown, Unknown, Unknown
        )

        val DMM_1_ICONS = arrayOf(
            Unknown, Hold, Flash, Buzz, Unknown, Unknown, Unknown, Unknown,
            Nano, Volt, DC, AC, Farad, Diode, Ampere, MicroFarad,
            Ohm, KiloOhm, MegaOhm, Unknown, Hertz, DegF, DegC, Unknown,
            Unknown, Unknown, Unknown, Unknown, Unknown, Unknown, Unknown, Unknown
        )
    }
}

data class SevenSegmentDisplay(val segments: Int) {
    fun getTop(): Boolean = (segments and 0x10) != 0
    fun getTopLeft(): Boolean = (segments and 0x20) != 0
    fun getTopRight(): Boolean = (segments and 0x01) != 0
    fun getMiddle(): Boolean = (segments and 0x02) != 0
    fun getBottomLeft(): Boolean = (segments and 0x40) != 0
    fun getBottomRight(): Boolean = (segments and 0x04) != 0
    fun getBottom(): Boolean = (segments and 0x08) != 0
    fun getDotDash(): Boolean = (segments and 0x80) != 0

    fun getText(): Char? {
        return SEGMENTS_MAP[segments and 0x7F]
    }

    companion object {
        private val SEGMENTS_MAP = mapOf(
            0x7D to '0',
            0x05 to '1',
            0x5B to '2',
            0x1F to '3',
            0x27 to '4',
            0x3E to '5',
            0x7E to '6',
            0x15 to '7',
            0x7F to '8',
            0x3F to '9',
            0x77 to 'A',
            0x4C to 'u',
            0x6A to 't',
            0x4E to 'o',
            0x68 to 'L',
            0x7A to 'E',
            0x72 to 'F',
            0x00 to ' ',
            0x02 to '-',
            0x6E to 'b',
            0x78 to 'C',
            0x4A to 'c',
            0x4F to 'd',
            0x67 to 'H',
            0x46 to 'n',
            0x73 to 'P',
            0x42 to 'r',
            0x6D to 'U',
            0x2F to 'Y'
        )
    }
}

data class DmmMeasurement(
    val dmmId: Int,
    val displaySegments: List<SevenSegmentDisplay>,
    val displayedValue: String,
    val displayedIcons: List<DisplayIcon>,
    val valueUnit: String?
)
