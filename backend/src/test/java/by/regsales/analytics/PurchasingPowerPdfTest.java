package by.regsales.analytics;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import static by.regsales.analytics.AnalyticsDtos.*;
import static org.assertj.core.api.Assertions.*;

class PurchasingPowerPdfTest {
    @Test void embedsCyrillicSnapshotAndWrapsLongRecommendationAcrossPages() throws Exception {
        var publication = new Publication(7L, "Витебская область", LocalDate.of(2026,11,1), LocalDate.of(2026,11,30),
                Instant.parse("2026-10-28T10:00:00Z"), "Анна Аналитик", Source.BELSTAT, new BigDecimal("0.050988"),
                "Рекомендация по ассортименту. ".repeat(250) + " Итоговый вывод 😀");
        var rows = List.of(
                new Score(new Indicators(1L,"BY-VI","Витебская область",new BigDecimal("2400"),null,new BigDecimal("5000"),1000000),
                        new BigDecimal("0.050988"),new BigDecimal("2.67")),
                new Score(new Indicators(2L,"BY-HM","Минск",new BigDecimal("3000"),null,new BigDecimal("7000"),2000000),
                        new BigDecimal("0.9"),new BigDecimal("97.33")));
        var calculation = new Calculation(Source.BELSTAT,LocalDate.of(2025,1,1),LocalDate.of(2025,12,31),null,
                new Weights(new BigDecimal("40"),new BigDecimal("40"),new BigDecimal("20")),new BigDecimal("0.5"),rows);
        var report = new PublishedCalculation(new Recommendation(publication,new BigDecimal("2.67"),new BigDecimal("-2.22"),null),calculation,"weighted-v1");
        byte[] bytes = new PurchasingPowerPdf().render(report);
        try (var document = Loader.loadPDF(bytes)) {
            assertThat(document.getNumberOfPages()).isGreaterThan(1);
            var text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Витебская область", "Анна Аналитик", "01.01.2025", "30.11.2026", "weighted-v1", "0,050988", "Итоговый вывод", "Рейтинг регионов");
            assertThat(text).doesNotContain("рекомендуемая доля", "97,33", "Рекомендуемое распределение");
            assertThat(document.getPage(0).getResources().getFontNames()).isNotEmpty();
        }
    }
}
