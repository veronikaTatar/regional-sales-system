package by.regsales.internaldata;

import by.regsales.common.ApiException;
import by.regsales.common.XlsxReader;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static by.regsales.common.XlsxReader.*;

@Component @RequiredArgsConstructor
public class InternalDataWorkbook {
    enum CostColumn implements ColumnHeader {
        SKU("Артикул"), COST("Себестоимость единицы, BYN"), DATE("Дата начала действия");
        final String title;
        CostColumn(String title) { this.title = title; }
        public String header() { return title; }
        public boolean required() { return true; }
    }
    enum StockColumn implements ColumnHeader {
        DATE("Дата среза"), WAREHOUSE("Склад"), SKU("Артикул"), QUANTITY("Остаток"), RESERVED("Резерв под существующие обязательства");
        final String title;
        StockColumn(String title) { this.title = title; }
        public String header() { return title; }
        public boolean required() { return true; }
    }
    public record CostRow(int number, String sku, BigDecimal cost, LocalDate date) {}
    public record StockRow(int number, LocalDate date, String warehouse, String sku, BigDecimal quantity, BigDecimal reserved) {}

    public List<CostRow> costs(MultipartFile file) {
        return readSheet(file, "Себестоимость", "Выберите XLSX с себестоимостью", sheet -> {
            var formatter = new DataFormatter(Locale.ROOT);
            var columns = readHeader(sheet.getRow(0), CostColumn.class, formatter);
            var result = new ArrayList<CostRow>();
            var errors = new LinkedHashMap<String, String>();
            var keys = new HashSet<String>();
            for (var row : sheet) {
                if (skipRow(row, columns)) continue;
                if (result.size() >= MAX_ROWS) throw invalid("TOO_MANY_ROWS", "В файле допускается до 5 000 строк");
                var reader = new RowReader<>(row, columns, formatter);
                var sku = clean(reader.text(CostColumn.SKU));
                var cost = reader.read(CostColumn.COST, XlsxReader::decimal, "Укажите себестоимость числом");
                var date = reader.read(CostColumn.DATE, XlsxReader::date, "Укажите дату ДД.ММ.ГГГГ");
                requiredText(sku, 50, CostColumn.SKU, reader);
                if (!validNumber(cost, 12, 2) || cost.signum() <= 0) reader.errors().put(CostColumn.COST, "Нужна положительная себестоимость до 12 цифр и двух знаков после запятой");
                if (!validDate(date)) reader.errors().put(CostColumn.DATE, "Укажите дату с годом от 1000 до 9999");
                if (sku != null && date != null && !keys.add(sku.toUpperCase(Locale.ROOT) + "|" + date)) reader.errors().put(CostColumn.SKU, "Повтор артикула и даты в файле");
                collect(row, reader, errors);
                result.add(new CostRow(row.getRowNum() + 1, sku, cost, date));
                if (errors.size() >= MAX_ERRORS) break;
            }
            validate(errors, result.isEmpty());
            return List.copyOf(result);
        });
    }

    public List<StockRow> stocks(MultipartFile file) {
        return readSheet(file, "Остатки", "Выберите XLSX со складскими остатками", sheet -> {
            var formatter = new DataFormatter(Locale.ROOT);
            var columns = readHeader(sheet.getRow(0), StockColumn.class, formatter);
            var result = new ArrayList<StockRow>();
            var errors = new LinkedHashMap<String, String>();
            var keys = new HashSet<String>();
            LocalDate snapshot = null;
            for (var row : sheet) {
                if (skipRow(row, columns)) continue;
                if (result.size() >= MAX_ROWS) throw invalid("TOO_MANY_ROWS", "В файле допускается до 5 000 строк");
                var reader = new RowReader<>(row, columns, formatter);
                var date = reader.read(StockColumn.DATE, XlsxReader::date, "Укажите дату ДД.ММ.ГГГГ");
                var warehouse = clean(reader.text(StockColumn.WAREHOUSE));
                var sku = clean(reader.text(StockColumn.SKU));
                var quantity = reader.read(StockColumn.QUANTITY, XlsxReader::decimal, "Укажите остаток числом");
                var reserved = reader.read(StockColumn.RESERVED, XlsxReader::decimal, "Укажите резерв числом, включая 0");
                requiredText(sku, 50, StockColumn.SKU, reader);
                requiredText(warehouse, 100, StockColumn.WAREHOUSE, reader);
                if (!validDate(date) || date.isAfter(LocalDate.now(ZoneId.of("Europe/Minsk")))) reader.errors().put(StockColumn.DATE, "Дата среза должна быть действительной и не позже сегодняшней");
                if (snapshot == null) snapshot = date;
                if (date != null && !date.equals(snapshot)) reader.errors().put(StockColumn.DATE, "Все строки файла должны относиться к одной дате среза");
                if (!validNumber(quantity, 11, 3)) reader.errors().put(StockColumn.QUANTITY, "Нужен неотрицательный остаток до 11 цифр и трёх знаков после запятой");
                if (!validNumber(reserved, 11, 3)) reader.errors().put(StockColumn.RESERVED, "Нужен неотрицательный резерв до 11 цифр и трёх знаков после запятой");
                if (quantity != null && reserved != null && reserved.compareTo(quantity) > 0) reader.errors().put(StockColumn.RESERVED, "Резерв не может превышать остаток");
                if (sku != null && warehouse != null && !keys.add(warehouse.toUpperCase(Locale.ROOT) + "|" + sku.toUpperCase(Locale.ROOT))) reader.errors().put(StockColumn.SKU, "Повтор артикула на том же складе");
                collect(row, reader, errors);
                result.add(new StockRow(row.getRowNum() + 1, date, warehouse, sku, quantity, reserved));
                if (errors.size() >= MAX_ERRORS) break;
            }
            validate(errors, result.isEmpty());
            return List.copyOf(result);
        });
    }

    public byte[] template(boolean costs) {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet(costs ? "Себестоимость" : "Остатки");
            ColumnHeader[] columns = costs ? CostColumn.values() : StockColumn.values();
            var header = sheet.createRow(0);
            var style = workbook.createCellStyle();
            var font = workbook.createFont(); font.setBold(true); style.setFont(font);
            for (int i = 0; i < columns.length; i++) {
                var cell = header.createCell(i); cell.setCellValue(columns[i].header()); cell.setCellStyle(style);
                sheet.setColumnWidth(i, Math.min(55, Math.max(18, columns[i].header().length() + 3)) * 256);
            }
            sheet.createFreezePane(0, 1);
            var notes = workbook.createSheet("Описание");
            notes.createRow(0).createCell(0).setCellValue(costs
                    ? "Себестоимость без НДС в BYN. Артикул должен существовать в каталоге. Одинаковые артикул и дата обновляются при повторном импорте."
                    : "Полный срез всех складов на одну дату (начало дня). Свободно = остаток − резерв. Повторный импорт полностью заменяет срез за эту дату.");
            notes.createRow(1).createCell(0).setCellValue("Не используйте формулы. Даты: ДД.ММ.ГГГГ или дата Excel. Пустые значения не считаются нулём.");
            workbook.write(output); return output.toByteArray();
        } catch (java.io.IOException e) { throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "EXPORT_FAILED", "Не удалось подготовить шаблон"); }
    }

    private static boolean validNumber(BigDecimal value, int integer, int fraction) {
        if (value == null || value.signum() < 0) return false;
        var v = value.stripTrailingZeros();
        return v.scale() <= fraction && v.precision() - v.scale() <= integer;
    }
    private static boolean validDate(LocalDate date) { return date != null && date.getYear() >= 1000 && date.getYear() <= 9999; }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    private static <C extends ColumnHeader> void requiredText(String value, int max, C column, RowReader<C> reader) {
        if (value == null || value.length() > max) reader.errors().put(column, "Укажите значение до " + max + " символов");
    }
    private static <C extends ColumnHeader> void collect(Row row, RowReader<C> reader, Map<String, String> errors) {
        reader.errors().forEach((column, message) -> errors.put("Строка " + (row.getRowNum() + 1) + " · " + column.header(), message));
    }
    private static void validate(Map<String, String> errors, boolean empty) {
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_INTERNAL_DATA", "Исправьте строки файла. Данные не загружены", errors);
        if (empty) throw invalid("EMPTY_WORKBOOK", "Добавьте строки данных под заголовками");
    }
}
