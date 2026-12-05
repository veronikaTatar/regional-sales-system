package by.regsales.planning;

import by.regsales.analytics.PurchasingPowerCalculator;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class PlanEconomicsTest {
    private static BigDecimal d(String x) { return new BigDecimal(x); }
    private static PlanEconomics.Input line(String sku, String qty, String price, String cost, String base) {
        var listPrice = d(base);
        return new PlanEconomics.Input(sku,d(qty),d(price),cost == null ? null : d(cost),listPrice,
                PurchasingPowerCalculator.suggestedPrice(listPrice,d("-2"),d("3")));
    }

    @Test void controlExampleUsesIdenticalVolumesForThreePrices() {
        var report = PlanEconomics.calculate(List.of(line("SP-001","100","8.10","5.20","8.50"),
                line("SP-002","10","26.90","18","27")),d("1000"));
        var project = report.scenarios().getLast();
        assertThat(project.values().revenue()).isEqualByComparingTo("1079");
        assertThat(project.values().cost()).isEqualByComparingTo("700");
        assertThat(project.values().gross()).isEqualByComparingTo("379");
        assertThat(project.values().margin()).isEqualByComparingTo("35.13");
        assertThat(project.goalPercent()).isEqualByComparingTo("107.90");
        assertThat(project.grossDifference()).isEqualByComparingTo("-41");
        assertThat(project.changes().revenue().absolute()).isEqualByComparingTo("-41");
        assertThat(project.changes().revenue().relativePercent()).isEqualByComparingTo("-3.66");
        assertThat(project.changes().cost().relativePercent()).isEqualByComparingTo("0");
        assertThat(project.changes().gross().relativePercent()).isEqualByComparingTo("-9.76");
        assertThat(project.changes().margin().absolute()).isEqualByComparingTo("-2.37");
        assertThat(project.changes().margin().relativePercent()).isEqualByComparingTo("-6.32");
        assertThat(report.scenarios().get(1).values().gross()).isEqualByComparingTo("397.60");
        assertThat(report.positions().getFirst().values().gross()).isEqualByComparingTo("290");
    }

    @Test void negativeAndZeroBaselineHaveExplicitRelativeChangeRules() {
        var row = new PlanEconomics.Input("A",d("1"),d("5"),d("10"),d("0"),d("0"));
        var result = PlanEconomics.calculate(List.of(row),d("1")).scenarios().getLast();
        assertThat(result.changes().revenue().relativePercent()).isNull();
        assertThat(result.changes().gross().absolute()).isEqualByComparingTo("5");
        assertThat(result.changes().gross().relativePercent()).isEqualByComparingTo("50");
        assertThat(result.changes().margin().absolute()).isNull();
    }

    @Test void missingCostsSuppressOnlyDependentResults() {
        var report = PlanEconomics.calculate(List.of(line("A","1","1",null,"1"),line("B","1","2","1","1")),d("5"));
        assertThat(report.positions().getLast().values().gross()).isEqualByComparingTo("1");
        assertThat(report.scenarios()).allSatisfy(s -> {
            assertThat(s.values().cost()).isNull();
            assertThat(s.values().gross()).isNull();
            assertThat(s.values().margin()).isNull();
            assertThat(s.grossDifference()).isNull();
        });
        assertThat(report.scenarios().getLast().values().revenue()).isEqualByComparingTo("3");
    }

    @Test void roundsLinesBeforeSummingAndHandlesZeroRevenueAndUnavailableScenarios() {
        var row = new PlanEconomics.Input("A",d("0.5"),d("0"),d("0.01"),null,null);
        var report = PlanEconomics.calculate(List.of(row,row),null);
        var plan = report.scenarios().getLast();
        assertThat(plan.values().gross()).isEqualByComparingTo("-0.02");
        assertThat(plan.values().margin()).isNull();
        assertThat(plan.goalPercent()).isNull();
        assertThat(plan.grossDifference()).isNull();
        assertThat(report.scenarios().get(1).values().revenue()).isNull();
    }
}
