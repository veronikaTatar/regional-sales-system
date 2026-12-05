package by.regsales.analytics;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static by.regsales.analytics.AnalyticsDtos.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WeightSensitivityTest {
    private static BigDecimal d(String x) { return new BigDecimal(x); }
    private static final Weights BASE = new Weights(d("40.00"),d("40"),d("20"));
    private static Indicators region(long id, String code, int salary, int retail, int population) {
        return new Indicators(id,code,code,BigDecimal.valueOf(salary),null,BigDecimal.valueOf(retail),population);
    }
    private static Statistics input(List<Indicators> rows) {
        return new Statistics(Source.TRAINING,LocalDate.parse("2026-01-01"),LocalDate.parse("2026-01-31"),null,rows);
    }
    @Test void controlExampleChangesRankAndUsesOneInputForEveryScenario() {
        var data = input(List.of(region(2,"B",300,100,200),region(1,"A",100,300,200),region(3,"C",200,200,400)));
        var report = WeightSensitivity.compare(data,BASE,d("1"));
        assertThat(report.scenarios()).hasSize(4);
        var selected = report.regions().get(1);
        assertThat(selected.name()).isEqualTo("A");
        assertThat(selected.minimum()).isEqualByComparingTo("0.3");
        assertThat(selected.maximum()).isEqualByComparingTo("0.5");
        assertThat(selected.stableRank()).isFalse();
        assertThat(selected.points()).extracting(WeightSensitivity.Point::rankChange).containsExactly(0,-1,0,0);
        for (int i=0; i<report.scenarios().size(); i++) {
            var direct = PurchasingPowerCalculator.calculate(data,report.scenarios().get(i).weights());
            for (var region : report.regions()) {
                var point = region.points().get(i);
                var score = direct.ranking().get(point.rank()-1);
                assertThat(score.indicators().regionId()).isEqualTo(region.id());
                assertThat(point.index()).isEqualTo(score.index());
                assertThat(point.share()).isEqualTo(score.sharePercent());
                assertThat(point.priceAdjustment()).isEqualTo(PurchasingPowerCalculator.priceAdjustment(score.index(),direct.averageIndex(),d("1")));
            }
        }
        assertThat(selected.points().get(1).priceAdjustment()).isEqualByComparingTo("-1");
    }

    @Test void tiedDataRemainStableWithCustomWeightsAndInvalidSumFails() {
        var data = input(List.of(region(2,"B",100,100,100),region(1,"A",100,100,100)));
        var report = WeightSensitivity.compare(data,new Weights(d("20"),d("20"),d("60")),null);
        assertThat(report.scenarios()).hasSize(5);
        assertThat(report.regions().getFirst().name()).isEqualTo("A");
        assertThat(report.regions()).allMatch(WeightSensitivity.Region::stableRank);
        assertThatThrownBy(() -> WeightSensitivity.compare(data,new Weights(d("10"),d("20"),d("10")),null))
                .isInstanceOf(by.regsales.common.ApiException.class);
    }
}
