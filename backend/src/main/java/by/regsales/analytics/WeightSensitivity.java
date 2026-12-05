package by.regsales.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static by.regsales.analytics.AnalyticsDtos.*;

public final class WeightSensitivity {
    private WeightSensitivity() {}

    public record Scenario(String name, Weights weights) {
        Scenario(String name, int salary, int retail, int population) {
            this(name, new Weights(BigDecimal.valueOf(salary), BigDecimal.valueOf(retail), BigDecimal.valueOf(population)));
        }
    }
    public record Point(BigDecimal index, BigDecimal share, int rank, int rankChange, BigDecimal priceAdjustment) {}
    public record Region(long id, String name, List<Point> points, BigDecimal minimum, BigDecimal maximum, boolean stableRank) {}
    public record Report(Source source, LocalDate from, LocalDate to, List<Scenario> scenarios, List<Region> regions) {}

    public static Report compare(Statistics statistics, Weights current, BigDecimal discountLimit) {
        var scenarios = new ArrayList<>(List.of(new Scenario("Базовый", 40, 40, 20),
                new Scenario("Приоритет доходов", 50, 30, 20), new Scenario("Приоритет потребления", 30, 50, 20),
                new Scenario("Масштаб рынка", 30, 30, 40)));
        if (scenarios.stream().map(Scenario::weights).noneMatch(w -> w.salary().compareTo(current.salary()) == 0
                && w.retail().compareTo(current.retail()) == 0 && w.population().compareTo(current.population()) == 0)) {
            scenarios.add(new Scenario("Пользовательские веса", current));
        }
        var results = new LinkedHashMap<Indicators, List<Point>>();
        for (var scenario : scenarios) {
            var calculation = PurchasingPowerCalculator.calculate(statistics, scenario.weights());
            int rank = 0;
            for (var score : calculation.ranking()) {
                rank++;
                var points = results.computeIfAbsent(score.indicators(), ignored -> new ArrayList<>());
                int change = points.isEmpty() ? 0 : points.getFirst().rank() - rank;
                points.add(new Point(score.index(), score.sharePercent(), rank, change,
                        PurchasingPowerCalculator.priceAdjustment(score.index(), calculation.averageIndex(), discountLimit)));
            }
        }
        var regions = results.entrySet().stream().map(entry -> {
            var points = entry.getValue();
            var indices = points.stream().map(Point::index).sorted().toList();
            return new Region(entry.getKey().regionId(), entry.getKey().regionName(), points, indices.getFirst(),
                    indices.getLast(), points.stream().allMatch(p -> p.rankChange() == 0));
        }).toList();
        return new Report(statistics.source(), statistics.periodStart(), statistics.periodEnd(), scenarios, regions);
    }
}
