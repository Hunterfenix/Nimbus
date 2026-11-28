package io.github.hunterfenix.nimbus.core.source.alerts

import io.github.hunterfenix.nimbus.core.model.AlertLevel
import io.github.hunterfenix.nimbus.core.model.AlertRegion
import io.github.hunterfenix.nimbus.core.model.AlertType
import io.github.hunterfenix.nimbus.core.model.WeatherAlert
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.Url
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** Voce del feed Atom: quanto basta per filtrare per regione e decidere se scaricare il dettaglio. */
data class AlertSummary(
    val id: String,
    val region: AlertRegion,
    val event: String,
    val onset: Instant?,
    val expires: Instant,
    val detailUrl: String,
)

/**
 * MeteoAlarm per l'Italia (fonte: Servizio Meteorologico dell'Aeronautica Militare).
 * Verificato sul feed reale (2026-11-28):
 *  - Atom "legacy" (~34 KB): solo le allerte attive di livello giallo o superiore, una voce
 *    per regione/fenomeno, con `cap:geocode` EMMA_ID (Lazio = IT012), onset/expires e link
 *    al dettaglio;
 *  - dettaglio CAP 1.2 in XML (~4 KB) con due blocchi `info` (en-GB e it-IT), descrizione,
 *    istruzioni e i parametri `awareness_level` ("2; yellow; Moderate") e `awareness_type`.
 * Strategia: Atom ogni 30 min; dettaglio solo per le allerte nuove delle regioni che servono.
 * Il JSON completo (~1 MB) sarebbe 30 volte più pesante per la stessa informazione.
 *
 * Licenza: CC BY 4.0 equivalente, attribuzione "MeteoAlarm.org".
 */
class MeteoAlarmSource(
    private val client: HttpClient,
    private val atomUrl: String = ATOM_ITALY,
) {
    suspend fun fetchSummaries(): List<AlertSummary> = parseAtom(client.getTextOrThrow(Url(atomUrl)))

    suspend fun fetchDetail(summary: AlertSummary, language: String): WeatherAlert =
        parseCap(client.getTextOrThrow(Url(summary.detailUrl)), summary.region, language)

    companion object {
        const val ATOM_ITALY = "https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-italy"
        private const val ATOM_NS = "http://www.w3.org/2005/Atom"
        private const val CAP_NS = "urn:oasis:names:tc:emergency:cap:1.2"

        fun parseAtom(xml: String): List<AlertSummary> = guard {
            val doc = parse(xml)
            val entries = doc.getElementsByTagNameNS(ATOM_NS, "entry")
            (0 until entries.length).mapNotNull { i ->
                val e = entries.item(i) as Element
                val emma = e.child(CAP_NS, "geocode")?.child(null, "value")?.textContent?.trim() ?: return@mapNotNull null
                val detail = (0 until e.getElementsByTagNameNS(ATOM_NS, "link").length)
                    .map { e.getElementsByTagNameNS(ATOM_NS, "link").item(it) as Element }
                    .firstOrNull { it.getAttribute("type") == "application/cap+xml" }
                    ?.getAttribute("href") ?: return@mapNotNull null
                AlertSummary(
                    id = e.text(CAP_NS, "identifier") ?: return@mapNotNull null,
                    region = AlertRegion(e.text(CAP_NS, "areaDesc").orEmpty(), emma),
                    event = e.text(CAP_NS, "event").orEmpty(),
                    onset = e.text(CAP_NS, "onset")?.let(::instant),
                    expires = e.text(CAP_NS, "expires")?.let(::instant) ?: return@mapNotNull null,
                    detailUrl = detail,
                )
            }
        }

        /** Sceglie il blocco `info` nella lingua richiesta ("it"), altrimenti il primo. */
        fun parseCap(xml: String, region: AlertRegion, language: String): WeatherAlert = guard {
            val doc = parse(xml)
            val alert = doc.documentElement
            val infos = alert.getElementsByTagNameNS(CAP_NS, "info").let { l -> (0 until l.length).map { l.item(it) as Element } }
            val info = infos.firstOrNull { it.text(CAP_NS, "language")?.startsWith(language, ignoreCase = true) == true }
                ?: infos.firstOrNull() ?: error("no info")
            val params = info.getElementsByTagNameNS(CAP_NS, "parameter").let { l ->
                (0 until l.length).associate { i ->
                    val p = l.item(i) as Element
                    p.text(CAP_NS, "valueName").orEmpty() to p.text(CAP_NS, "value").orEmpty()
                }
            }
            // "2; yellow; Moderate" → 2 ; "1; Wind" → 1
            val level = params["awareness_level"]?.substringBefore(';')?.trim()?.toIntOrNull()
            val type = params["awareness_type"]?.substringBefore(';')?.trim()?.toIntOrNull()
            WeatherAlert(
                id = alert.text(CAP_NS, "identifier") ?: error("no identifier"),
                region = region,
                level = AlertLevel.fromCode(level) ?: AlertLevel.Yellow,
                type = AlertType.fromCode(type),
                headline = info.text(CAP_NS, "headline") ?: info.text(CAP_NS, "event").orEmpty(),
                description = info.text(CAP_NS, "description"),
                instruction = info.text(CAP_NS, "instruction"),
                onset = info.text(CAP_NS, "onset")?.let(::instant),
                expires = info.text(CAP_NS, "expires")?.let(::instant) ?: error("no expires"),
                sender = info.text(CAP_NS, "senderName"),
                web = info.text(CAP_NS, "web"),
            )
        }

        /**
         * Parser DOM con DTD ed entità esterne DISATTIVATE: un XML ostile potrebbe altrimenti
         * far leggere file locali o fare richieste di rete al parser (attacco "XXE").
         */
        private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        }.newDocumentBuilder().parse(InputSource(StringReader(xml)))

        private fun instant(s: String): Instant = OffsetDateTime.parse(s.trim()).toInstant()

        private fun Element.child(ns: String?, name: String): Element? {
            val list = if (ns == null) getElementsByTagName(name) else getElementsByTagNameNS(ns, name)
            return if (list.length > 0) list.item(0) as Element else null
        }

        private fun Element.text(ns: String, name: String): String? = child(ns, name)?.textContent?.trim()?.ifEmpty { null }

        private inline fun <T> guard(block: () -> T): T = try {
            block()
        } catch (e: WeatherSourceException) {
            throw e
        } catch (e: Exception) {
            throw WeatherSourceException(SourceError.Parse(e.message), e)
        }
    }
}
