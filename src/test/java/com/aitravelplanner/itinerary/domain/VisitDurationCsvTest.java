package com.aitravelplanner.itinerary.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aitravelplanner.itinerary.domain.VisitDurationCsv.Row;
import java.io.StringReader;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-F34.5, F34.7: thời lượng phải có nguồn kiểm chứng; một dòng lỗi ⇒ không nạp dòng nào. */
class VisitDurationCsvTest {

    private static final String HEADER = "place_id,place_name,visit_minutes,source_type,source_url,verified_at,verified_by\n";
    private static final String ID = "0192f000-0000-7000-8000-00000000a001";
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 7);

    private static List<Row> parse(String body) {
        return VisitDurationCsv.parse(new StringReader(HEADER + body), TODAY);
    }

    private static void assertRejected(String body, String expectedMessage) {
        assertThatThrownBy(() -> parse(body))
                .isInstanceOf(VisitDurationCsv.InvalidFileException.class)
                .hasMessageContaining(expectedMessage);
    }

    @Test
    void validRow_isParsed_extraColumnsAreIgnored() {
        List<Row> rows = parse(ID + ",\"Hồ, Xuân Hương\",60,venue_website,https://example.vn/gio,2026-10-01,Bichla\n");

        assertThat(rows).containsExactly(new Row(UUID.fromString(ID), 60, "venue_website", "https://example.vn/gio",
                LocalDate.of(2026, 10, 1), "Bichla"));
    }

    @Test
    void rowWithBlankMinutes_isStillToDo_andSkipped() {
        assertThat(parse(ID + ",Hồ Xuân Hương,,,,,\n")).isEmpty();
    }

    @Test
    void adminVerified_doesNotNeedUrl_otherSourcesDo() {
        assertThat(parse(ID + ",x,45,admin_verified,,2026-10-01,Sang\n")).hasSize(1);
        assertRejected(ID + ",x,45,official_tourism,,2026-10-01,Sang\n", "source_url");
        assertRejected(ID + ",x,45,venue_website,not-a-url,2026-10-01,Sang\n", "source_url");
    }

    @Test
    void guessedSources_areRejected() {
        assertRejected(ID + ",x,45,gemini,https://x.vn,2026-10-01,Sang\n", "source_type");
        assertRejected(ID + ",x,45,test_seed,https://x.vn,2026-10-01,Sang\n", "source_type");
    }

    @Test
    void badValues_areRejected_withLineNumber() {
        assertRejected("not-a-uuid,x,45,admin_verified,,2026-10-01,Sang\n", "line 2");
        assertRejected(ID + ",x,0,admin_verified,,2026-10-01,Sang\n", "visit_minutes");
        assertRejected(ID + ",x,721,admin_verified,,2026-10-01,Sang\n", "visit_minutes");
        assertRejected(ID + ",x,abc,admin_verified,,2026-10-01,Sang\n", "visit_minutes");
        assertRejected(ID + ",x,45,admin_verified,,2026-11-08,Sang\n", "verified_at");
        assertRejected(ID + ",x,45,admin_verified,,hôm nay,Sang\n", "verified_at");
        assertRejected(ID + ",x,45,admin_verified,,2026-10-01,\n", "verified_by");
    }

    @Test
    void duplicatePlace_isRejected_oneBadLineRejectsTheWholeFile() {
        assertRejected(ID + ",x,45,admin_verified,,2026-10-01,Sang\n" + ID + ",x,50,admin_verified,,2026-10-01,Sang\n",
                "twice");
        assertRejected(ID + ",x,45,admin_verified,,2026-10-01,Sang\nbroken,x,45,admin_verified,,2026-10-01,Sang\n",
                "line 3");
    }

    @Test
    void missingColumn_isRejected() {
        assertThatThrownBy(() -> VisitDurationCsv.parse(new StringReader("place_id,visit_minutes\n"), TODAY))
                .isInstanceOf(VisitDurationCsv.InvalidFileException.class)
                .hasMessageContaining("source_type");
    }

    @Test
    void csvLine_handlesQuotesAndEscapedQuotes() {
        assertThat(VisitDurationCsv.splitLine("a,\"b,c\",\"d\"\"e\",")).containsExactly("a", "b,c", "d\"e", "");
        assertThat(VisitDurationCsv.line(List.of("a", "b,c", "d\"e"))).isEqualTo("a,\"b,c\",\"d\"\"e\"");
    }
}
