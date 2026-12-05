package by.regsales.analytics;

import by.regsales.domain.*;
import by.regsales.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AnalyticsSnapshotCompatibilityTest {
    @Test void opensLegacySnapshotAndExportsIndicesWithoutRewritingSavedData() throws Exception {
        String snapshot;
        try (var file = getClass().getResourceAsStream("/analytics/legacy-calculation.json")) {
            snapshot = new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
        var region = new Region(); region.setId(2L); region.setName("Витебская область");
        var author = new AppUser(); author.setFullName("Аналитик");
        var calculation = new PurchasingPowerCalculation();
        calculation.setInputSnapshot(snapshot); calculation.setIndexValue(new BigDecimal("0.1"));
        calculation.setMethodVersion("min-max-v1");
        var rec = new AnalyticalRecommendation(); rec.setPurchasingPowerCalculation(calculation);
        rec.setAuthorUser(author); rec.setCreatedAt(Instant.parse("2026-11-01T10:00:00Z"));
        rec.setRecommendationText("Сохранённый авторский вывод: доля региона 10 %.");
        var plan = new RegionalPlan(); plan.setId(7L); plan.setRegion(region); plan.setAnalyticalRecommendation(rec);
        plan.setPeriodStart(LocalDate.parse("2026-11-01")); plan.setPeriodEnd(LocalDate.parse("2026-11-30"));
        plan.setMaxDiscountPercent(new BigDecimal("5"));
        var plans = mock(RegionalPlanRepository.class);
        when(plans.findById(7L)).thenReturn(Optional.of(plan));
        var service = new AnalyticsService(mock(TrainingStatistics.class), mock(BelstatStatistics.class),
                mock(PurchasingPowerCalculationRepository.class), mock(AnalyticalRecommendationRepository.class),
                plans, new ObjectMapper().findAndRegisterModules(), mock(AbcAnalysis.class));
        var report = service.published(7L);
        assertThat(report.calculation().ranking().get(1).sharePercent()).isEqualByComparingTo("10");
        assertThat(report.recommendation().priceAdjustmentPercent()).isEqualByComparingTo("-4");
        try (var pdf = Loader.loadPDF(new PurchasingPowerPdf().render(report))) {
            var text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Рейтинг регионов", "Учебные данные", rec.getRecommendationText());
            assertThat(text).doesNotContain("рекомендуемая доля", "Рекомендуемое распределение");
        }
        assertThat(calculation.getInputSnapshot()).isEqualTo(snapshot);
        verify(plans, never()).save(any());
    }
}
