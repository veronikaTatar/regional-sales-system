package by.regsales.analytics;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static by.regsales.analytics.AnalyticsDtos.*;

/** Renders the published snapshot without recalculating or accepting values from the browser. */
@Component
public class PurchasingPowerPdf {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.of("Europe/Minsk"));
    private static final Color TEAL = new Color(16, 140, 125);

    public byte[] render(PublishedCalculation report) {
        try (var document = new PDDocument();
             var fontFile = getClass().getResourceAsStream("/fonts/LiberationSans-Regular.ttf");
             var output = new ByteArrayOutputStream()) {
            var font = PDType0Font.load(document, fontFile);
            document.getDocumentInformation().setTitle("Отчёт о покупательной способности региона");
            try (var writer = new Writer(document, font)) {
                var rec = report.recommendation();
                var p = rec.publication();
                var c = report.calculation();
                writer.text("Отчёт о покупательной способности региона", 17);
                writer.text(p.regionName(), 15);
                writer.text("Плановый период: " + DATE.format(p.periodStart()) + " — " + DATE.format(p.periodEnd()), 11);
                writer.text("Статистика: " + DATE.format(c.periodStart()) + " — " + DATE.format(c.periodEnd()), 11);
                writer.text("Источник: " + (c.source() == Source.BELSTAT ? "Белстат" : "Архивный набор без подтверждённого источника"), 11);
                writer.text("Автор расчёта: " + p.author() + ". Сохранён: " + TIME.format(p.publishedAt()), 11);
                writer.text("Сформирован: " + TIME.format(Instant.now()) + " (Минск). Методика: " + report.methodVersion(), 11);
                writer.text("Результаты расчёта", 14);
                writer.text("Индекс: " + number(p.index(), 6), 12);
                writer.text("Ценовой ориентир к прайсу: " + number(rec.priceAdjustmentPercent(), 2) + " %", 12);
                writer.text("Веса: зарплата " + number(c.weights().salary(), 2) + " %; оборот на жителя "
                        + number(c.weights().retail(), 2) + " %; население " + number(c.weights().population(), 2) + " %", 11);
                writer.text("Рейтинг регионов по интегральному индексу", 14);
                writer.chart(c);
                writer.text("Индекс от 0 до 1 отражает сравнительную оценку регионов по выбранной методике.", 10);
                writer.text("Исходные показатели и сравнение регионов", 14);
                for (var row : c.ranking()) {
                    var i = row.indicators();
                    writer.text(i.regionName() + ": индекс " + number(row.index(), 6), 12);
                    writer.text("Зарплата: " + number(i.averageSalary(), 2) + " BYN; оборот на жителя: "
                            + number(i.retailPerCapita(), 2) + " BYN; население: " + number(BigDecimal.valueOf(i.population()), 0) + " чел.", 10);
                }
                writer.text("Рекомендация аналитика", 14);
                writer.text(p.text(), 11);
            }
            document.save(output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось сформировать PDF", e);
        }
    }

    private static String number(BigDecimal value, int decimals) {
        var format = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-BY"));
        format.setMaximumFractionDigits(decimals);
        return format.format(value);
    }

    private static class Writer implements AutoCloseable {
        private final PDDocument document;
        private final PDType0Font font;
        private PDPageContentStream stream;
        private float y;
        private static final float LEFT = 42, WIDTH = PDRectangle.A4.getWidth() - 84;

        Writer(PDDocument document, PDType0Font font) throws IOException {
            this.document = document;
            this.font = font;
            page();
        }

        private void page() throws IOException {
            if (stream != null) stream.close();
            var page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = page.getMediaBox().getHeight() - 45;
            draw("Регион · " + document.getNumberOfPages(), LEFT, 23, 9);
        }

        private void ensure(float height) throws IOException { if (y - height < 45) page(); }

        void text(String text, float size) throws IOException {
            // Preserve Cyrillic, and substitute unsupported characters (e.g. emoji) safely.
            var safe = new StringBuilder();
            for (int cp : (text == null ? "" : text).codePoints().toArray()) {
                var ch = Character.isWhitespace(cp) ? " " : new String(Character.toChars(cp));
                try { font.encode(ch); safe.append(ch); }
                catch (IllegalArgumentException unsupported) { safe.append('?'); }
            }
            StringBuilder line = new StringBuilder();
            for (int cp : safe.toString().codePoints().toArray()) {
                var next = line.toString() + new String(Character.toChars(cp));
                if (font.getStringWidth(next) / 1000 * size > WIDTH && !line.isEmpty()) {
                    ensure(size + 6); draw(line.toString(), LEFT, y, size); y -= size + 6; line.setLength(0);
                }
                line.appendCodePoint(cp);
            }
            if (!line.isEmpty()) { ensure(size + 6); draw(line.toString(), LEFT, y, size); y -= size + 6; }
            y -= 7;
        }

        private void draw(String text, float x, float baseline, float size) throws IOException {
            stream.setNonStrokingColor(Color.DARK_GRAY);
            stream.beginText(); stream.setFont(font, size); stream.newLineAtOffset(x, baseline); stream.showText(text); stream.endText();
        }

        void chart(Calculation calculation) throws IOException {
            float height = calculation.ranking().size() * 32 + 28;
            ensure(height);
            int position = 0;
            for (var score : calculation.ranking()) {
                float baseline = y - 16 - position * 32;
                draw((position + 1) + ". " + score.indicators().regionName(), LEFT, baseline, 10);
                stream.setNonStrokingColor(TEAL);
                float width = Math.max(0, Math.min(1, score.index().floatValue())) * 200;
                if (width > 0) { stream.addRect(LEFT + 180, baseline - 2, width, 12); stream.fill(); }
                draw(number(score.index(), 6), LEFT + 395, baseline, 10);
                position++;
            }
            y -= height;
        }

        @Override public void close() throws IOException { stream.close(); }
    }
}
