package io.github.hunterfenix.nimbus.core.source.alerts

import io.github.hunterfenix.nimbus.core.model.AlertLevel
import io.github.hunterfenix.nimbus.core.model.AlertRegion
import io.github.hunterfenix.nimbus.core.model.AlertType
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MeteoAlarmSourceTest {
    private fun text(n: String) = javaClass.getResource("/$n")!!.readText()

    @Test fun `real atom feed is parsed into summaries with region codes`() {
        val list = MeteoAlarmSource.parseAtom(text("meteoalarm_atom_italy_real.xml"))
        assertEquals(22, list.size)
        val sicily = list.first { it.id == "2.49.0.0.380.3.IT.261128101255.061" }
        assertEquals(AlertRegion("Sicilia", "IT018"), sicily.region)
        assertEquals("Yellow Wind Warning", sicily.event)
        assertEquals(Instant.parse("2026-11-29T17:59:00Z"), sicily.expires)
        assertTrue(sicily.detailUrl.startsWith("https://feeds.meteoalarm.org/api/v1/warnings/feeds-italy/"))
        assertTrue(list.all { it.region.emmaId.startsWith("IT") })
    }

    @Test fun `real CAP detail picks the requested language`() {
        val region = AlertRegion("Sicilia", "IT018")
        val it = MeteoAlarmSource.parseCap(text("meteoalarm_cap_detail_real.xml"), region, "it")
        assertEquals("Allerta Vento Giallo per l'Italia - Sicilia", it.headline)
        assertEquals(AlertLevel.Yellow, it.level)
        assertEquals(AlertType.Wind, it.type)
        assertEquals(Instant.parse("2026-11-29T00:00:00Z"), it.onset)
        assertEquals(Instant.parse("2026-11-29T17:59:00Z"), it.expires)
        assertTrue(it.instruction!!.startsWith("STARE (RIMANERE) ATTENTI"))
        assertEquals("Servizio Meteorologico dell'Aeronautica Militare", it.sender)

        val en = MeteoAlarmSource.parseCap(text("meteoalarm_cap_detail_real.xml"), region, "en")
        assertEquals("Yellow Wind Warning for Italy - Sicilia", en.headline)
        // Lingua non presente → primo blocco disponibile.
        assertEquals(en.headline, MeteoAlarmSource.parseCap(text("meteoalarm_cap_detail_real.xml"), region, "de").headline)
    }

    @Test fun `xml with a doctype is rejected (no XXE)`() {
        val evil = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><feed xmlns="http://www.w3.org/2005/Atom">&e;</feed>"""
        val e = assertFailsWith<WeatherSourceException> { MeteoAlarmSource.parseAtom(evil) }
        assertIs<SourceError.Parse>(e.error)
    }
}
