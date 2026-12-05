package by.regsales.analytics;

import by.regsales.common.XlsxReader;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

final class BelstatWorkbook {
    private static final Map<String, String> REGIONS = Map.of(
            "брестская", "BY-BR", "витебская", "BY-VI", "гомельская", "BY-HO",
            "гродненская", "BY-HR", "минская", "BY-MI", "могилевская", "BY-MA", "минск", "BY-HM");
    private static final Set<String> REGION_CODES = Set.copyOf(REGIONS.values());
    private static final Pattern YEAR = Pattern.compile("(?:на 1 января |январь[ –—-]+декабрь )?((?:19|20)\\d{2})(?:\\s*(?:г\\.?|год))?");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:[.,][0-9]+)?");

    private BelstatWorkbook() {}

    static Set<String> regionCodes() {
        return REGION_CODES;
    }

    static Map<Integer, Map<String, BigDecimal>> read(MultipartFile file, String indicator) {
        return XlsxReader.readWorkbook(file, "Выберите файл для показателя «" + indicator + "»", workbook -> {
            var result = new HashMap<Integer, Map<String, BigDecimal>>();
            var format = new DataFormatter(Locale.ROOT);
            format.setUseCachedValuesForFormulaCells(true);
            for (var sheet : workbook) readSheet(sheet, format, result, indicator);
            if (result.isEmpty()) throw XlsxReader.invalid("BELSTAT_TABLE_NOT_FOUND",
                    "В файле «" + indicator + "» не найдена таблица с годами и названиями регионов");
            return result;
        });
    }

    static Map<Integer, Map<String, BigDecimal>> readOfficialHtml(String html, String indicator) {
        var document = org.jsoup.Jsoup.parse(html);
        var tables = document.select("table");
        if (tables.isEmpty() || tables.size() > 20) throw XlsxReader.invalid("BELSTAT_HTML_TABLE", "На странице не найдена однозначная годовая таблица: " + indicator);
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(); var out = new java.io.ByteArrayOutputStream()) {
            for (var table : tables) {
                var sheet = workbook.createSheet();
                var preceding = table.previousElementSibling();
                sheet.createRow(0).createCell(0).setCellValue(document.title() + " " + (preceding == null ? "" : preceding.text()));
                int rowNumber = 1;
                for (var tr : table.select("tr")) {
                    if (rowNumber > XlsxReader.MAX_ROWS) throw XlsxReader.invalid("BELSTAT_TOO_MANY_ROWS", "Слишком большая HTML-таблица");
                    var row = sheet.createRow(rowNumber++); int column = 0;
                    for (var cell : tr.select("th,td")) {
                        int span = 1;
                        try { span = Math.max(1, Math.min(20, Integer.parseInt(cell.attr("colspan")))); } catch (NumberFormatException ignored) {}
                        if (column + span > 100) throw XlsxReader.invalid("BELSTAT_HTML_TABLE", "Слишком много столбцов в HTML-таблице");
                        var text = cell.clone(); text.select("sup").remove();
                        for (int n = 0; n < span; n++) row.createCell(column++).setCellValue(text.text());
                    }
                }
            }
            workbook.write(out);return readOfficial(out.toByteArray(), indicator);
        } catch (java.io.IOException error) { throw XlsxReader.invalid("BELSTAT_HTML_TABLE", "Не удалось прочитать таблицу страницы"); }
    }

    static Map<Integer, Map<String, BigDecimal>> readOfficial(byte[] bytes, String indicator) {
        if (bytes.length > 2 * 1024 * 1024) throw XlsxReader.invalid("FILE_TOO_LARGE", "Таблица Белстата превышает 2 МБ");
        try (var workbook = org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(bytes))) {
            var result = new HashMap<Integer, Map<String, BigDecimal>>();
            var format = new DataFormatter(Locale.ROOT);
            format.setUseCachedValuesForFormulaCells(true);
            var labels = new StringBuilder();
            for (var sheet : workbook) {
                readSheet(sheet, format, result, indicator);
                for (var row : sheet) for (var cell : row) {
                    if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.STRING) labels.append(' ').append(format.formatCellValue(cell));
                }
            }
            if (result.isEmpty()) throw XlsxReader.invalid("BELSTAT_TABLE_NOT_FOUND", "Не найдены годы и региональные значения: " + indicator);
            String text = BelstatWebsite.normalized(labels.toString());
            BigDecimal multiplier = BigDecimal.ONE;
            if (indicator.equals("Розничный товарооборот")) {
                if (text.contains("на душу") || text.contains("на одного жителя")) throw XlsxReader.invalid("BELSTAT_UNIT", "Для расчёта требуется общий розничный товарооборот региона, а не оборот на жителя");
                if (text.matches(".*(?:млрд|миллиард).*") && text.matches(".*(?:млн|миллион).*")) throw XlsxReader.invalid("BELSTAT_UNIT", "В книге смешаны миллионы и миллиарды рублей. Нужна отдельная таблица с единым масштабом");
                if (text.matches(".*(?:млрд|миллиард).*")) multiplier = new BigDecimal("1000000000");
                else if (text.matches(".*(?:млн|миллион).*")) multiplier = new BigDecimal("1000000");
                else if (text.matches(".*(?:тыс|тысяч).*")) multiplier = new BigDecimal("1000");
                else if (!text.contains("руб") && !text.contains("byn")) throw XlsxReader.invalid("BELSTAT_UNIT", "В таблице товарооборота не определены единицы измерения");
            } else if (indicator.equals("Численность населения")) {
                if (!text.contains("чел")) throw XlsxReader.invalid("BELSTAT_UNIT", "В таблице не определены единицы населения");
                if (text.matches(".*(?:тыс|тысяч).*")) multiplier = new BigDecimal("1000");
            } else if (!text.contains("руб") && !text.contains("byn")) {
                throw XlsxReader.invalid("BELSTAT_UNIT", "В таблице зарплаты не определена валюта BYN/рубли");
            }
            var factor = multiplier;
            result.replaceAll((year, regions) -> regions.entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().multiply(factor))));
            if (indicator.equals("Численность населения")) for (var regions : result.values()) for (var value : regions.values()) value.longValueExact();
            return result;
        } catch (by.regsales.common.ApiException error) { throw error; }
        catch (java.io.IOException | RuntimeException error) {
            throw XlsxReader.invalid("BELSTAT_WORKBOOK", "Не удалось прочитать официальную таблицу «" + indicator + "». Проверьте формат, единицы и целочисленность населения");
        }
    }

    private static void readSheet(Sheet sheet, DataFormatter format, Map<Integer, Map<String, BigDecimal>> result, String indicator) {
        if (sheet.getLastRowNum() >= XlsxReader.MAX_ROWS) {
            throw XlsxReader.invalid("BELSTAT_TOO_MANY_ROWS", "На листе «" + sheet.getSheetName() + "» больше 5000 строк");
        }
        Map<Integer, Integer> yearColumns = Map.of();
        Map<Integer, String> regionColumns = Map.of();
        for (var row : sheet) {
            var regions = cells(row, cell -> region(format.formatCellValue(cell)));
            var years = cells(row, cell -> year(cell, format));
            if (regions.size() > 1) {
                regionColumns = regions;
                yearColumns = Map.of();
            } else if (!regionColumns.isEmpty() && !years.isEmpty() && years.keySet().iterator().next() < regionColumns.keySet().iterator().next()) {
                int year = years.values().iterator().next();
                regionColumns.forEach((column, code) -> put(result, year, code, number(row, column, format), indicator));
            } else if (!regions.isEmpty() && !yearColumns.isEmpty()
                    && regions.keySet().iterator().next() < yearColumns.keySet().iterator().next()) {
                String code = regions.values().iterator().next();
                yearColumns.forEach((column, year) -> put(result, year, code, number(row, column, format), indicator));
            } else if (regions.isEmpty() && !years.isEmpty() && years.keySet().iterator().next() > 0) {
                yearColumns = years;
                regionColumns = Map.of();
            }
        }
    }

    private static <T> Map<Integer, T> cells(Row row, Function<Cell, T> value) {
        var found = new LinkedHashMap<Integer, T>();
        for (var cell : row) {
            var parsed = value.apply(cell);
            if (parsed != null) found.put(cell.getColumnIndex(), parsed);
        }
        return found;
    }

    static String region(String text) {
        var key = text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s\\p{Z}]+", " ").strip();
        if (key.matches("(г\\.? ?|город )минск")) key = "минск";
        if (key.endsWith(" область")) key = key.substring(0, key.length() - " область".length());
        String code = key.toUpperCase(Locale.ROOT);
        return REGION_CODES.contains(code) ? code : REGIONS.get(key);
    }

    static Integer year(Cell cell, DataFormatter format) {
        if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            var date = cell.getLocalDateTimeCellValue().toLocalDate();
            return date.getDayOfYear() == 1 ? date.getYear() : null;
        }
        var label = format.formatCellValue(cell).toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Z}]+", " ").strip();
        var match = YEAR.matcher(label);
        return match.matches() ? Integer.parseInt(match.group(1)) : null;
    }

    static BigDecimal number(Row row, int column, DataFormatter format) {
        var cell = row.getCell(column);
        if (cell == null) return null;
        try {
            return XlsxReader.decimal(cell);
        } catch (IllegalArgumentException ignored) {
            var label = format.formatCellValue(cell).replaceAll("[\\s\\p{Z}]+", "");
            return NUMBER.matcher(label).matches() ? new BigDecimal(label.replace(',', '.')) : null;
        }
    }

    private static void put(Map<Integer, Map<String, BigDecimal>> result, int year, String region, BigDecimal value, String indicator) {
        if (value == null || value.signum() <= 0) return;
        var existing = result.computeIfAbsent(year, ignored -> new HashMap<>()).putIfAbsent(region, value);
        if (existing != null && existing.compareTo(value) != 0) {
            throw XlsxReader.invalid("BELSTAT_CONFLICT", "В файле «" + indicator + "» разные значения для региона " + region + " за " + year + " год");
        }
    }
}
