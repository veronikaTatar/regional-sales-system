package by.regsales.planning;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.function.Function;

public final class PlanEconomics {
    private PlanEconomics() {}
    public record Input(String sku, BigDecimal quantity, BigDecimal planned, BigDecimal cost, BigDecimal base, BigDecimal recommended) {}
    public record Metrics(@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal revenue,
                          @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal cost,
                          @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal gross, BigDecimal margin) {}
    public record Position(String sku, Metrics values) {}
    public record Scenario(String name, Metrics values, BigDecimal goalPercent,
                           @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal grossDifference, Changes changes) {}
    public record Change(BigDecimal absolute, BigDecimal relativePercent) {}
    public record Changes(Change revenue, Change cost, Change gross, Change margin) {}
    public record Report(List<Position> positions, List<Scenario> scenarios) {}

    public static BigDecimal amount(BigDecimal quantity, BigDecimal price) {
        return price == null ? null : quantity.multiply(price).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal percent(BigDecimal value, BigDecimal divisor) {
        return value == null || divisor == null || divisor.signum() == 0 ? null
                : value.movePointRight(2).divide(divisor, 2, RoundingMode.HALF_UP);
    }

    private static Metrics metrics(BigDecimal revenue, BigDecimal cost) {
        var gross = revenue == null || cost == null ? null : revenue.subtract(cost);
        return new Metrics(revenue, cost, gross, percent(gross, revenue));
    }

    private static BigDecimal total(List<Input> rows, Function<Input, BigDecimal> price) {
        var total = BigDecimal.ZERO.setScale(2);
        for (var row : rows) {
            var line = amount(row.quantity(), price.apply(row));
            if (line == null) return null;
            total = total.add(line);
        }
        return total;
    }

    public static Report calculate(List<Input> rows, BigDecimal goal) {
        var positions = rows.stream().map(row -> new Position(row.sku(),
                metrics(amount(row.quantity(), row.planned()), amount(row.quantity(), row.cost())))).toList();
        var cost = total(rows, Input::cost);
        var base = metrics(total(rows, Input::base), cost);
        var recommended = metrics(total(rows, Input::recommended), cost);
        var planned = metrics(total(rows, Input::planned), cost);
        return new Report(positions, List.of(scenario("Базовый прайс", base, base, goal),
                scenario("Рекомендуемые цены", recommended, base, goal), scenario("Проект плана", planned, base, goal)));
    }

    private static Scenario scenario(String name, Metrics values, Metrics base, BigDecimal goal) {
        var difference = values.gross() == null || base.gross() == null ? null : values.gross().subtract(base.gross());
        return new Scenario(name, values, percent(values.revenue(), goal), difference,
                new Changes(change(values.revenue(), base.revenue()), change(values.cost(), base.cost()),
                        change(values.gross(), base.gross()), change(values.margin(), base.margin())));
    }

    private static Change change(BigDecimal value, BigDecimal base) {
        var difference = value == null || base == null ? null : value.subtract(base);
        return new Change(difference, percent(difference, base == null ? null : base.abs()));
    }
}
