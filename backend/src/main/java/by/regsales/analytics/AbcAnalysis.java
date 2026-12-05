package by.regsales.analytics;

import by.regsales.common.ApiException;
import by.regsales.domain.RegionalPlan;
import by.regsales.repository.RegionRepository;
import by.regsales.repository.ShipmentRepository;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AbcAnalysis {
    private final ShipmentRepository shipments;
    private final RegionRepository regions;

    public record Period(@NotNull LocalDate from, @NotNull LocalDate to) {}
    public record Sales(Long productId, String sku, String name, boolean active, BigDecimal revenue) {}
    public record Row(Sales product, BigDecimal share, BigDecimal cumulative, String grade) {}
    public record Group(String grade, long count, BigDecimal revenue, BigDecimal share) {}
    public record Report(Long regionId, String regionName, Period period, String method, int thresholdA,
                         int thresholdB, BigDecimal total, List<Group> groups, List<Row> rows) {}

    public Report forPlan(RegionalPlan plan, Period period) {
        if (!period.to().isBefore(plan.getPeriodStart())) {
            throw invalid("Для рекомендации выберите отгрузки до начала плана");
        }
        var result = report(plan.getRegion().getId(), period);
        if (result.rows().isEmpty()) throw invalid("Недостаточно данных для ABC-анализа");
        return result;
    }

    public Report report(Long regionId, Period period) {
        if (period.from().isAfter(period.to()) || !period.to().isBefore(LocalDate.now(ZoneId.of("Europe/Minsk")))) {
            throw invalid("Укажите исторический период, завершившийся до сегодняшнего дня");
        }
        var region = regions.findById(regionId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "REGION_NOT_FOUND", "Регион не найден"));
        return classify(regionId, region.getName(), period, shipments.abcSales(regionId, period.from(), period.to()));
    }

    static Report classify(Long regionId, String name, Period period, List<Sales> sales) {
        var sorted = sales.stream().filter(row -> row.revenue().signum() > 0)
                .sorted(Comparator.comparing(Sales::revenue).reversed().thenComparing(Sales::productId)).toList();
        var total = sorted.stream().map(Sales::revenue).reduce(BigDecimal.ZERO, BigDecimal::add);
        var rows = new ArrayList<Row>();
        var cumulative = BigDecimal.ZERO;
        var limitA = total.multiply(new BigDecimal("0.80"));
        var limitB = total.multiply(new BigDecimal("0.95"));
        for (var product : sorted) {
            String grade = cumulative.compareTo(limitA) < 0 ? "A" : cumulative.compareTo(limitB) < 0 ? "B" : "C";
            cumulative = cumulative.add(product.revenue());
            rows.add(new Row(product, percent(product.revenue(), total), percent(cumulative, total), grade));
        }
        var groups = List.of("A", "B", "C").stream().map(grade -> {
            var members = rows.stream().filter(row -> row.grade().equals(grade)).toList();
            var revenue = members.stream().map(row -> row.product().revenue()).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new Group(grade, members.size(), revenue, total.signum() == 0 ? null : percent(revenue, total));
        }).toList();
        return new Report(regionId, name, period, "shipment-revenue-before-item-v1", 80, 95, total, groups, rows);
    }

    private static BigDecimal percent(BigDecimal amount, BigDecimal total) {
        return amount.movePointRight(2).divide(total, 2, RoundingMode.HALF_UP);
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "ABC_PERIOD", message);
    }
}
