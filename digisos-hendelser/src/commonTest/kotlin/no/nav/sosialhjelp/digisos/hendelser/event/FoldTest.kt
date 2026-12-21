package no.nav.sosialhjelp.digisos.hendelser.event

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import no.nav.sosialhjelp.digisos.hendelser.domain.SoknadsStatus
import no.nav.sosialhjelp.digisos.hendelser.domain.toInstant
import no.nav.sosialhjelp.digisos.hendelser.domain.toLocalDate
import no.nav.sosialhjelp.digisos.hendelser.fold.FoldResult
import no.nav.sosialhjelp.digisos.hendelser.fold.SoknadMetadata
import no.nav.sosialhjelp.digisos.hendelser.fold.fold
import no.nav.sosialhjelp.digisos.hendelser.fold.foldJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.time.Instant
import no.nav.sosialhjelp.filformat.digisos.soker.SoknadsStatus as FilformatSoknadsStatus

class FoldTest {
    private val baseMetadata =
        SoknadMetadata(
            fiksDigisosId = "test-id",
            kommunenummer = "1234",
            erPapirsoknad = false,
            sistEndret = Instant.parse("2024-01-01T00:00:00Z"),
            timestampSendt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
            navEksternRefId = "ref-1",
            originalSoknadDokumentlagerId = DOKUMENTLAGERID_1,
            vedleggMetadataDokumentlagerId = null,
            fagsystemNavn = null,
            fagsystemVersjon = null,
            mottakerEnhetsnummer = NAVKONTOR,
            mottakerEnhetsnavn = "Oslo",
        )

    @Test
    fun `fold produces both aggregate and event list`() =
        runTest {
            val digisosSoker =
                digisosSoker(
                    soknadsStatus(FilformatSoknadsStatus.Status.MOTTATT, tidspunkt_1),
                )

            val result: FoldResult = fold(digisosSoker, baseMetadata) { emptyList() }

            assertEquals(SoknadsStatus.MOTTATT, result.soknad.status)
            // SoknadSendt + SoknadsStatusEndret
            assertEquals(2, result.hendelser.size)
        }

    @Test
    fun `hendelser are sorted by tidspunkt ascending`() =
        runTest {
            val digisosSoker =
                digisosSoker(
                    soknadsStatus(FilformatSoknadsStatus.Status.FERDIGBEHANDLET, tidspunkt_3),
                    soknadsStatus(FilformatSoknadsStatus.Status.MOTTATT, tidspunkt_1),
                    soknadsStatus(FilformatSoknadsStatus.Status.UNDER_BEHANDLING, tidspunkt_2),
                )

            val result = fold(digisosSoker, baseMetadata) { emptyList() }

            // Result hendelser (excluding SoknadSendt) should be MOTTATT, UNDER_BEHANDLING, FERDIGBEHANDLET
            val statusHendelser =
                result.hendelser
                    .filterIsInstance<no.nav.sosialhjelp.digisos.hendelser.domain.hendelse.SoknadsStatusEndret>()
            assertEquals(SoknadsStatus.MOTTATT, statusHendelser[0].status)
            assertEquals(SoknadsStatus.UNDER_BEHANDLING, statusHendelser[1].status)
            assertEquals(SoknadsStatus.FERDIGBEHANDLET, statusHendelser[2].status)
        }

    @Test
    fun `aktive saker override - FERDIGBEHANDLET with active sak becomes UNDER_BEHANDLING`() =
        runTest {
            val digisosSoker =
                digisosSoker(
                    soknadsStatus(FilformatSoknadsStatus.Status.FERDIGBEHANDLET, tidspunkt_1),
                    saksStatus(
                        REFERANSE_1,
                        no.nav.sosialhjelp.filformat.digisos.soker.SaksStatus.Status
                            .UNDER_BEHANDLING,
                        tidspunkt = tidspunkt_2,
                    ),
                )

            val result = fold(digisosSoker, baseMetadata) { emptyList() }

            assertEquals(SoknadsStatus.FERDIGBEHANDLET, result.soknad.status)
            assertEquals(SoknadsStatus.UNDER_BEHANDLING, result.soknad.avledetStatus)
        }

    @Test
    fun `null digisosSoker produces empty aggregate`() =
        runTest {
            val result = fold(null, baseMetadata) { emptyList() }

            assertNotNull(result.soknad)
            // Only SoknadSendt from metadata seeding
            assertEquals(1, result.hendelser.size)
        }

    @Test
    fun `mottaker from metadata is preserved without timestampSendt`() =
        runTest {
            val metadata = metadataUtenTimestampSendt()

            val result = fold(null, metadata) { emptyList() }

            assertEquals(NAVKONTOR, result.soknad.mottaker?.enhetsnummer)
            assertEquals("Oslo", result.soknad.mottaker?.navn)
            assertFalse(result.hendelser.any { it is no.nav.sosialhjelp.digisos.hendelser.domain.hendelse.SoknadSendt })
        }

    @Test
    fun `TildeltNavKontor overrides metadata mottaker without timestampSendt`() =
        runTest {
            val metadata = metadataUtenTimestampSendt()
            val digisosSoker = digisosSoker(tildeltNavKontor(navKontor = "5678", tidspunkt = tidspunkt_1))

            val result = fold(digisosSoker, metadata) { emptyList() }

            assertEquals("5678", result.soknad.mottaker?.enhetsnummer)
        }

    @Test
    fun `bracketed zone IDs parse to the correct instant and local date`() {
        val winterTimestamp = "2026-01-01T12:00:00+01:00[Europe/Oslo]"
        val summerTimestamp = "2026-07-01T12:00:00+02:00[Europe/Oslo]"

        assertEquals(Instant.parse("2026-01-01T11:00:00Z"), winterTimestamp.toInstant())
        assertEquals(Instant.parse("2026-07-01T10:00:00Z"), summerTimestamp.toInstant())
        assertEquals(kotlinx.datetime.LocalDate.parse("2026-01-01"), winterTimestamp.toLocalDate())
        assertEquals(kotlinx.datetime.LocalDate.parse("2026-07-01"), summerTimestamp.toLocalDate())
    }

    @Test
    fun `bracketed zone IDs are parsed for folded status events`() =
        runTest {
            val winterTimestamp = "2026-01-01T12:00:00+01:00[Europe/Oslo]"
            val summerTimestamp = "2026-07-01T12:00:00+02:00[Europe/Oslo]"
            val digisosSoker =
                digisosSoker(
                    soknadsStatus(FilformatSoknadsStatus.Status.MOTTATT, winterTimestamp),
                    soknadsStatus(FilformatSoknadsStatus.Status.UNDER_BEHANDLING, summerTimestamp),
                )

            val result = fold(digisosSoker, baseMetadata) { emptyList() }
            val statusHendelser =
                result.hendelser
                    .filterIsInstance<no.nav.sosialhjelp.digisos.hendelser.domain.hendelse.SoknadsStatusEndret>()

            assertEquals(Instant.parse("2026-01-01T11:00:00Z"), statusHendelser[0].tidspunkt)
            assertEquals(Instant.parse("2026-07-01T10:00:00Z"), statusHendelser[1].tidspunkt)
        }

    @Test
    fun `bracketed zone IDs are parsed for folded assignment and decision events`() =
        runTest {
            val winterTimestamp = "2026-01-01T12:00:00+01:00[Europe/Oslo]"
            val summerTimestamp = "2026-07-01T12:00:00+02:00[Europe/Oslo]"
            val digisosSoker =
                digisosSoker(
                    tildeltNavKontor(navKontor = "5678", tidspunkt = winterTimestamp),
                    vedtakFattet(tidspunkt = summerTimestamp),
                )

            val result = fold(digisosSoker, baseMetadata) { emptyList() }
            val tidspunkter = result.hendelser.map { it.tidspunkt }

            assertEquals(Instant.parse("2026-01-01T11:00:00Z"), tidspunkter.first { it == Instant.parse("2026-01-01T11:00:00Z") })
            assertEquals(Instant.parse("2026-07-01T10:00:00Z"), tidspunkter.first { it == Instant.parse("2026-07-01T10:00:00Z") })
            assertFalse(tidspunkter.contains(Instant.DISTANT_PAST))
        }

    private fun metadataUtenTimestampSendt() =
        SoknadMetadata(
            fiksDigisosId = "test-id",
            kommunenummer = "1234",
            erPapirsoknad = false,
            sistEndret = Instant.parse("2024-01-01T00:00:00Z"),
            timestampSendt = null,
            navEksternRefId = "ref-1",
            originalSoknadDokumentlagerId = DOKUMENTLAGERID_1,
            vedleggMetadataDokumentlagerId = null,
            fagsystemNavn = null,
            fagsystemVersjon = null,
            mottakerEnhetsnummer = NAVKONTOR,
            mottakerEnhetsnavn = "Oslo",
        )

    @Test
    fun `unknown hendelse type fails parsing`() =
        runTest {
            assertFailsWith<SerializationException> {
                foldJson(
                    digisosSokerJson =
                        """{"version":"1.0.0","avsender":{"systemnavn":"test","systemversjon":"1.0"},"hendelser":[{"type":"fremtidigHendelsestype","hendelsestidspunkt":"$tidspunkt_1"}]}""",
                    metadata = baseMetadata,
                    paakrevdeVedleggJson = null,
                )
            }
        }
}
