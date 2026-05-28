package eu.depau.btdmm

import eu.depau.btdmm.protocol.DisplayIcon
import eu.depau.btdmm.protocol.DmmParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DmmParserTest {

    @Test
    fun testReverseBits() {
        assertEquals(0b10100000.toByte(), DmmParser.reverseBits(0b00000101.toByte()))
        assertEquals(0x00.toByte(), DmmParser.reverseBits(0x00.toByte()))
        assertEquals(0xFF.toByte(), DmmParser.reverseBits(0xFF.toByte()))
    }

    @Test
    fun testMeasurementAuto() {
        // Display: Auto
        // Icons: ['BT']
        val data = byteArrayOf(27, 132.toByte(), 112, 177.toByte(), 140.toByte(), 162.toByte(), 23, 118, 102, 170.toByte(), 59)
        val measurement = DmmParser.parse(data)

        assertEquals(3, measurement.dmmId)
        assertEquals('A', measurement.displaySegments[0].getText())
        assertEquals('u', measurement.displaySegments[1].getText())
        assertEquals('t', measurement.displaySegments[2].getText())
        assertEquals('o', measurement.displaySegments[3].getText())
        assertEquals("Auto", measurement.displayedValue)
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Bluetooth))
        assertEquals(null, measurement.valueUnit)
    }

    @Test
    fun testMeasurementZero() {
        // Display: 0.000
        // Icons: ['BT', 'V', 'DC', 'AUTO']
        val data = byteArrayOf(27, 132.toByte(), 112, 177.toByte(), 89, 42, 217.toByte(), 122, 102, 250.toByte(), 58)
        val measurement = DmmParser.parse(data)

        assertEquals(3, measurement.dmmId)
        assertEquals('0', measurement.displaySegments[0].getText())
        assertEquals('0', measurement.displaySegments[1].getText())
        assertEquals('0', measurement.displaySegments[2].getText())
        assertEquals('0', measurement.displaySegments[3].getText())
        assertEquals("0.000", measurement.displayedValue)
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Bluetooth))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Volt))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.DC))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Auto))
        assertEquals("V", measurement.valueUnit)
    }

    @Test
    fun testMeasurementNegativeVoltage() {
        // Display: -09.57
        // Icons: ['BT', 'V', 'DC', 'AUTO']
        val data = byteArrayOf(27, 132.toByte(), 112, 161.toByte(), 105, 30, 181.toByte(), 123, 102, 250.toByte(), 58)
        val measurement = DmmParser.parse(data)

        assertEquals(3, measurement.dmmId)
        assertEquals('0', measurement.displaySegments[0].getText())
        assertEquals('9', measurement.displaySegments[1].getText())
        assertEquals('5', measurement.displaySegments[2].getText())
        assertEquals('7', measurement.displaySegments[3].getText())
        assertEquals("-09.57", measurement.displayedValue)
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Bluetooth))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Volt))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.DC))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Auto))
        assertEquals("V", measurement.valueUnit)
    }

    @Test
    fun testMeasurementOL() {
        // Display: " .0L "
        // Icons: ['BT', 'BUZ', 'DIODE', 'V']
        val data = byteArrayOf(27, 132.toByte(), 112, 89, 82, 170.toByte(), 51, 241.toByte(), 102, 186.toByte(), 59)
        val measurement = DmmParser.parse(data)

        assertEquals(3, measurement.dmmId)
        assertEquals(" .0L ", measurement.displayedValue)
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Bluetooth))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Buzz))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Diode))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Volt))
        assertEquals("V", measurement.valueUnit)
    }

    @Test
    fun testMeasurementMilliVolts() {
        // Display: -0.43
        // Icons: ['BT', 'V', 'm(V)', 'DC', 'AUTO']
        val data = byteArrayOf(27, 132.toByte(), 112, 161.toByte(), 73, 154.toByte(), 188.toByte(), 126, 102, 218.toByte(), 58)
        val measurement = DmmParser.parse(data)

        assertEquals("-00.43", measurement.displayedValue)
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Bluetooth))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Volt))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.MilliVolt))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.DC))
        assertTrue(measurement.displayedIcons.contains(DisplayIcon.Auto))
        assertEquals("mV", measurement.valueUnit)
    }
}
