package io.github.omegadestroyer.pairfree.brands

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The QCY firmware check: the request carries no device address, and the answer is read as newer, none or failed. */
class QcyFirmwareTest {
    @Test
    fun requestHasNoMac() {
        assertEquals(
            """{"firmwareVersion":"2.0.7","modelId":"32886","classMac":"","otherMac":""}""",
            QcyFirmware.requestBody(32886, "2.0.7"),
        )
    }

    @Test
    fun newerUpToDateAndFailed() {
        val newer = """{"code":200,"success":true,"data":{"modelId":32886,"currentVersion":"2.0.7","status":1}}"""
        assertEquals(QcyFirmware.Result.Newer("2.0.7"), QcyFirmware.parse(newer, "2.0.6"))
        assertEquals(QcyFirmware.Result.UpToDate, QcyFirmware.parse(newer, "2.0.7"))
        assertEquals(QcyFirmware.Result.UpToDate, QcyFirmware.parse("""{"code":200,"data":null}""", "2.0.7"))
        assertEquals(QcyFirmware.Result.Failed, QcyFirmware.parse(null, "2.0.7"))
        assertEquals(QcyFirmware.Result.Failed, QcyFirmware.parse("""{"code":400,"data":null}""", "2.0.7"))
        assertEquals(QcyFirmware.Result.Failed, QcyFirmware.parse("not json", "2.0.7"))
    }
}
