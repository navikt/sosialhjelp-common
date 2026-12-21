package no.nav.sosialhjelp.digisos.hendelser.event

import no.nav.sosialhjelp.digisos.hendelser.domain.SaksStatus
import no.nav.sosialhjelp.digisos.hendelser.domain.hendelse.SaksStatusEndret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import no.nav.sosialhjelp.filformat.digisos.soker.SaksStatus as FilformatSaksStatus

class SaksStatusTest {
    @Test
    fun `new sak is created and event emitted`() {
        val acc = testAccumulator()
        acc.apply(saksStatus(referanse = REFERANSE_1, status = FilformatSaksStatus.Status.UNDER_BEHANDLING, tittel = TITTEL_1))

        assertEquals(1, acc.saker.size)
        assertEquals(SaksStatus.UNDER_BEHANDLING, acc.saker[0].saksStatus)
        assertEquals(TITTEL_1, acc.saker[0].tittel)
        assertEquals(1, acc.hendelser.size)
        val hendelse = acc.hendelser[0] as SaksStatusEndret
        assertTrue(hendelse.erNyeSak)
        assertEquals(SaksStatus.UNDER_BEHANDLING, hendelse.status)
    }

    @Test
    fun `duplicate update with same status does not emit additional event`() {
        val acc = testAccumulator()
        acc.apply(saksStatus(REFERANSE_1, FilformatSaksStatus.Status.UNDER_BEHANDLING))
        acc.apply(saksStatus(REFERANSE_1, FilformatSaksStatus.Status.UNDER_BEHANDLING))

        // second apply updates the sak but shouldEmit = false since no meaningful transition
        assertEquals(1, acc.saker.size)
        assertEquals(1, acc.hendelser.size)
    }

    @Test
    fun `null status preserves existing status without emitting an event`() {
        listOf(
            FilformatSaksStatus.Status.IKKE_INNSYN to SaksStatus.IKKE_INNSYN,
            FilformatSaksStatus.Status.BEHANDLES_IKKE to SaksStatus.BEHANDLES_IKKE,
        ).forEach { (filformatStatus, expectedStatus) ->
            val acc = testAccumulator()
            acc.apply(saksStatus(REFERANSE_1, status = filformatStatus))
            acc.apply(saksStatus(REFERANSE_1, status = null, tidspunkt = tidspunkt_2))

            assertEquals(expectedStatus, acc.saker.single().saksStatus)
            assertEquals(1, acc.hendelser.filterIsInstance<SaksStatusEndret>().size)
        }
    }

    @Test
    fun `new sak with null status defaults to UNDER_BEHANDLING`() {
        val acc = testAccumulator()
        acc.apply(saksStatus(REFERANSE_1, status = null))

        assertEquals(SaksStatus.UNDER_BEHANDLING, acc.saker.single().saksStatus)
        assertEquals(
            SaksStatus.UNDER_BEHANDLING,
            acc.hendelser
                .filterIsInstance<SaksStatusEndret>()
                .single()
                .status,
        )
    }

    @Test
    fun `named timezone timestamp is converted to the correct instant`() {
        val acc = testAccumulator()
        acc.apply(saksStatus(REFERANSE_1, tidspunkt = "2026-01-01T12:00:00+01:00[Europe/Oslo]"))

        assertEquals(
            Instant.parse("2026-01-01T11:00:00Z"),
            acc.hendelser
                .filterIsInstance<SaksStatusEndret>()
                .single()
                .tidspunkt,
        )
    }

    @Test
    fun `transition to IKKE_INNSYN emits event`() {
        val acc = testAccumulator()
        acc.apply(saksStatus(REFERANSE_1, FilformatSaksStatus.Status.UNDER_BEHANDLING))
        acc.apply(saksStatus(REFERANSE_1, FilformatSaksStatus.Status.IKKE_INNSYN, tidspunkt = tidspunkt_2))

        val hendelser = acc.hendelser.filterIsInstance<SaksStatusEndret>()
        assertEquals(2, hendelser.size)
        assertEquals(SaksStatus.IKKE_INNSYN, hendelser[1].status)
    }

    @Test
    fun `multiple saker can coexist`() {
        val acc = testAccumulator()
        acc.apply(saksStatus(REFERANSE_1, FilformatSaksStatus.Status.UNDER_BEHANDLING))
        acc.apply(saksStatus(REFERANSE_2, FilformatSaksStatus.Status.BEHANDLES_IKKE, tittel = TITTEL_2, tidspunkt = tidspunkt_2))

        assertEquals(2, acc.saker.size)
    }
}
