package by.regsales.analytics;

import by.regsales.common.ApiException;
import org.jsoup.Jsoup;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;

/** Downloads published annual tables. Values are never supplied by a built-in demonstration dataset. */
@Component
public class BelstatAnnualClient {
    static final URI SALARY = URI.create("https://www.belstat.gov.by/ofitsialnaya-statistika/realny-sector-ekonomiki/stoimost-rabochey-sily/godovye-dannye/nominalnaya-nachislennaya-srednemesyachnaya-zarabotnaya-plata-po-oblastyam-i-g-minsku/");
    static final URI TURNOVER = URI.create("https://www.belstat.gov.by/ofitsialnaya-statistika/realny-sector-ekonomiki/vnytrennia-torgovlya/godovye-dannye/");
    static final URI POPULATION = URI.create("https://www.belstat.gov.by/ofitsialnaya-statistika/ssrd-mvf_2/natsionalnaya-stran-itsa-svodnyh-dannyh/naselenie_6/chislennost-naseleniya1_yan_poobl/");
    public record Input(Integer year, String salaryUrl, String turnoverUrl, String populationUrl) {}
    record Table(URI url, Map<Integer, Map<String, BigDecimal>> years) {}
    record Download(int year, Table salary, Table turnover, Table population) {}

    Download download(Input input) { return download(input, BelstatWebsite::fetch); }
    static Download download(Input input, Function<URI, byte[]> fetch) {
        var salary = table(input.salaryUrl(), SALARY, "Средняя зарплата", List.of("заработн", "област"), fetch);
        var turnover = table(input.turnoverUrl(), TURNOVER, "Розничный товарооборот", List.of("розничн", "товарооборот", "област"), fetch);
        var population = table(input.populationUrl(), POPULATION, "Численность населения", List.of("численност", "населени"), fetch);
        int currentYear = LocalDate.now(ZoneId.of("Europe/Minsk")).getYear();
        int year = salary.years().keySet().stream().filter(y -> y < currentYear && (input.year() == null || y.equals(input.year())))
                .filter(y -> complete(salary, y) && complete(turnover, y) && complete(population, y))
                .max(Integer::compareTo).orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "BELSTAT_COMMON_YEAR",
                        "В официальных таблицах нет общего завершённого года по зарплате, товарообороту и населению всех семи регионов. Укажите прямые ссылки на сопоставимые годовые таблицы или импортируйте их."));
        return new Download(year, salary, turnover, population);
    }
    private static boolean complete(Table table, int year) {
        return table.years().getOrDefault(year, Map.of()).keySet().equals(BelstatWorkbook.regionCodes());
    }
    private static Table table(String explicit, URI page, String indicator, List<String> words, Function<URI, byte[]> fetch) {
        if (explicit != null && !explicit.isBlank()) {
            var url = BelstatWebsite.officialLink(page, explicit);
            if (url == null) throw new ApiException(HttpStatus.BAD_REQUEST, "BELSTAT_URL", "Для «" + indicator + "» укажите HTTPS-ссылку официального сайта belstat.gov.by");
            if (BelstatWebsite.excelLink(page, explicit) != null) return read(url, indicator, fetch);
            return new Table(url, BelstatWorkbook.readOfficialHtml(BelstatWebsite.text(fetch.apply(url)), indicator));
        }
        var html = BelstatWebsite.text(fetch.apply(page));
        if (!Jsoup.parse(html).select("table").isEmpty()) {
            try {
                var values = BelstatWorkbook.readOfficialHtml(html, indicator);
                if (values.values().stream().anyMatch(rows -> rows.keySet().equals(BelstatWorkbook.regionCodes()))) return new Table(page, values);
            } catch (ApiException ignored) { /* Continue with the downloadable workbook when the HTML is only a layout table. */ }
        }
        var links = Jsoup.parse(html).select("a[href]");
        var candidates = new LinkedHashSet<URI>();
        var pages = new LinkedHashSet<URI>();
        for (var link : links) {
            var label = BelstatWebsite.normalized(link.text());
            var excel = BelstatWebsite.excelLink(page, link.attr("href"));
            if (excel != null && (words.stream().allMatch(label::contains) || links.size() < 5)) candidates.add(excel);
            var target = BelstatWebsite.officialLink(page, link.attr("href"));
            if (target != null && !target.equals(page) && words.stream().allMatch(label::contains) && excel == null) pages.add(target);
        }
        // A dedicated indicator page often labels its download simply as "XLSX".
        if (!page.equals(TURNOVER)) for (var link : links) {
            var excel = BelstatWebsite.excelLink(page, link.attr("href"));
            if (excel != null) candidates.add(excel);
        }
        for (var target : pages.stream().limit(2).toList()) {
            for (var link : Jsoup.parse(BelstatWebsite.text(fetch.apply(target))).select("a[href]")) {
                var excel = BelstatWebsite.excelLink(target, link.attr("href"));
                if (excel != null) candidates.add(excel);
            }
        }
        if (candidates.isEmpty()) throw BelstatWebsite.unavailable("Не найдена годовая Excel-таблица «" + indicator + "». Укажите прямую ссылку в дополнительных параметрах загрузки.");
        // Never guess a workbook among unrelated complete datasets.
        var tables = new ArrayList<Table>();
        for (var url : candidates.stream().limit(4).toList()) {
            try { tables.add(read(url, indicator, fetch)); }
            catch (ApiException ignored) { /* Another download on the page may be explanatory, not the table. */ }
        }
        if (tables.size() != 1) throw BelstatWebsite.unavailable("Не удалось однозначно определить годовую таблицу «" + indicator + "». Укажите прямую ссылку на нужную книгу Белстата.");
        return tables.getFirst();
    }
    private static Table read(URI url, String indicator, Function<URI, byte[]> fetch) {
        return new Table(url, BelstatWorkbook.readOfficial(fetch.apply(url), indicator));
    }
}
