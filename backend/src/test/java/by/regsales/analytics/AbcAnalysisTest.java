package by.regsales.analytics;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AbcAnalysisTest {
    private static AbcAnalysis.Sales sale(long id, String revenue) {
        return new AbcAnalysis.Sales(id, "SP-" + id, "Товар " + id, id != 1, new BigDecimal(revenue));
    }

    private static AbcAnalysis.Report classify(AbcAnalysis.Sales... rows) {
        return AbcAnalysis.classify(7L, "Витебская область",
                new AbcAnalysis.Period(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 31)), List.of(rows));
    }

    @Test void exactBoundariesAndStableTieOrder() {
        var result = classify(sale(1,"2600"), sale(2,"1625"), sale(3,"975"), sale(4,"650"), sale(6,"325"), sale(5,"325"));
        assertThat(result.total()).isEqualByComparingTo("6500");
        assertThat(result.rows()).extracting(AbcAnalysis.Row::grade).containsExactly("A","A","A","B","B","C");
        assertThat(result.rows()).extracting(row -> row.product().productId()).containsExactly(1L,2L,3L,4L,5L,6L);
        assertThat(result.groups()).extracting(AbcAnalysis.Group::share)
                .containsExactly(new BigDecimal("80.00"), new BigDecimal("15.00"), new BigDecimal("5.00"));
        assertThat(result.rows().getLast().cumulative()).isEqualByComparingTo("100");
        assertThat(result.rows().getFirst().product().active()).isFalse();
    }

    @Test void itemCrossingThresholdStaysInPreviousGroupEvenIfDisplayRoundsToThreshold() {
        var result = classify(sale(1,"7999.99"), sale(2,"1500.00"), sale(3,"500.01"));
        assertThat(result.rows().getFirst().cumulative()).isEqualByComparingTo("80");
        assertThat(result.rows()).extracting(AbcAnalysis.Row::grade).containsExactly("A","A","B");
        assertThat(result.groups().getFirst().revenue()).isEqualByComparingTo("9499.99");
    }

    @Test void singlePositiveProductAndNoPositiveSales() {
        var result = classify(sale(2,"0"),sale(1,"12.34"));
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.grade()).isEqualTo("A");
            assertThat(row.share()).isEqualByComparingTo("100");
        });
        assertThat(classify().rows()).isEmpty();
        assertThat(classify(sale(1,"0")).rows()).isEmpty();
    }
}
